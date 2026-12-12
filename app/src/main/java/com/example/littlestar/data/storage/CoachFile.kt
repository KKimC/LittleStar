package com.example.littlestar.data.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.edit
import com.example.littlestar.domain.model.*
import java.security.MessageDigest
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class CoachStatus(
    val file: String? = null,
    val homework: Boolean = false,
    val written: Long = 0,
    val busy: Boolean = false,
    val message: String? = null,
)

/** 한 기기에서 사용자가 만든 문서 한 개만 갱신한다. 문서 내용을 앱에 가져오지 않는다. */
class CoachFile(
    context: Context,
    private val study: Flow<StudyState>,
    private val scope: CoroutineScope,
    private val currentAccount: () -> String?,
) {
    private val account = currentAccount()
    private val resolver = context.contentResolver
    // 최초 로그인 시 로컬 보관함을 이어 쓰더라도 게스트가 선택한 파일 권한은 승계하지 않는다.
    private val prefs = context.getSharedPreferences(if (account == null) "coach_guest" else "coach_account", 0)
    private val lock = Mutex()
    private val target = MutableStateFlow(prefs.getString("document", null)?.let(Uri::parse))
    private val state = MutableStateFlow(CoachStatus(prefs.getString("name", null),
        prefs.getBoolean("homework", false), prefs.getLong("written", 0)))
    val status = state.asStateFlow()

    init {
        scope.launch {
            target.collectLatest { uri ->
                if (uri == null) return@collectLatest
                // 한 번에 바뀌는 세션과 구간 결과가 모두 반영된 뒤 최종 상태만 기록한다.
                study.map { it.coachReport(state.value.homework) }.distinctUntilChanged().collectLatest {
                    delay(1800)
                    refresh(false)
                }
            }
        }
    }

    fun preview(homework: Boolean) = study.map { it.coachReport(homework) }.flowOn(Dispatchers.Default)

    private fun release(uri: Uri) {
        runCatching { resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
    }

    suspend fun connect(uri: Uri, homework: Boolean) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (target.value != null || account != currentAccount()) return@withLock
            state.update { it.copy(busy = true, message = null) }
            try {
                require(uri.scheme == "content")
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                val name = runCatching {
                    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    }
                }.getOrNull() ?: COACH_FILENAME
                val report = study.first().coachReport(homework)
                check(account == currentAccount())
                write(uri, name, homework, report)
                target.value = uri
            } catch (e: CancellationException) {
                release(uri)
                throw e
            } catch (_: Exception) {
                release(uri)
                state.value = CoachStatus(message = "파일을 만들지 못했어요. 쓰기 가능한 위치를 고르거나 미리보기에서 복사하세요.")
            }
        }
    }

    suspend fun refresh(force: Boolean = true) {
        val uri = target.value ?: return
        withContext(Dispatchers.IO) {
            lock.withLock {
                if (uri != target.value || currentAccount() != account) return@withLock
                val old = state.value
                try {
                    val report = study.first().coachReport(old.homework)
                    if (!force && old.message == null && hash(report) == prefs.getString("digest", null)) return@withLock
                    if (currentAccount() != account) return@withLock
                    state.value = old.copy(busy = true)
                    write(uri, requireNotNull(old.file), old.homework, report)
                } catch (e: CancellationException) {
                    state.value = old
                    throw e
                } catch (_: Exception) {
                    state.value = old.copy(message = "파일 갱신 실패 · 저장 위치와 권한을 확인한 뒤 다시 시도하세요.")
                }
            }
        }
    }

    private fun hash(report: String) = MessageDigest.getInstance("SHA-256")
        .digest(report.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun write(uri: Uri, name: String, homework: Boolean, report: String) {
        val now = ZonedDateTime.now()
        val stamp = now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm XXX"))
        val bytes = ("기기 기록 시각 $stamp\n" + report).toByteArray()
        requireNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
        val time = now.toInstant().toEpochMilli()
        prefs.edit {
            putString("document", uri.toString())
            putString("name", name)
            putBoolean("homework", homework)
            putLong("written", time)
            putString("digest", hash(report))
        }
        state.value = CoachStatus(name, homework, time)
    }

    suspend fun disconnect() = withContext(Dispatchers.IO) {
        lock.withLock {
            val uri = target.value ?: return@withLock
            target.value = null
            prefs.edit { clear() }
            release(uri)
            state.value = CoachStatus(message = "자동 갱신을 껐어요. 이전 파일은 저장 위치에 남아 있어요.")
        }
    }
}
