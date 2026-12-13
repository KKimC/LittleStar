package com.example.littlestar.feature.study

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.littlestar.core.design.components.*
import com.example.littlestar.core.util.*
import com.example.littlestar.domain.model.*
import java.time.LocalDate

private val quickStages = listOf(Stage.PASS, Stage.AGAIN, Stage.PREVIEW)
private val otherStages = listOf(Stage.WORK, Stage.CHECK, Stage.HOLD, Stage.REVIEW, Stage.KEEP)

@Composable
private fun LessonStage(stage: Stage, select: (Stage) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        quickStages.forEach { choice ->
            FilterChip(stage == choice, { select(choice) }, { Text(choice.label) })
        }
        Box {
            val other = stage in otherStages
            FilterChip(other, { expanded = true }, { Text(if (other) stage.label else "더보기") },
                trailingIcon = { Text("▾") })
            DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                otherStages.forEach { choice ->
                    DropdownMenuItem(text = { Text(choice.label) }, onClick = {
                        expanded = false
                        select(choice)
                    })
                }
            }
        }
    }
}

@Composable
private fun DayButton(label: String, day: LocalDate, select: (LocalDate) -> Unit) {
    val context = LocalContext.current
    OutlinedButton({
        android.app.DatePickerDialog(context, { _, y, m, d -> select(LocalDate.of(y, m + 1, d)) },
            day.year, day.monthValue - 1, day.dayOfMonth).show()
    }) { Text("$label  $day") }
}

@Composable
fun LessonScreen(state: StudyState, vm: StudyViewModel, draft: LessonDraft?) {
    val nav = LocalStudyNav.current
    var choose by rememberSaveable { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    var discard by rememberSaveable { mutableStateOf(false) }
    val recent = state.sinceLesson
    LessonImportDialog(vm)
    if (draft == null) {
        com.example.littlestar.feature.lake.LessonPass()
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                PianoCard {
                    SectionTitle(if (state.lessons.isEmpty()) "첫 레슨 준비" else "지난 레슨 이후")
                    Text("${recent.days()}일 · ${formatPracticeTime(recent.seconds())} 연습")
                    state.lessons.firstOrNull()?.nextDay?.let { Caption("다음 레슨  ${LocalDate.ofEpochDay(it)}") }
                    ReceiveLesson(vm)
                    Button(vm::startLesson, Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("레슨 시작") }
                }
            }
            val questions = state.exercises.filter { it.type == EntryType.QUESTION && !it.done }.map { it.song }
            val agenda = (state.lessonSongs + questions.mapNotNull(state.byId::get)).distinctBy { it.id }
                .filter { it.plan.visible && (it.plan.active || it.id in questions) }
            if (agenda.isNotEmpty()) item {
                PianoCard {
                    SectionTitle("다음 레슨 준비")
                    agenda.forEach { song ->
                        val sessions = recent.filter { it.sheetMusicId == song.id }
                        val entries = state.exercises.forSong(song.id, EntryType.RESULT)
                            .filter { it.at >= (state.lessons.firstOrNull()?.date ?: 0) }
                        HorizontalDivider(Modifier.padding(vertical = 8.dp))
                        Text("${song.title} · ${song.plan.stage.label}", style = MaterialTheme.typography.titleSmall)
                        Caption(listOfNotNull("${sessions.days()}일", formatPracticeTime(sessions.seconds()),
                            sessions.tempoChange()).joinToString(" · "))
                        entries.hardest()?.let { Text("어려웠던 구간  $it") }
                        if (song.plan.assignment.isNotBlank()) Caption("숙제  ${song.plan.assignment}")
                        Questions(state, song.id, vm)
                        TextButton({ nav.open(song.id) }) { Text("악보와 질문 보기") }
                    }
                }
            }
            if (state.lessons.isEmpty()) item { Text("레슨을 저장하면 날짜별 피드백과 숙제가 여기에 남아요.") }
            items(state.lessons, key = { it.id }) { lesson ->
                PianoCard {
                    SectionTitle(formatDate(lesson.date))
                    if (lesson.note.isNotBlank()) Text(lesson.note)
                    if (lesson.week.isNotEmpty()) {
                        var expanded by rememberSaveable(lesson.id) { mutableStateOf(false) }
                        TextButton({ expanded = !expanded }) {
                            Text(if (expanded) "연습 계획 접기" else "7일 연습 계획 보기")
                        }
                        if (expanded) lesson.week.forEachIndexed { index, plan ->
                            val date = lesson.date.localDay().plusDays(index.toLong())
                            Text("${date.monthValue}/${date.dayOfMonth}  $plan", Modifier.padding(bottom = 6.dp))
                        }
                    }
                    lesson.items.forEach { line ->
                        val song = state.byId[line.sheetId]
                        HorizontalDivider(Modifier.padding(vertical = 10.dp))
                        Text("${line.title} · ${line.stage.label}", style = MaterialTheme.typography.titleSmall)
                        if (line.feedback.isNotBlank()) Text(line.feedback)
                        if (line.assignment.isNotBlank()) Caption("숙제  ${line.assignment}")
                        if (song != null && song.plan.trashedAt == null) {
                            Row {
                                TextButton({ nav.open(line.sheetId) }) { Text("곡 열기") }
                                if (song.pages == 0) TextButton({ nav.append(line.sheetId) }) { Text("악보 촬영") }
                            }
                        }
                    }
                }
            }
        }
        return
    }
    BackHandler { discard = true }
    val invalidDate = draft.day > state.today || (draft.next != null && draft.next <= draft.day)
    val ids = draft.lines.map { it.sheetId }.toSet()
    val missing = draft.lines.filter { it.stage.active && state.byId[it.sheetId]?.pages == 0 }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Caption("지난 레슨 이후  ${recent.days()}일 · ${formatPracticeTime(recent.seconds())}")
                Caption("이 기기에 임시 저장 중 · 제외한 곡의 진도는 유지돼요.")
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DayButton("레슨일", draft.day) { day -> vm.revise { it.copy(day = day, next = day.plusWeeks(1)) } }
                    DayButton("다음 레슨", draft.next ?: draft.day.plusWeeks(1)) { day -> vm.revise { it.copy(next = day) } }
                    TextButton({ vm.revise { it.copy(next = null) } }) { Text("미정") }
                }
                if (draft.next == null) Caption("다음 레슨 미정")
                if (invalidDate) Text("레슨일은 오늘까지, 다음 레슨은 그 이후로 선택하세요.", color = MaterialTheme.colorScheme.error)
                OutlinedTextField(draft.note, { text -> vm.revise { it.copy(note = text) } },
                    Modifier.fillMaxWidth(), label = { Text("오늘의 레슨 메모") })
            }
            items(draft.lines, key = { it.sheetId }) { line ->
                val song = state.byId[line.sheetId]
                val rows = recent.filter { it.sheetMusicId == line.sheetId }
                val suggestion = song?.let(state::nextNumber)?.takeUnless { it.id in ids }
                fun update(value: LessonItem) = vm.revise { draft ->
                    draft.copy(lines = draft.lines.map { if (it.sheetId == value.sheetId) value else it })
                }
                PianoCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle(line.title, Modifier.weight(1f))
                        TextButton({ vm.revise { it.copy(lines = it.lines - line) } }) { Text("이번 레슨 제외") }
                    }
                    Caption("연습 ${rows.days()}일 · ${formatPracticeTime(rows.seconds())}")
                    Questions(state, line.sheetId, vm)
                    LessonStage(line.stage) { update(line.copy(stage = it)) }
                    OutlinedTextField(line.feedback, { update(line.copy(feedback = it)) },
                        Modifier.fillMaxWidth(), label = { Text("선생님 피드백") })
                    OutlinedTextField(line.assignment, { update(line.copy(assignment = it)) },
                        Modifier.fillMaxWidth(), label = { Text("다음 숙제") })
                    if (song != null) {
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            if (song.pages == 0) TextButton({ nav.append(song.id) }) { Text("악보 촬영") }
                            else TextButton({ nav.open(song.id) }) { Text("악보 확인 · 교체") }
                            if (suggestion != null) TextButton({
                                vm.add(suggestion, if (song.plan.course == Course.CZERNY) Stage.PREVIEW else Stage.WORK)
                            }) { Text("${suggestion.plan.number}번 숙제 추가") }
                        }
                    }
                }
            }
            item {
                OutlinedButton({ choose = true }, Modifier.fillMaxWidth()) { Text("숙제할 곡 추가") }
                draft.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ discard = true }) { Text("취소") }
            Button({ confirm = true }, Modifier.weight(1f),
                enabled = !draft.saving && !invalidDate && (draft.lines.isNotEmpty() || draft.note.isNotBlank())) {
                Text("레슨 종료 · 숙제 확인")
            }
        }
    }
    if (choose) {
        var query by rememberSaveable { mutableStateOf("") }
        val available = state.songs.filter { it.plan.visible && it.id !in ids && it.title.contains(query, true) }
            .sortedWith { a, b -> naturalCompare(a.title, b.title) }
        AlertDialog(onDismissRequest = { choose = false }, title = { Text("숙제 추가") },
            text = { Column {
                OutlinedTextField(query, { query = it }, label = { Text("곡 이름 검색") }, singleLine = true)
                LazyColumn(Modifier.heightIn(max = 340.dp)) {
                    items(available, key = { it.id }) { song ->
                        TextButton({
                            vm.add(song, if (song.plan.course == Course.CZERNY) Stage.PREVIEW else Stage.WORK)
                            choose = false
                        }) { Text(song.title) }
                    }
                }
                TextButton({ choose = false; nav.scan() }) { Text("새 악보 촬영 후 추가") }
            } }, confirmButton = { TextButton({ choose = false }) { Text("닫기") } })
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("레슨 숙제 확인") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            Caption("진도와 숙제만 저장해요. 연습할 곡은 홈의 목록 편집에서 직접 교체하세요.")
            draft.lines.filter { it.stage.active }.forEachIndexed { index, line ->
                if (index > 0) HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text("${line.title} · ${line.stage.label}", style = MaterialTheme.typography.titleSmall)
                if (line.assignment.isNotBlank()) Text("숙제  ${line.assignment}", style = MaterialTheme.typography.bodyMedium)
                if (line.feedback.isNotBlank()) Caption("피드백  ${line.feedback}")
                val pages = state.byId[line.sheetId]?.pages ?: 0
                if (line in missing) {
                    TextButton({ confirm = false; nav.append(line.sheetId) }) { Text("악보 없음 · 지금 촬영") }
                } else if (pages > 0) {
                    TextButton({ confirm = false; nav.open(line.sheetId) }) { Text("악보 ${pages}쪽 · 확인 및 교체") }
                }
            }
            if (missing.isNotEmpty()) Caption("종이 악보로만 연습하는 곡은 사진 없이 저장해도 됩니다.")
            if (draft.lines.none { it.stage.active }) Caption("이번 레슨에서 이어서 연습할 곡이 없습니다.")
            draft.next?.let { Text("다음 레슨  $it", Modifier.padding(top = 12.dp)) }
        } }, confirmButton = { TextButton({ confirm = false; vm.save() }) { Text("레슨 저장") } },
        dismissButton = { TextButton({ confirm = false }) { Text("수정") } })
    if (discard) AlertDialog(onDismissRequest = { discard = false }, title = { Text("작성을 취소할까요?") },
        text = { Text("저장하지 않은 이번 레슨 내용이 사라집니다.") },
        confirmButton = { TextButton({ discard = false; vm.cancel() }) { Text("작성 취소") } },
        dismissButton = { TextButton({ discard = false }) { Text("계속 작성") } })
}
