package com.example.littlestar.feature.study

import androidx.compose.runtime.Composable
import com.example.littlestar.data.storage.LessonPreview
import com.example.littlestar.data.storage.LessonProblem
import kotlinx.coroutines.CancellationException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.littlestar.di.AppContainer
import com.example.littlestar.di.LocalAppContainer
import com.example.littlestar.domain.model.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

data class LessonDraft(
    val started: Long,
    val day: LocalDate,
    val next: LocalDate?,
    val note: String = "",
    val lines: List<LessonItem> = emptyList(),
    val saving: Boolean = false,
    val error: String? = null,
)

internal data class LessonImportState(
    val busy: Boolean = false, val preview: LessonPreview? = null, val message: String? = null,
)

class StudyViewModel(private val app: AppContainer) : ViewModel() {
    private val study = app.study
    val state = study.state.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StudyState())
    val directories = app.sheetRepository.observeDirectories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private val drafts = LessonDraftStore(app.practicePrefs)
    private val editor = MutableStateFlow(drafts.read())
    private fun edit(value: LessonDraft?) {
        drafts.write(value)
        editor.value = value
    }
    val draft = editor.asStateFlow()
    private val incoming = MutableStateFlow(LessonImportState())
    internal val lessonImport = incoming.asStateFlow()
    internal val inbox = app.dots.status

    fun checkLessons() {
        app.appScope.launch { app.dots.check() }
    }

    private fun importTask(work: suspend () -> LessonImportState) {
        if (incoming.value.busy) return
        incoming.value = LessonImportState(busy = true)
        viewModelScope.launch {
            incoming.value = try { work() }
            catch (e: CancellationException) { throw e }
            catch (e: LessonProblem) { LessonImportState(message = e.message) }
            catch (_: Exception) { LessonImportState(message = "레슨 반영 실패 · 저장 공간과 파일을 확인해 주세요.") }
        }
    }

    fun readLesson(uri: android.net.Uri) = importTask {
        LessonImportState(preview = app.lessonInbox.open(uri))
    }

    fun acceptLesson() {
        val preview = incoming.value.preview ?: return
        importTask {
            app.lessonInbox.apply(preview)
            LessonImportState(message = "레슨 ${preview.lesson.changes.size}곡을 반영했어요. 연습할 곡은 홈에서 직접 교체하세요.")
        }
    }

    fun closeImport() {
        if (!incoming.value.busy) incoming.value = LessonImportState()
    }

    fun saveEntry(entry: Exercise, remove: Boolean = false) {
        app.appScope.launch {
            val op = if (remove) com.example.littlestar.core.util.AppDiagnostics.Operation.EXERCISE_DELETE
                else com.example.littlestar.core.util.AppDiagnostics.Operation.EXERCISE_SAVE
            app.diagnostics.measure(op) { study.notebook.save(entry, remove) }
        }
    }

    fun select(song: Long, task: Exercise?) {
        study.notebook.select(song, task)
        if (task != null) app.rememberPage(song, task.page - 1)
    }

    fun change(song: StudySong, block: (Plan) -> Plan) {
        app.appScope.launch { study.change(song.id, block) }
    }

    private val busy = MutableStateFlow(false)
    val routineBusy = busy.asStateFlow()
    private val error = MutableStateFlow<String?>(null)
    val routineError = error.asStateFlow()
    fun clearRoutineError() { error.value = null }

    private fun routineAction(scope: kotlinx.coroutines.CoroutineScope = app.appScope, action: suspend () -> Unit) {
        if (!busy.compareAndSet(false, true)) return
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error.value = "연습 목록을 저장하지 못했어요. 다시 시도해 주세요."
            } finally {
                busy.value = false
            }
        }
    }

    fun move(id: Long, step: Int) = routineAction { study.move(id, step) }

    fun editRoutine(from: Long?, to: Long?, minutes: Int? = null) = routineAction {
        if (!study.editRoutine(from, to, minutes)) {
            error.value = "목록이 변경됐어요. 곡을 다시 확인해 주세요."
        }
    }

    fun startRoutine(restart: Boolean, open: (LongArray) -> Unit) = routineAction(viewModelScope) {
        val latest = study.state.first()
        val songs = if (restart) latest.current else latest.remaining
        if (songs.isEmpty()) return@routineAction
        if (restart) {
            study.notebook.save(Exercise(0, EntryType.ROUTINE_START, "처음부터 연습", id = "routine-start"))
        }
        val at = System.currentTimeMillis()
        app.appScope.launch {
            try { study.snapshotRoutine(songs, latest.goal, at) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error.value = "연습 시작 당시의 목표를 저장하지 못했어요." }
        }
        open(songs.map { it.id }.toLongArray())
    }

    fun newDirectory(name: String) {
        app.appScope.launch {
            app.getSheetsUseCase.selectDirectory(app.getSheetsUseCase.addDirectory(name.trim()))
            app.syncSoonIfEnabled()
        }
    }

    fun addPaper(title: String, folder: Long, onAdded: (Long) -> Unit) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val id = app.sheetRepository.insertSheet(SheetMusic(0L, title.trim(), null, folder, null, null, now, now))
            app.getSheetsUseCase.selectDirectory(folder)
            app.markChanged(id, "종이 악보")
            onAdded(id)
        }
    }

    fun purge(id: Long) {
        app.appScope.launch {
            if (study.get(id).trashedAt != null) app.deleteSheetUseCase(id)
            app.syncSoonIfEnabled()
        }
    }

    fun startLesson() {
        // 홈에서 바로 열 때는 새 화면의 첫 빈 상태 대신 실제 연습 목록을 기다린다.
        if (editor.value != null) return
        viewModelScope.launch {
            val songs = study.state.first().lessonSongs
            if (editor.value != null) return@launch
            val day = LocalDate.now()
            edit(LessonDraft(System.currentTimeMillis(), day, day.plusWeeks(1),
                lines = songs.map { it.line(it.plan.stage) }))
        }
    }

    private fun StudySong.line(stage: Stage) = LessonItem(id, title, stage, "", plan.assignment)
    fun revise(block: (LessonDraft) -> LessonDraft) {
        val old = editor.value ?: return
        if (!old.saving) edit(block(old))
    }
    fun add(song: StudySong, stage: Stage) = revise { draft ->
        if (draft.lines.any { it.sheetId == song.id }) draft else draft.copy(lines = draft.lines + song.line(stage))
    }
    fun cancel() { if (editor.value?.saving == false) edit(null) }
    fun save() {
        val d = editor.value ?: return
        if (d.saving) return
        editor.value = d.copy(saving = true)
        viewModelScope.launch {
            try {
                val date = if (d.day == d.started.localDay()) d.started else
                    d.day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                study.saveLesson(date, d.next?.toEpochDay(), d.note, d.lines)
                edit(null)
            } catch (e: Exception) {
                editor.value = d.copy(error = "저장하지 못했어요. 곡과 저장 공간을 확인해 주세요.")
            }
        }
    }
}

@Composable
internal fun studyViewModel(): StudyViewModel {
    val app = LocalAppContainer.current
    return viewModel { StudyViewModel(app) }
}
