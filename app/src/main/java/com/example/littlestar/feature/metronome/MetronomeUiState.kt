package com.example.littlestar.feature.metronome

/** 메트로놈 BPM 허용 범위와 한 마디의 박자 수(4/4 기준). */
const val METRONOME_MIN_BPM = 30
const val METRONOME_MAX_BPM = 240
const val METRONOME_BEATS_PER_BAR = 4

/**
 * 메트로놈 UI 상태.
 * [beat]는 현재 박자 위치(0 = 첫 박자)로, 버튼 펄스 애니메이션에 사용한다.
 */
data class MetronomeUiState(
    val isPlaying: Boolean = false,
    val bpm: Int = 90,
    val beat: Int = 0,
)
