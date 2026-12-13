package com.example.littlestar.feature.lake

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.littlestar.data.audio.AudioPlayer
import com.example.littlestar.data.audio.AudioRecorder
import com.example.littlestar.di.*
import com.example.littlestar.domain.lake.*
import com.example.littlestar.domain.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.*

@Composable
internal fun lakeViewModel(): LakeViewModel {
    val app = LocalAppContainer.current
    return viewModel { LakeViewModel(app) }
}

internal class LakeViewModel(val app: AppContainer) : ViewModel() {
    val lake = app.lake
    val archive = lake.archive
    private val player = AudioPlayer()
    val playing = MutableStateFlow<Long?>(null)
    val message = MutableStateFlow<String?>(null)
    val playable = archive.filterNotNull().map { a ->
        a.state.recordings.filter { app.recordingFileStorage.toFile(it.fileName).isFile }.map { it.id }.toSet()
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(), emptySet())
    fun stop() {
        player.stop()
        playing.value = null
    }
    override fun onCleared() { stop() }
    fun play(row: Recording) {
        if (playing.value == row.id) return stop()
        stop()
        if (app.metronomeController.state.value.isPlaying || AudioRecorder.recording) {
            message.value = "메트로놈과 녹음을 멈춘 뒤 재생해 주세요."
            return
        }
        try {
            player.play(app.recordingFileStorage.toFile(row.fileName)) { playing.value = null }
            playing.value = row.id
        } catch (_: Exception) {
            stop()
            message.value = "녹음 파일을 확인할 수 없어요. 동기화 상태를 확인해 주세요."
        }
    }
    fun save(action: suspend () -> Unit) = app.appScope.launch {
        try { action() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { message.value = "저장하지 못했어요. 다시 시도해 주세요." }
    }
    suspend fun afterDelete(a: LakeArchive, id: Long, month: YearMonth) = withContext(Dispatchers.Default) {
        a.atlas.project(month, lakeDays(a.state.sessions.filterNot { it.id == id }, a.zone)).count
    }

    val finish = MutableStateFlow<Finish?>(null)
    // 연습 화면을 벗어나 홈으로 돌아온 기기에서만 한 번 표시한다.
    fun onHome(a: LakeArchive, id: Long) {
        val row = a.state.sessions.firstOrNull { it.id == id } ?: return
        if (!app.study.localFinish.compareAndSet(id, null)) return
        viewModelScope.launch {
            val day = a.byDate[a.today] ?: return@launch
            if (row !in day.sessions) return@launch
            val old = withContext(Dispatchers.Default) {
                lakeDays(day.sessions.filterNot { it.id == id }, a.zone).find { it.date == a.today }?.net ?: 0L
            }
            val birth = old < 60_000 && day.star && app.study.claimLake("star-${a.today}")
            val shape = birth && a.current.count == 12 && app.study.claimLake("shape-${a.month}")
            val badge = a.badges.filter { !it.quiet && it.date == a.today && it.id.startsWith("L") }
                .filter { app.study.claimLake("badge-${it.id}") }.firstOrNull()
            val label = when {
                shape -> "${a.current.shape} 완성 · 열두 별이 이은 밤"
                birth -> "오늘의 별이 떴어요"
                old > 0 -> "오늘 연습에 ${duration(day.net - old)} 추가"
                else -> "오늘 연습 ${duration(day.net)} 기록"
            }
            finish.value = Finish(id, label, birth, shape, badge?.title)
        }
    }
}

internal data class Finish(val id: Long, val label: String, val birth: Boolean, val shape: Boolean, val badge: String?)
