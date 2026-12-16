package com.example.littlestar.feature.practice

import android.os.SystemClock
import com.example.littlestar.domain.lake.ActiveTrace
import com.example.littlestar.domain.model.Outcome
import com.example.littlestar.domain.model.Exercise
import kotlinx.coroutines.flow.MutableStateFlow
import com.example.littlestar.domain.model.PracticeSession
import com.example.littlestar.domain.model.PracticeSessionStatus
import com.example.littlestar.domain.repository.PracticeRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.completeWith
import kotlinx.coroutines.withContext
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
    private var trace = ActiveTrace()
    val star = MutableStateFlow(false)
    private var nextSave = 15_000L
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
        if (paused.value) trace.resume(now - startMs) else trace.pause(now - startMs)
        paused.value = !paused.value
        checkpoint(now)
        study.diagnostics.event(if (paused.value) com.example.littlestar.core.util.AppDiagnostics.Event.PRACTICE_PAUSE
            else com.example.littlestar.core.util.AppDiagnostics.Event.PRACTICE_RESUME, sheetId)
    }

    private fun checkpoint(now: Long) {
        val pending = active ?: return
        val offset = now - startMs
        val net = offset - rest(now)
        if (net <= 0) return
        val saved = trace.snapshot(offset)
        nextSave = minOf(net + 15_000, (net / 60_000 + 1) * 60_000)
        scope.launch {
            val row = pending.await()
            val left = study.checkpoint(row.copy(endedAt = row.startedAt + offset,
                durationSeconds = (net / 1000).toInt(), lakeTrace = saved))
            if (active === pending && left != null) {
                star.value = left == 0L
                if (left > 0) nextSave = minOf(nextSave, net + left)
            }
        }
    }

    fun start() {
        if (active != null) return
        startMs = SystemClock.elapsedRealtime()
        trace = ActiveTrace()
        star.value = false
        nextSave = 15_000
        task = study.notebook.selection.value[sheetId]
        record.value = Outcome()
        totalRestMs = 0
        paused.value = false
        val session = PracticeSession(
            id = 0, sheetMusicId = sheetId, startedAt = System.currentTimeMillis(),
            startedRealtimeMs = startMs, endedAt = null, durationSeconds = null,
            dailyMemo = null, status = PracticeSessionStatus.RUNNING, lakeTrace = trace.snapshot(0),
        )
        // 화면이 닫혀도 이미 시작한 DB 삽입과 종료 저장은 끝까지 마친다.
        // 타이머와 중간 저장만 화면 생명주기를 따른다.
        val inserted = CompletableDeferred<PracticeSession>()
        active = inserted
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) {
                inserted.completeWith(runCatching {
                    study.diagnostics.measure(com.example.littlestar.core.util.AppDiagnostics.Operation.PRACTICE_START, sheetId) {
                        session.copy(id = repository.insertSession(session))
                    }
                })
            }
        }
        onTick(true, 0)
        ticker = scope.launch {
            while (isActive) {
                delay(1_000)
                val now = SystemClock.elapsedRealtime()
                if (!paused.value && now - startMs - rest(now) >= nextSave) checkpoint(now)
                onTick(true, elapsed(now))
            }
        }
    }

    private fun rest(now: Long) = totalRestMs + if (paused.value) now - pauseMs else 0L
    private fun elapsed(now: Long = SystemClock.elapsedRealtime()) = (now - startMs - rest(now)) / 1_000L

    suspend fun stop(memo: String? = null) {
        val pending = active ?: return
        active = null
        ticker?.cancel()
        val end = SystemClock.elapsedRealtime()
        val offset = end - startMs
        val saved = trace.snapshot(offset)
        val seconds = elapsed(end)
        val result = record.value.copy(restSeconds = (rest(end) / 1000).toInt())
        val currentTask = task
        val tempo = bpm()
        onTick(false, seconds)
        withContext(NonCancellable) {
            val session = pending.await()
            study.logSession(session.copy(
                endedAt = session.startedAt + offset, durationSeconds = seconds.toInt(), lakeTrace = saved,
                dailyMemo = memo?.takeIf { it.isNotBlank() }, status = PracticeSessionStatus.COMPLETED,
            ), tempo, currentTask, result)
        }
    }
}
