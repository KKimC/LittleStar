package com.example.littlestar.feature.study

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.littlestar.core.util.formatPracticeTime
import com.example.littlestar.di.LocalAppContainer
import com.example.littlestar.domain.model.*

@Composable
internal fun NotebookCard(state: StudyState, song: StudySong, vm: StudyViewModel, running: Boolean) {
    val nav = LocalStudyNav.current
    val tasks = state.exercises.forSong(song.id, EntryType.TASK)
    val results = state.exercises.forSong(song.id, EntryType.RESULT)
    val selected by LocalAppContainer.current.study.notebook.selection.collectAsState()
    var editor by rememberSaveable(song.id) { mutableStateOf("") }
    var expand by rememberSaveable(song.id) { mutableStateOf(false) }
    val active = tasks.find { it.id == selected[song.id]?.id }
    LaunchedEffect(active) {
        if (selected[song.id] != active) vm.select(song.id, active)
    }
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        TextButton({ expand = !expand }) { Text("구간 ${tasks.count { it.done }}/${tasks.size} · 연습 기록") }
        TextButton({ editor = "new" }) { Text("구간 추가") }
        TextButton({ editor = "ask" }) { Text("레슨 질문") }
    }
    if (active != null) Caption("선택한 구간  ${active.title} · ${active.hand}")
    Questions(state, song.id, vm)
    if (expand) {
        tasks.forEach { task ->
            val logs = results.filter { it.task == task.id }
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(task.done, { vm.saveEntry(task.copy(done = it)) }, enabled = !running)
                Column(Modifier.weight(1f)) {
                    Text("${task.title}  ·  ${task.hand}")
                    Caption("${task.page}쪽 · 목표 ${task.goal}회" + (task.targetBpm?.let { " · $it BPM" } ?: ""))
                    Caption("누적 ${formatPracticeTime(logs.sumOf { it.seconds.toLong() })} · 성공 ${logs.sumOf { it.outcome.success }}회")
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                TextButton({ vm.select(song.id, if (active == task) null else task) }, enabled = !running) {
                    Text(if (active == task) "구간 해제" else "구간 선택")
                }
                if (song.pages >= task.page) TextButton({
                    vm.select(song.id, task)
                    nav.read(song.id)
                }, enabled = !running) { Text("${task.page}쪽 열기") }
                TextButton({ editor = task.id }, enabled = !running) { Text("과제 수정") }
            }
        }
        if (tasks.isEmpty()) Caption("구간을 추가하고 선택하면 다음 연습부터 구간별로 기록해요.")
        results.take(10).forEach { e ->
            val r = e.outcome
            Text("${e.at.localDay()}  ${e.title.ifBlank { "전체" }} · ${e.hand}", style = MaterialTheme.typography.titleSmall)
            Caption(listOfNotNull(formatPracticeTime(e.seconds.toLong()), "휴식 ${r.restSeconds}초",
                r.count?.let { "성공 ${r.success} / 실패 ${r.failed}" }, e.actual?.let { "실제 $it BPM" },
                e.targetBpm?.let { "목표 $it BPM" }, r.difficulty.ifBlank { null }).joinToString(" · "))
        }
    }
    if (editor.isNotBlank()) {
        val entry = tasks.find { it.id == editor }
        ExerciseEditor(song, entry, editor == "ask", { editor = "" }) { e, remove ->
            vm.saveEntry(e, remove)
            expand = true
            editor = ""
        }
    }
}

@Composable
private fun ExerciseEditor(song: StudySong, old: Exercise?, ask: Boolean, close: () -> Unit,
                           save: (Exercise, Boolean) -> Unit) {
    var title by rememberSaveable { mutableStateOf(old?.title ?: "") }
    var hand by rememberSaveable { mutableStateOf(old?.hand ?: "양손") }
    var bpm by rememberSaveable { mutableStateOf(old?.targetBpm?.toString() ?: "") }
    var goal by rememberSaveable { mutableStateOf(old?.goal?.toString() ?: "3") }
    var page by rememberSaveable { mutableStateOf(old?.page?.toString() ?: "1") }
    var delete by rememberSaveable { mutableStateOf(false) }
    val valid = title.isNotBlank() && (ask || ((bpm.isBlank() || bpm.toIntOrNull() in 20..300) &&
        goal.toIntOrNull() in 1..999 && page.toIntOrNull() in 1..song.pages.takeIf { it > 0 }.let { it ?: 999 }))
    AlertDialog(onDismissRequest = close, title = { Text(if (ask) "선생님께 여쭤볼 질문" else "구간 과제") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(title, { title = it.take(500) }, label = { Text(if (ask) "질문" else "구간 · 예) 1악장 9~16마디") })
                if (!ask) {
                    Choices(listOf("양손", "오른손", "왼손"), hand, { it }) { hand = it }
                    NumberBox("시작 쪽", page) { page = it }
                    NumberBox("목표 BPM · 선택", bpm) { bpm = it }
                    NumberBox("목표 횟수", goal) { goal = it }
                    if (song.pages > 0) Caption("악보 1~${song.pages}쪽 · BPM 20~300")
                }
                if (old != null) TextButton({ if (delete) save(old, true) else delete = true }) {
                    Text(if (delete) "기록은 유지하고 과제 삭제 확인" else "과제 삭제")
                }
            }
        }, confirmButton = { Button({
            val type = if (ask) EntryType.QUESTION else EntryType.TASK
            save((old ?: Exercise(song.id, type, title)).copy(title = title.trim(), page = page.toInt(),
                hand = hand, targetBpm = bpm.toIntOrNull(), goal = if (ask) 0 else goal.toInt()), false)
        }, enabled = valid) { Text("저장") } }, dismissButton = { TextButton(close) { Text("취소") } })
}

@Composable
internal fun Questions(state: StudyState, id: Long, vm: StudyViewModel) {
    val entries = state.exercises.forSong(id, EntryType.QUESTION)
    var resolved by rememberSaveable(id) { mutableStateOf(false) }
    entries.filter { !it.done || resolved }.forEach { q ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(q.done, { vm.saveEntry(q.copy(done = it)) })
            Text("질문  ${q.title}", Modifier.weight(1f))
        }
    }
    if (entries.any { it.done }) TextButton({ resolved = !resolved }) {
        Text(if (resolved) "해결한 질문 접기" else "해결한 질문 ${entries.count { it.done }}개")
    }
}

@Composable
internal fun HanonChooser(state: StudyState, vm: StudyViewModel) {
    var open by rememberSaveable { mutableStateOf(false) }
    val routine = state.routine
    TextButton({ open = true }) { Text("하농 루틴") }
    if (!open) return
    var values by rememberSaveable { mutableStateOf(routine?.title.orEmpty()) }
    var rotate by rememberSaveable { mutableStateOf(routine?.done ?: false) }
    val numbers = values.split(',').map { it.trim().toIntOrNull() }
    AlertDialog(onDismissRequest = { open = false }, title = { Text("하농 1~60번") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Choices(listOf(false, true), rotate, { if (it) "하루 한 곡씩 순환" else "매일 모두" }) { rotate = it }
                OutlinedTextField(values, { values = it.take(250) }, label = { Text("번호 · 예) 1,3,5,8") })
                Caption("입력한 순서대로 오늘부터 시작해요. 따로 연습 목록에 넣은 곡은 매일 유지돼요.")
                if (routine != null) TextButton({ vm.saveEntry(routine, true); open = false }) { Text("루틴 해제") }
            }
        }, confirmButton = { Button({
            vm.saveEntry(Exercise(0, EntryType.HANON, numbers.distinct().joinToString(","), id = "hanon", done = rotate))
            open = false
        }, enabled = numbers.all { it in 1..60 }) { Text("적용") } },
        dismissButton = { TextButton({ open = false }) { Text("취소") } })
}
