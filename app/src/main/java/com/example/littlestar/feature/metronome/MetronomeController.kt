package com.example.littlestar.feature.metronome

import android.os.SystemClock
import com.example.littlestar.data.audio.MetronomePlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToLong

/**
 * 메트로놈 엔진.
 *
 * 매 박자마다 고정 delay를 걸면 클릭 재생/스케줄링 시간이 누적되어 점점 밀리므로,
 * '다음 박자 예정 시각'을 기준으로 남은 시간만 대기해 오차를 누적시키지 않는다.
 * 태블릿 뷰어와 휴대폰 화면에서 공통으로 사용한다.
 */
class MetronomeController(
    private val scope: CoroutineScope,
    private val player: MetronomePlayer,
    private val diagnostics: com.example.littlestar.core.util.AppDiagnostics? = null,
) {
    private val _state = MutableStateFlow(MetronomeUiState())
    val state: StateFlow<MetronomeUiState> = _state.asStateFlow()

    private var job: Job? = null

    fun toggle() {
        diagnostics?.event(com.example.littlestar.core.util.AppDiagnostics.Event.METRONOME)
        if (_state.value.isPlaying) stop() else start()
    }

    fun setBpm(bpm: Int) {
        _state.update { it.copy(bpm = bpm.coerceIn(METRONOME_MIN_BPM, METRONOME_MAX_BPM)) }
    }

    private fun start() {
        if (_state.value.isPlaying) return
        _state.update { it.copy(isPlaying = true) }
        job = scope.launch(Dispatchers.Default) {
            var beatCounter = 0
            var nextTickMs = SystemClock.elapsedRealtime()
            while (isActive) {
                val waitMs = nextTickMs - SystemClock.elapsedRealtime()
                if (waitMs > 0) delay(waitMs)

                val bpm = _state.value.bpm
                val beat = beatCounter % METRONOME_BEATS_PER_BAR
                player.playClick()
                _state.update { it.copy(beat = beat) }
                beatCounter++

                val intervalMs = (60_000.0 / bpm).roundToLong().coerceAtLeast(1L)
                nextTickMs += intervalMs
                // 한 박자 이상 늦은 경우 몰아서 재생하지 않고 현재 시각 기준으로 다시 맞춘다.
                if (nextTickMs < SystemClock.elapsedRealtime()) {
                    nextTickMs = SystemClock.elapsedRealtime() + intervalMs
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        _state.update { it.copy(isPlaying = false, beat = 0) }
    }

    fun release() {
        stop()
        player.release()
    }
}
