package com.example.littlestar.data.audio

import android.media.AudioManager
import android.media.ToneGenerator

/**
 * 메트로놈 클릭음을 재생하는 얇은 래퍼.
 * 별도 오디오 파일 없이 [ToneGenerator]로 짧은 비프음을 낸다.
 * [ToneGenerator] 초기화에 실패하는 기기가 있을 수 있으므로 조용히 무시한다.
 */
class MetronomePlayer {

    private var toneGenerator: ToneGenerator? = null
    private var initialized = false

    private fun ensureTone(): ToneGenerator? {
        if (!initialized) {
            initialized = true
            toneGenerator = runCatching {
                ToneGenerator(AudioManager.STREAM_MUSIC, 100)
            }.getOrNull()
        }
        return toneGenerator
    }

    /** 한 번 클릭음을 낸다. 모든 박자를 동일한 소리로 재생한다. */
    fun playClick() {
        val tone = ensureTone() ?: return
        runCatching { tone.startTone(ToneGenerator.TONE_PROP_BEEP, 35) }
    }

    /** 재생 리소스를 해제한다. */
    fun release() {
        runCatching { toneGenerator?.release() }
        toneGenerator = null
        initialized = false
    }
}
