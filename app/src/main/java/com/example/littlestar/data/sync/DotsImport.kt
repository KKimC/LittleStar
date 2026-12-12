package com.example.littlestar.data.sync

import com.example.littlestar.core.util.AppDiagnostics
import com.example.littlestar.core.util.AppDiagnostics.Event
import com.example.littlestar.core.util.AppDiagnostics.Operation
import android.app.PendingIntent
import android.content.Context
import androidx.core.content.edit
import androidx.work.*
import com.example.littlestar.PianoFlowApplication
import com.example.littlestar.data.storage.ScoreInbox
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import java.util.UUID
import java.util.concurrent.TimeUnit

internal data class InboxState(
    val folder: String? = null,
    val checked: Long = 0,
    val message: String? = null,
    val busy: Boolean = false,
    val lessons: Boolean = false,
)

internal class DotsImport(
    private val context: Context,
    private val auth: SyncAuth,
    private val inbox: ScoreInbox,
    private val lessons: com.example.littlestar.data.storage.LessonInbox,
    private val diagnostics: AppDiagnostics,
) {
    private val owner = auth.uid()
    private val prefs = context.getSharedPreferences("dots_pdf", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(InboxState(prefs.getString("folder", null),
        prefs.getLong("checked", 0), prefs.getString("message", null), lessons = prefs.getBoolean("lessons", false)))
    val status = state.asStateFlow()
    private val lock = Mutex()
    private val manager get() = WorkManager.getInstance(context.applicationContext)
    private val job get() = "dots_pdf_$owner"
    private fun sameAccount() = owner != null && owner == auth.uid()

    suspend fun check(folder: String? = null, interactive: Boolean = false): PendingIntent? = withContext(Dispatchers.IO) {
        val target = folder ?: state.value.folder ?: return@withContext null
        if (!sameAccount() || !lock.tryLock()) return@withContext null
        val session = prefs.getString("session", null)
        fun active() = sameAccount() && session == prefs.getString("session", null)
        state.update { it.copy(busy = true, message = null) }
        val check = diagnostics.begin(Operation.DRIVE_CHECK)
        var failure: Exception? = null
        var success = false
        try {
            val email = requireNotNull(auth.email())
            val authorization = driveAuthorization(context.applicationContext, email)
            if (authorization.hasResolution()) {
                diagnostics.event(Event.DRIVE_PERMISSION)
                state.update { it.copy(message = "Drive 읽기 동의가 필요해요. 설정에서 다시 연결하세요.") }
                return@withContext if (interactive) authorization.pendingIntent else null
            }
            if (!active()) return@withContext null
            val token = requireNotNull(authorization.accessToken)
            val enabled = state.value.lessons && target == state.value.folder
            val report = if (enabled) lessons.receive(DriveScores(token, lessons = true), target) {
                active() && state.value.lessons
            } else null
            val result = inbox.receive(DriveScores(token), target, ::active)
            if (active()) {
                success = result.failed == 0
                diagnostics.event(Event.DRIVE_IMPORT, count = result.added)
                val checked = System.currentTimeMillis()
                val message = listOfNotNull(report, result.message()).joinToString(" · ")
                prefs.edit {
                    putString("folder", target)
                    putBoolean("lessons", enabled)
                    putLong("checked", checked)
                    putString("message", message)
                    if (session == null) putString("session", UUID.randomUUID().toString())
                }
                state.value = InboxState(target, checked, message, lessons = enabled)
                if (session == null) {
                    val request = PeriodicWorkRequestBuilder<DotsWorker>(30, TimeUnit.MINUTES)
                        .setInputData(workDataOf("owner" to owner))
                        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
                    manager.enqueueUniquePeriodicWork(job, ExistingPeriodicWorkPolicy.UPDATE, request)
                }
            }
        } catch (e: Exception) {
            failure = e
            if (e is CancellationException) throw e
            if (active()) state.update { it.copy(message =
                "가져오기 실패 · 내 계정의 폴더 링크, Drive 권한과 API 설정을 확인하세요. 레슨 ZIP이나 PDF를 직접 열어도 돼요.") }
        } finally {
            state.update { it.copy(busy = false) }
            lock.unlock()
            check.finish(success, failure)
        }
        null
    }

    fun enableLessons(enable: Boolean, scope: CoroutineScope) {
        if (!sameAccount() || state.value.folder == null || state.value.busy) return
        prefs.edit { putBoolean("lessons", enable) }
        state.update { it.copy(lessons = enable, message = null) }
        if (enable) scope.launch { check() }
    }

    fun onOpen(scope: CoroutineScope) {
        if (state.value.folder != null && (state.value.lessons || System.currentTimeMillis() - state.value.checked > 60_000)) {
            scope.launch { check() }
        }
    }

    fun disconnect() {
        prefs.edit { clear() }
        manager.cancelUniqueWork(job)
        state.value = InboxState(message = "자동 등록을 껐어요. 받은 레슨과 악보, Drive 파일는 그대로 남아요.")
    }
}

class DotsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = (applicationContext as PianoFlowApplication).container
        if (app.syncAuth.uid() == inputData.getString("owner")) app.dots.check()
        return Result.success()
    }
}
