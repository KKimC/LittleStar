package com.example.littlestar.feature.sync

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.littlestar.core.util.AppDiagnostics.Operation
import com.example.littlestar.data.local.entity.CloudRow
import com.example.littlestar.data.sync.isPhotoConflict
import com.example.littlestar.data.sync.json
import com.example.littlestar.di.AppContainer
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal data class CloudState(
    val rows: List<CloudRow> = emptyList(), val busy: Boolean = false, val online: Boolean = false,
    val listening: Boolean = false, val signed: Boolean = false, val automatic: Boolean = false,
) {
    val queue = rows.filter { it.kind == "pending" || it.kind == "error" || it.dirty }.distinctBy { it.song }
    val versions = rows.filter { it.kind == "pageVersions" && !it.json().optBoolean("removed") }
    val changes = rows.filter { it.kind == "conflicts" && !it.json().optBoolean("removed") }
    val pageConflicts = versions.filter { it.json().optBoolean("conflict") }
    val photoConflicts = pageConflicts.filter { it.isPhotoConflict() }
    val conflicts = changes + pageConflicts
    val backups = rows.filter { it.kind == "backups" && !it.json().optBoolean("removed") }
    val devices = rows.filter { it.kind == "devices" }
    val notices = rows.filter { it.kind == "notice" }
    val positions = rows.filter { it.kind == "practicePosition" }
    val last = rows.firstOrNull { it.kind == "status" }?.at

    fun status(id: Long? = null): String = when {
        !signed -> "기기에 저장됨"
        busy -> "동기화 중"
        conflicts.any { id == null || it.song == id } -> "변경 확인 필요"
        queue.any { id == null || it.song == id } -> if (!online) "오프라인 · 전송 대기" else "전송 대기"
        !online -> "오프라인"
        !automatic -> "수동 동기화"
        last == null -> "동기화 확인 중"
        listening -> "동기화 완료"
        else -> "주기 동기화"
    }
    fun expired(days: Int): List<CloudRow> {
        val cutoff = System.currentTimeMillis() - days * 86_400_000L
        return (versions + backups.drop(1)).filter {
            it.at < cutoff && !it.dirty && !it.json().optBoolean("conflict")
        }
    }
}

internal class CloudViewModel(private val app: AppContainer) : ViewModel() {
    private val library = app.cloud
    private val reload = MutableStateFlow(0)
    val state = combine(library.rows, library.running, app.live.online, app.live.listening, reload) {
        rows, busy, online, listening, _ ->
        CloudState(rows, busy, online, listening, app.syncAuth.isSignedIn(), app.syncPreferences.autoSyncEnabled)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CloudState())
    val message = MutableStateFlow("")
    val working = MutableStateFlow(false)
    val retention = MutableStateFlow(app.syncPreferences.retention)
    val previews = MutableStateFlow<Pair<ByteArray?, ByteArray>?>(null)
    val restart = MutableStateFlow(false)
    val restoring = MutableStateFlow(false)
    val deviceBackupAt = MutableStateFlow<Long?>(null)
    val backupMessage = MutableStateFlow("")
    val dataMessage = MutableStateFlow("")

    val interval = MutableStateFlow(app.syncPreferences.backupInterval)
    fun schedule(value: Int) {
        app.syncPreferences.backupInterval = value
        interval.value = value
        app.scheduleBackup()
    }
    val inspection = MutableStateFlow("")
    fun inspect() = task("") { inspection.value = library.inspect() }

    fun refresh() { reload.value++ }
    fun days(days: Int) {
        app.syncPreferences.retention = days
        retention.value = days
    }
    fun dismiss(row: CloudRow) { viewModelScope.launch { library.dismiss(row.id) } }

    private fun task(
        success: String,
        resultMessage: MutableStateFlow<String> = message,
        work: suspend () -> Unit,
    ) {
        if (!working.compareAndSet(false, true)) return
        resultMessage.value = ""
        viewModelScope.launch {
            try {
                work()
                if (success.isNotEmpty()) resultMessage.value = success
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                resultMessage.value = (e as? IllegalStateException)?.message?.takeIf { it.length <= 100 }
                    ?: "작업을 마치지 못했어요. 연결과 동기화 상태를 확인해 주세요."
            } finally { working.value = false }
        }
    }
    fun retry(id: Long?) = task("전송을 마쳤어요.") {
        val result = app.syncEngine.sync(song = id)
        check(result.success) { result.error.orEmpty() }
        app.syncPreferences.setLastSyncAt(System.currentTimeMillis())
    }
    fun choose(row: CloudRow, other: Boolean) = task("선택한 변경을 저장했어요.") {
        library.choose(row, other)
        app.syncSoonIfEnabled()
    }
    fun keep(row: CloudRow) = task("현재 쪽을 유지했어요. 수정본은 이력에 남아 있어요.") {
        library.keep(row)
        app.syncSoonIfEnabled()
    }
    fun keepPhotos(selected: List<CloudRow>) = task("") {
        val kept = library.keepPhotos(selected)
        val skipped = selected.size - kept
        message.value = "사진 ${kept}건의 현재 악보와 필기를 유지했어요." +
            if (skipped > 0) " 변경되었거나 사진이 없는 ${skipped}건은 건너뛰었어요." else ""
        if (kept > 0) app.syncSoonIfEnabled()
    }
    fun preview(row: CloudRow) = task("") {
        previews.value = null
        previews.value = library.compare(row)
    }
    fun recover(row: CloudRow) = task("사진과 필기를 복원했어요.") {
        library.restoreVersion(row)
        app.syncSoonIfEnabled()
    }
    fun refreshBackupTime() {
        viewModelScope.launch(Dispatchers.IO) { deviceBackupAt.value = app.backupManager.lastBackupTimeMillis() }
    }

    fun backupDevice() = task("백업이 완료되었습니다.", backupMessage) {
        val saved = app.diagnostics.measure(Operation.BACKUP) { app.backupManager.backup() }
        check(saved) { "백업에 실패했습니다." }
        refreshBackupTime()
    }

    fun backup() = task("클라우드 백업을 저장했어요.", dataMessage) { library.backup(app.backupManager) }

    // 복원 중에는 DB가 닫힌다. 설정 화면에서 완료를 관찰하고 재시작 전까지 이동을 막는다.
    fun restore(row: CloudRow? = null) = task("", if (row == null) backupMessage else dataMessage) {
        restoring.value = true
        try {
            withContext(NonCancellable) {
                if (row == null) {
                    val restored = app.diagnostics.measure(Operation.RESTORE) { app.backupManager.restore() }
                    check(restored) { "복원할 백업이 없거나 실패했습니다." }
                } else {
                    library.restoreBackup(row, app.backupManager) {
                        app.syncPreferences.autoSyncEnabled = false
                        schedule(0)
                    }
                    app.live.refresh()
                }
                restart.value = true
            }
        } finally {
            if (!restart.value) restoring.value = false
        }
    }

    fun remove(rows: List<CloudRow>) = task("선택한 보관 파일을 정리했어요.", dataMessage) { library.remove(rows) }
}
