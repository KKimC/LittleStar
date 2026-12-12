package com.example.littlestar.feature.practice

import android.os.SystemClock
import com.example.littlestar.domain.model.Outcome
import com.example.littlestar.domain.model.Exercise
import kotlinx.coroutines.flow.MutableStateFlow
import com.example.littlestar.domain.model.PracticeSession
import com.example.littlestar.domain.model.PracticeSessionStatus
import com.example.littlestar.domain.repository.PracticeRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 두 화면이 공유하는 연습 시간 계산. 빠르게 종료해도 시작 행이 저장될 때까지 기다린다. */
class PracticeClock(
    private val sheetId: Long,
    private val repository: PracticeRepository,
    private val scope: CoroutineScope,
    private val study: com.example.littlestar.data.repository.StudyRepository,
    private val bpm: () -> Int?,
    private val onTick: (Boolean, Long) -> Unit,
) {
    private var active: Deferred<PracticeSession>? = null
    private var ticker: Job? = null
    private var startMs = 0L

    val record = MutableStateFlow(Outcome())
    val paused = MutableStateFlow(false)
    private var pauseMs = 0L
    private var totalRestMs = 0L
    var task: Exercise? = null
        private set

    fun toggleRest() {
        if (active == null) return
        val now = SystemClock.elapsedRealtime()
        if (paused.value) totalRestMs += now - pauseMs else pauseMs = now
        paused.value = !paused.value
        study.diagnostics.event(if (paused.value) com.example.littlestar.core.util.AppDiagnostics.Event.PRACTICE_PAUSE
            else com.example.littlestar.core.util.AppDiagnostics.Event.PRACTICE_RESUME, sheetId)
    }

    fun start() {
        if (active != null) return
        startMs = SystemClock.elapsedRealtime()
        task = study.notebook.selection.value[sheetId]
        record.value = Outcome()
        totalRestMs = 0
        paused.value = false
        val session = PracticeSession(
            id = 0, sheetMusicId = sheetId, startedAt = System.currentTimeMillis(),
            startedRealtimeMs = startMs, endedAt = null, durationSeconds = null,
            dailyMemo = null, status = PracticeSessionStatus.RUNNING,
        )
        active = scope.async {
            study.diagnostics.measure(com.example.littlestar.core.util.AppDiagnostics.Operation.PRACTICE_START, sheetId) {
                session.copy(id = repository.insertSession(session))
            }
        }
        onTick(true, 0)
        ticker = scope.launch {
            while (isActive) {
                delay(1_000)
                onTick(true, elapsed())
            }
        }
    }

    private fun rest(now: Long) = totalRestMs + if (paused.value) now - pauseMs else 0L
    private fun elapsed(now: Long = SystemClock.elapsedRealtime()) = (now - startMs - rest(now)) / 1_000L

    suspend fun stop(memo: String? = null) {
        val pending = active ?: return
        active = null
        ticker?.cancel()
        val endedAt = System.currentTimeMillis()
        val end = SystemClock.elapsedRealtime()
        val seconds = elapsed(end)
        val result = record.value.copy(restSeconds = (rest(end) / 1000).toInt())
        val currentTask = task
        val tempo = bpm()
        onTick(false, seconds)
        val session = pending.await()
        study.logSession(session.copy(
            endedAt = endedAt, durationSeconds = seconds.toInt(),
            dailyMemo = memo?.takeIf { it.isNotBlank() }, status = PracticeSessionStatus.COMPLETED,
        ), tempo, currentTask, result)
    }
}
