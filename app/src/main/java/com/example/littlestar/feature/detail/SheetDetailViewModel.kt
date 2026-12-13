package com.example.littlestar.feature.detail

import android.net.Uri
import com.example.littlestar.feature.practice.RecordingController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.littlestar.data.audio.AudioRecorder
import com.example.littlestar.data.storage.RecordingFileStorage
import com.example.littlestar.feature.practice.PracticeClock
import com.example.littlestar.domain.model.Recording
import com.example.littlestar.domain.model.SheetDetail
import com.example.littlestar.domain.model.SheetDirectory
import com.example.littlestar.domain.repository.PracticeRepository
import com.example.littlestar.domain.repository.RecordingRepository
import com.example.littlestar.domain.repository.SheetRepository
import com.example.littlestar.data.repository.StudyRepository
import com.example.littlestar.feature.metronome.MetronomeController
import kotlinx.coroutines.flow.first
import com.example.littlestar.domain.usecase.GetSheetDetailUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SheetDetailUiState(val detail: SheetDetail? = null)

/** 연습 타이머 UI 상태(휴대폰 모드에서 사용). */
data class PracticeTimerUiState(
    val isRunning: Boolean = false,
    val elapsedSeconds: Long = 0L,
)

class SheetDetailViewModel(
    private val sheetId: Long,
    getSheetDetail: GetSheetDetailUseCase,
    private val sheetRepository: SheetRepository,
    private val practiceRepository: PracticeRepository,
    private val study: StudyRepository,
    private val metronome: MetronomeController,
    private val recordingRepository: RecordingRepository,
    private val recordingFileStorage: RecordingFileStorage,
    audioRecorder: AudioRecorder,
    private val saveScope: CoroutineScope,
) : ViewModel() {

    val uiState: StateFlow<SheetDetailUiState> = getSheetDetail(sheetId)
        .map { SheetDetailUiState(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SheetDetailUiState())

    val directories: StateFlow<List<SheetDirectory>> = sheetRepository.observeDirectories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recordings: StateFlow<List<Recording>> = recordingRepository.observeRecordings(sheetId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val audio = RecordingController(
        sheetId, recordingRepository, recordingFileStorage, audioRecorder, viewModelScope, saveScope,
    )
    val recordingUiState = audio.state
    fun consumeAudioMessage() = audio.message(null)

    private val _practiceTimer = MutableStateFlow(PracticeTimerUiState())
    val practiceTimer: StateFlow<PracticeTimerUiState> = _practiceTimer.asStateFlow()


    private var usedBpm = false
    internal val clock = PracticeClock(sheetId, practiceRepository, viewModelScope, study, {
        metronome.state.value.bpm.takeIf { usedBpm || metronome.state.value.isPlaying }
    }) { running, elapsed ->
        _practiceTimer.value = PracticeTimerUiState(running, elapsed)
    }

    fun applyPlanBpm(value: Int?) {
        usedBpm = value != null
        if (value != null) metronome.setBpm(value)
    }

    fun setBpm(value: Int) {
        usedBpm = true
        metronome.setBpm(value)
        saveBpm()
    }
    private fun saveBpm() {
        val bpm = metronome.state.value.bpm
        saveScope.launch { study.change(sheetId) { it.copy(bpm = bpm) } }
    }
    fun toggleBeat() {
        usedBpm = true
        metronome.toggle()
        saveBpm()
    }

    fun startPractice() {
        if (metronome.state.value.isPlaying) usedBpm = true
        clock.start()
    }
    suspend fun stopPractice(memo: String? = null) = clock.stop(memo)

    init {
        viewModelScope.launch { study.plans.first()[sheetId]?.bpm?.let { if (!usedBpm) metronome.setBpm(it) } }
    }

    fun saveLessonNote(note: String) {
        viewModelScope.launch { sheetRepository.updateLessonNote(sheetId, note.ifBlank { null }) }
    }

    enum class MoveState { READY, SAVING, FAILED }

    private val _moveState = MutableStateFlow(MoveState.READY)
    val moveState = _moveState.asStateFlow()

    fun moveSheet(directoryId: Long, selectDirectory: (Long) -> Unit) {
        if (_moveState.value == MoveState.SAVING) return
        _moveState.value = MoveState.SAVING
        // 바로 뒤로 가도 이동과 동기화 예약을 끝내고, 저장에 성공한 폴더만 연다.
        saveScope.launch {
            try {
                sheetRepository.moveSheet(sheetId, directoryId)
                selectDirectory(directoryId)
                _moveState.value = MoveState.READY
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _moveState.value = MoveState.FAILED
            }
        }
    }

    fun deleteSession(sessionId: Long) {
        viewModelScope.launch { practiceRepository.deleteSession(sessionId) }
    }

    suspend fun deleteSheet() {
        audio.close()
        study.change(sheetId) { it.copy(trashedAt = System.currentTimeMillis()) }
    }

    fun startRecording() {
        viewModelScope.launch {
            if (study.goal.first().quietRecording) metronome.stop()
            audio.start()
        }
    }
    fun stopRecording() = audio.stop()

    fun togglePlayback(recording: Recording) = audio.play(recording)

    fun deleteRecording(recording: Recording) {
        if (audio.state.value.playingRecordingId == recording.id) audio.stopPlayback()
        viewModelScope.launch {
            recordingRepository.deleteRecording(recording.id)
            recordingFileStorage.delete(recording.fileName)
        }
    }

    fun setRepresentativeRecording(recording: Recording) {
        viewModelScope.launch {
            recordingRepository.setRepresentativeRecording(sheetId, recording.id)
        }
    }

    fun toggleRepresentativeRecording(recording: Recording) {
        viewModelScope.launch {
            if (recording.isRepresentative) {
                recordingRepository.clearRepresentativeRecording(sheetId)
            } else {
                recordingRepository.setRepresentativeRecording(sheetId, recording.id)
            }
        }
    }

    fun exportRecording(recording: Recording, targetUri: Uri) {
        viewModelScope.launch {
            val ok = recordingFileStorage.exportRecording(recording.fileName, targetUri)
            audio.message(if (ok) "녹음을 내보냈습니다." else "녹음을 내보내지 못했습니다.")
        }
    }

    fun importRecording(sourceUri: Uri) {
        viewModelScope.launch {
            val imported = recordingFileStorage.importRecording(sheetId, sourceUri)
                ?: return@launch audio.message("재생 가능한 오디오 파일을 선택하세요.")
            recordingRepository.insertRecording(
                Recording(
                    id = 0,
                    sheetMusicId = sheetId,
                    fileName = imported.fileName,
                    durationSeconds = imported.durationSeconds,
                    createdAt = System.currentTimeMillis(),
                    isRepresentative = false,
                )
            )
        }
    }

    override fun onCleared() {
        audio.close()
        super.onCleared()
    }
}
