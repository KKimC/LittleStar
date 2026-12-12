package com.example.littlestar.feature.settings

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.littlestar.BuildConfig
import com.example.littlestar.core.design.components.PianoCard
import com.example.littlestar.core.design.components.SectionTitle
import com.example.littlestar.di.AppContainer
import com.example.littlestar.di.LocalAppContainer
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.time.Instant

private suspend fun AppContainer.diagnosticsReport(): String = withContext(Dispatchers.IO) {
    val snapshot = diagnostics.snapshot()
    val header = try {
        val folderId = snapshot.sheet?.let { sheetRepository.getSheet(it)?.directoryId }
        val folder = folderId?.let { id -> sheetRepository.observeDirectories().first().find { it.id == id } }
        val selected = settingsRepository.selectedDirectory.first()
        snapshot.describe(folder?.name, folder?.let { selected?.equals(it.id) })
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        snapshot.describe(null, null)
    }
    buildString {
        appendLine("LittleStar ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · Android API ${Build.VERSION.SDK_INT}")
        appendLine("${Build.MANUFACTURER} ${Build.MODEL} · ${Instant.now()} (UTC)")
        appendLine("진단 v2 · 시각은 UTC 기준 · 같은 실행에서 S는 곡, F는 폴더")
        appendLine("모드 · ${settingsRepository.currentAppMode()} · 동기화 로그인 ${syncAuth.isSignedIn()}")
        appendLine("자동 동기화 설정 · ${syncPreferences.autoSyncEnabled}")
        appendLine("마지막 동기화 · ${syncPreferences.lastSyncAt()?.let(Instant::ofEpochMilli) ?: "기록 없음"}")
        appendLine("상세 진단 · ${diagnostics.detailed()}")
        append(header)
        append(diagnosticStore.history())
    }
}

// 미리 본 내용 그대로 저장한다. 큰 보고서는 화면 회전 시 Android 상태 번들에 넣지 않는다.
internal class DiagnosticsViewModel(private val app: AppContainer) : ViewModel() {
    var preview by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    private var pending: String? = null

    fun dismiss() { preview = null }

    fun prepare() {
        pending = preview
        dismiss()
    }

    fun open() = runTask { preview = app.diagnosticsReport() }

    fun save(write: (String) -> Unit) {
        val text = pending
        pending = null
        if (text == null) {
            message = "앱이 다시 시작됐어요. 기록을 확인하고 다시 저장하세요."
            return
        }
        runTask {
            withContext(Dispatchers.IO) { write(text) }
            message = "저장했어요. 진단이 필요할 때만 파일을 공유하세요."
        }
    }

    fun cancelSave() { pending = null }

    fun clear() = runTask {
        pending = null
        withContext(Dispatchers.IO) { app.diagnosticStore.clear() }
        message = if (app.diagnosticStore.storageIssue) "일부 기록을 지우지 못했어요." else "기기의 진단 기록을 지웠어요."
    }

    private fun runTask(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            try {
                block()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                message = "진단 기록을 처리하지 못했어요. 저장 공간과 권한을 확인하세요."
            } finally {
                busy = false
            }
        }
    }
}

@Composable
internal fun DiagnosticsCard() {
    val app = LocalAppContainer.current
    val model = viewModel { DiagnosticsViewModel(app) }
    val resolver = LocalContext.current.contentResolver
    val log = app.diagnostics
    var remaining by remember { mutableLongStateOf(log.detailRemaining()) }
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(remaining > 0) {
        while (remaining > 0) {
            delay(1000)
            remaining = log.detailRemaining()
        }
    }
    val save = rememberLauncherForActivityResult(CreateDocument("text/plain")) { uri ->
        if (uri == null) model.cancelSave()
        else model.save { report ->
            checkNotNull(resolver.openOutputStream(uri)).bufferedWriter().use { it.write(report) }
        }
    }
    PianoCard {
        SectionTitle("진단 기록")
        Text("최근 동작 1,000건과 이전 실행의 마지막 100건, 마지막 앱 오류를 확인해요.",
            style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            val minutes = (remaining + 59_999) / 60_000
            Text(if (remaining > 0) "상세 진단 · 약 ${minutes}분 남음" else "상세 진단 15분", Modifier.weight(1f))
            Switch(remaining > 0, {
                log.detail(it)
                remaining = log.detailRemaining()
            }, Modifier.semantics { contentDescription = "상세 진단 전환" })
        }
        Text("상세 진단에는 악보 터치·스크롤 위치, 메모리 사용량, 기기 간 악보 비교용 번호가 포함돼요. 앱을 다시 시작하면 꺼져요.",
            style = MaterialTheme.typography.bodySmall)
        Text("기기 모델과 동기화 상태를 포함해요. 곡명, 악보, 메모, 녹음, 계정 식별자는 제외하고 자동 전송하지 않아요.",
            style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(model::open, enabled = !model.busy) { Text("진단 기록 보기") }
            TextButton({ confirm = true }, enabled = !model.busy) { Text("기록 지우기") }
        }
        model.message?.let { Text(it) }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("진단 기록을 지울까요?") },
        text = { Text("상세 진단을 끄고 이 기기의 현재 보관함에 남은 진단 기록만 지워요. 내보낸 파일은 유지돼요.") },
        confirmButton = { TextButton({
            confirm = false
            remaining = 0
            model.clear()
        }) { Text("지우기") } },
        dismissButton = { TextButton({ confirm = false }) { Text("취소") } })
    model.preview?.let { report ->
        // 긴 텍스트를 한 번에 배치하지 않고 화면에 보이는 묶음만 그린다.
        val blocks = remember(report) { report.lineSequence().chunked(40).map { it.joinToString("\n") }.toList() }
        AlertDialog(onDismissRequest = model::dismiss, title = { Text("진단 기록 미리보기") },
            text = {
                LazyColumn(Modifier.heightIn(max = 460.dp)) {
                    items(blocks) { block ->
                        SelectionContainer { Text(block, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            },
            confirmButton = {
                TextButton({
                    model.prepare()
                    save.launch("LittleStar-diagnostics.txt")
                }) { Text("진단 파일 저장") }
            },
            dismissButton = { TextButton(model::dismiss) { Text("닫기") } })
    }
}
