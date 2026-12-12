package com.example.littlestar.feature.metronome

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.StateFlow

/**
 * 공유 [MetronomeController]를 화면에서 사용하기 위한 얇은 ViewModel.
 * 여러 화면이 같은 컨트롤러를 감싸므로 재생 상태/BPM이 화면 간에 유지된다.
 */
class MetronomeViewModel(
    private val controller: MetronomeController,
) : ViewModel() {

    val state: StateFlow<MetronomeUiState> = controller.state

    fun toggle() = controller.toggle()
    fun setBpm(bpm: Int) = controller.setBpm(bpm)
}
