package com.example.littlestar.feature.practice

import android.os.SystemClock
import com.example.littlestar.data.audio.AudioPlayer
import com.example.littlestar.data.audio.AudioRecorder
import com.example.littlestar.data.storage.RecordingFileStorage
import com.example.littlestar.domain.model.Recording
import com.example.littlestar.domain.repository.RecordingRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class RecordingUiState(
    val isRecording: Boolean = false,
    val recordingElapsedSeconds: Long = 0L,
    val playingRecordingId: Long? = null,
    val message: String? = null,
)

/** 녹음은 화면이 닫혀도 DB 저장을 끝내고, 삭제한 곡의 오디오는 다시 만들지 않는다. */
class RecordingController(
    private val sheetId: Long,
    private val recordings: RecordingRepository,
    private val files: RecordingFileStorage,
    private val recorder: AudioRecorder,
    private val scope: CoroutineScope,
    private val saveScope: CoroutineScope,
) {
    private val player = AudioPlayer()
    private val current = MutableStateFlow(RecordingUiState())
    val state = current.asStateFlow()
    private var path: String? = null
    private var ticker: Job? = null
    private var startTime = 0L

    fun message(value: String?) = current.update { it.copy(message = value) }

    fun start() {
        if (path != null) return
        stopPlayback()
        val name = files.newRelativePath(sheetId)
        try {
            recorder.start(files.prepareFile(name))
        } catch (e: Exception) {
            files.toFile(name).delete()
            message("녹음을 시작하지 못했습니다. 마이크와 저장 공간을 확인하세요.")
            return
        }
        startTime = System.currentTimeMillis()
        path = name
        val started = SystemClock.elapsedRealtime()
        current.value = RecordingUiState(isRecording = true)
        ticker = scope.launch {
            while (isActive) {
                delay(1_000)
                current.update {
                    it.copy(recordingElapsedSeconds = (SystemClock.elapsedRealtime() - started) / 1_000)
                }
            }
        }
    }

    fun stop() {
        val name = path ?: return
        path = null
        ticker?.cancel()
        val created = startTime
        val duration = recorder.stop()
        current.value = RecordingUiState()
        saveScope.launch {
            if (duration <= 0) {
                files.delete(name)
                message("녹음이 너무 짧거나 저장되지 않았습니다.")
                return@launch
            }
            try {
                recordings.insertRecording(Recording(
                    id = 0, sheetMusicId = sheetId, fileName = name, durationSeconds = duration,
                    createdAt = created, isRepresentative = false,
                ))
            } catch (e: android.database.sqlite.SQLiteConstraintException) {
                files.delete(name)
            } catch (e: Exception) {
                message("녹음 정보를 저장하지 못했습니다.")
            }
        }
    }

    fun stopPlayback() {
        player.stop()
        current.update { it.copy(playingRecordingId = null) }
    }

    fun play(recording: Recording) {
        if (path != null) return
        val wasPlaying = current.value.playingRecordingId == recording.id
        stopPlayback()
        if (wasPlaying) return
        try {
            player.play(files.toFile(recording.fileName)) {
                current.update { it.copy(playingRecordingId = null) }
            }
            current.update { it.copy(playingRecordingId = recording.id) }
        } catch (e: Exception) {
            stopPlayback()
            message("녹음을 열 수 없습니다. 파일과 동기화 상태를 확인하세요.")
        }
    }

    fun close() {
        stop()
        stopPlayback()
    }
}
