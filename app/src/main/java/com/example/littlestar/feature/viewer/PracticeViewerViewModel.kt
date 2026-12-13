package com.example.littlestar.feature.viewer

import com.example.littlestar.feature.practice.RecordingController
import kotlinx.coroutines.CoroutineScope
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.littlestar.data.audio.AudioRecorder
import com.example.littlestar.data.audio.MetronomePlayer
import com.example.littlestar.data.storage.RecordingFileStorage
import com.example.littlestar.feature.practice.PracticeClock
import com.example.littlestar.domain.model.SheetPage
import com.example.littlestar.domain.repository.PracticeRepository
import com.example.littlestar.domain.repository.RecordingRepository
import com.example.littlestar.domain.usecase.GetSheetDetailUseCase
import com.example.littlestar.feature.metronome.MetronomeController
import com.example.littlestar.feature.metronome.MetronomeUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PracticeViewerUiState(
    val title: String = "",
    val pageCount: Int = 1,
    val pages: List<SheetPage> = emptyList(),
    val lessonNote: String? = null,
    val isRunning: Boolean = false,
    val elapsedSeconds: Long = 0L,
    val memoText: String = "",
    val inkEnabled: Boolean = false,
    val inkBrushType: InkBrushType = InkBrushType.PEN,
    val inkColor: Color = InkSwatch.GRAPHITE.color,
    val inkSize: Float = 4f,
)

class PracticeViewerViewModel(
    private val sheetId: Long,
    getSheetDetail: GetSheetDetailUseCase,
    practiceRepository: PracticeRepository,
    private val recordingRepository: RecordingRepository,
    private val recordingFileStorage: RecordingFileStorage,
    audioRecorder: AudioRecorder,
    private val saveScope: CoroutineScope,
    private val metronomePlayer: MetronomePlayer,
    private val study: com.example.littlestar.data.repository.StudyRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(PracticeViewerUiState())
    val uiState: StateFlow<PracticeViewerUiState> = _uiState.asStateFlow()

    private val audio = RecordingController(
        sheetId, recordingRepository, recordingFileStorage, audioRecorder, viewModelScope, saveScope,
    )
    val recordingUiState = audio.state
    fun consumeAudioMessage() = audio.message(null)

    private val metronome = MetronomeController(viewModelScope, metronomePlayer)
    val metronomeUiState: StateFlow<MetronomeUiState> = metronome.state

    private var usedBpm = false
    internal val clock = PracticeClock(sheetId, practiceRepository, viewModelScope, study, {
        metronome.state.value.bpm.takeIf { usedBpm || metronome.state.value.isPlaying }
    }) { running, elapsed ->
        _uiState.update { it.copy(isRunning = running, elapsedSeconds = elapsed) }
    }

    init {
        viewModelScope.launch {
            study.plans.first()[sheetId]?.bpm?.let { if (!usedBpm) metronome.setBpm(it) }
            getSheetDetail(sheetId).collect { detail ->
                _uiState.update {
                    it.copy(
                        title = detail?.sheet?.title ?: "",
                        pageCount = (detail?.pages?.size ?: 0).coerceAtLeast(1),
                        pages = detail?.pages ?: emptyList(),
                        lessonNote = detail?.sheet?.lessonNote,
                    )
                }
            }
        }
    }

    fun startPractice() = clock.start()

    suspend fun stopPractice() {
        clock.stop(_uiState.value.memoText)
        updateMemo("")
    }

    fun updateMemo(text: String) {
        _uiState.update { it.copy(memoText = text) }
    }

    fun toggleInk() {
        _uiState.update { it.copy(inkEnabled = !it.inkEnabled) }
    }

    fun setInkBrushType(type: InkBrushType) {
        _uiState.update { it.copy(inkBrushType = type) }
    }

    fun setInkColor(color: Color) {
        _uiState.update { it.copy(inkColor = color) }
    }

    fun setInkSize(size: Float) {
        _uiState.update { it.copy(inkSize = size.coerceIn(INK_MIN_SIZE, INK_MAX_SIZE)) }
    }

    fun startRecording() {
        viewModelScope.launch {
            if (study.goal.first().quietRecording) metronome.stop()
            audio.start()
        }
    }
    fun stopRecording() = audio.stop()

    /** 메트로놈 재생/정지를 토글한다. */
    fun toggleMetronome() {
        usedBpm = true
        metronome.toggle()
        saveBpm()
    }

    private fun saveBpm() {
        val bpm = metronome.state.value.bpm
        saveScope.launch { study.change(sheetId) { it.copy(bpm = bpm) } }
    }

    /** BPM을 설정한다. 재생 중이면 다음 박자부터 새 속도가 적용된다. */
    fun setMetronomeBpm(bpm: Int) {
        usedBpm = true
        metronome.setBpm(bpm)
        saveBpm()
    }

    override fun onCleared() {
        metronome.release()
        audio.close()
        super.onCleared()
    }
}
