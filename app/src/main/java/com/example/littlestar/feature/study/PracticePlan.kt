package com.example.littlestar.feature.study

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.littlestar.core.design.components.*
import com.example.littlestar.core.util.*
import com.example.littlestar.domain.model.*

@Composable
internal fun Caption(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun <T> Choices(options: List<T>, value: T?, label: (T) -> String, onSelect: (T) -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { option ->
            FilterChip(value == option, { onSelect(option) }, { Text(label(option)) })
        }
    }
}

@Composable
fun SongPlanCard(sheetId: Long, onBpmChanged: (Int?) -> Unit = {}, running: Boolean = false) {
    val vm = studyViewModel()
    val state by vm.state.collectAsState()
    val song = state.byId[sheetId] ?: return
    val plan = song.plan
    val sessions = state.perSong[sheetId].orEmpty()
    val history = state.lessons.filter { l -> l.items.any { it.sheetId == sheetId } }
    var edit by rememberSaveable(sheetId) { mutableStateOf(false) }
    var expanded by rememberSaveable(sheetId) { mutableStateOf(false) }
    val next = state.nextNumber(song)
    PianoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("${plan.course.label} · ${plan.stage.label}", Modifier.weight(1f))
            TextButton({ edit = true }) { Text("연습 설정") }
        }
        Caption(listOfNotNull(plan.startedAt?.let { "${formatDate(it)} 시작" },
            "연습 ${sessions.days()}일", formatPracticeTime(sessions.seconds()), "레슨 ${history.size}회").joinToString(" · "))
        val detail = listOfNotNull(plan.section.ifBlank { null }, plan.hand, plan.repetitions.takeIf { it > 0 }?.let { "목표 ${it}회" },
            plan.bpm?.let { "최근 $it BPM" }, plan.targetBpm?.let { "목표 $it BPM" },
            if (plan.memorized) "암보 완료" else null).joinToString(" · ")
        Caption(detail)
        NotebookCard(state, song, vm, running)
        com.example.littlestar.feature.sync.SongCloud(sheetId)
        if (plan.feedback.isNotBlank()) Text("피드백  ${plan.feedback}")
        if (plan.assignment.isNotBlank()) Text("숙제  ${plan.assignment}")
        FlowRow(Modifier.fillMaxWidth()) {
            if (!plan.active) TextButton({ vm.change(song) { it.copy(stage =
                if (it.stage == Stage.PASS || it.stage == Stage.KEEP) Stage.REVIEW else Stage.WORK, archived = false) } }) {
                Text(if (plan.stage == Stage.PASS || plan.stage == Stage.KEEP) "복습 시작" else "연습 목록에 추가")
            } else TextButton({ vm.change(song) { it.copy(stage = Stage.PASS) } }) { Text("곡 완료") }
            if (plan.course == Course.PIECE && plan.stage == Stage.PASS) TextButton({
                vm.change(song) { it.copy(stage = Stage.KEEP) }
            }) { Text("레퍼토리에 추가") }
            if (next != null && plan.stage == Stage.PASS) TextButton({
                vm.change(next) { it.copy(stage = if (it.course == Course.CZERNY) Stage.PREVIEW else Stage.WORK) }
            }) { Text("${next.plan.number}번 추가") }
            TextButton({ expanded = !expanded }) { Text(if (expanded) "접기" else "진도와 레슨 내역") }
        }
        if (expanded) {
            val bpms = sessions.mapNotNull { s -> s.bpm?.let { "${formatDate(s.startedAt)}  $it BPM" } }
            if (bpms.isNotEmpty()) Text(bpms.take(15).reversed().joinToString("\n"))
            history.forEach { l ->
                val line = l.items.first { it.sheetId == sheetId }
                Text("${formatDate(l.date)} · ${line.stage.label}")
                Caption(listOf(line.feedback, line.assignment).filter(String::isNotBlank).joinToString(" · "))
            }
            if (history.isEmpty() && bpms.isEmpty()) Caption("저장된 레슨과 BPM 기록이 없습니다.")
        }
    }
    if (edit) PlanDialog(song, { edit = false }) { updated ->
        if (updated.bpm != plan.bpm) onBpmChanged(updated.bpm)
        vm.change(song) { updated.copy(bpm = if (updated.bpm == plan.bpm) it.bpm else updated.bpm) }
        edit = false
    }
}

@Composable
internal fun PlanDialog(song: StudySong, dismiss: () -> Unit, save: (Plan) -> Unit) {
    val p = song.plan
    var stage by rememberSaveable { mutableStateOf(p.stage) }
    var course by rememberSaveable { mutableStateOf(p.course) }
    var number by rememberSaveable { mutableStateOf(p.number?.toString().orEmpty()) }
    var minutes by rememberSaveable { mutableStateOf(p.minutes.takeIf { it > 0 }?.toString().orEmpty()) }
    var bpm by rememberSaveable { mutableStateOf(p.bpm?.toString().orEmpty()) }
    var target by rememberSaveable { mutableStateOf(p.targetBpm?.toString().orEmpty()) }
    var section by rememberSaveable { mutableStateOf(p.section) }
    var hand by rememberSaveable { mutableStateOf(p.hand) }
    var reps by rememberSaveable { mutableStateOf(p.repetitions.takeIf { it > 0 }?.toString().orEmpty()) }
    var memorized by rememberSaveable { mutableStateOf(p.memorized) }
    var assignment by rememberSaveable { mutableStateOf(p.assignment) }
    val valid = listOf(bpm, target).all { it.isBlank() || it.toIntOrNull() in 30..240 }
    AlertDialog(onDismissRequest = dismiss, title = { Text(song.title) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Caption("진도 · 연습 중, 검사 준비, 예습, 재연습, 복습은 매일 목록에 표시됩니다.")
            Choices(Stage.entries.toList(), stage, { it.label }) { stage = it }
            if (song.sheet.czernyNumber == null && song.sheet.composer != "하농") {
                Choices(Course.entries.toList(), course, { it.label }) { course = it }
                NumberBox("교재 번호 (선택)", number) { number = it }
            }
            OutlinedTextField(assignment, { assignment = it }, label = { Text("연습할 내용") })
            OutlinedTextField(section, { section = it }, label = { Text("악장 · 마디") })
            Choices(listOf("양손", "왼손", "오른손"), hand, { it }) { hand = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberBox("목표 분", minutes, Modifier.weight(1f)) { minutes = it }
                NumberBox("목표 횟수", reps, Modifier.weight(1f)) { reps = it }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberBox("현재 BPM", bpm, Modifier.weight(1f)) { bpm = it }
                NumberBox("목표 BPM", target, Modifier.weight(1f)) { target = it }
            }
            if (!valid) Text("BPM은 30~240 사이로 입력하세요.", color = MaterialTheme.colorScheme.error)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(memorized, { memorized = it })
                Text("암보 완료")
            }
        }
    }, confirmButton = {
        TextButton({
            save(p.copy(course = course, stage = stage, number = number.toIntOrNull(),
                minutes = minutes.toIntOrNull() ?: 0, bpm = bpm.toIntOrNull(), targetBpm = target.toIntOrNull(),
                section = section.trim(), hand = hand, repetitions = reps.toIntOrNull() ?: 0,
                memorized = memorized, assignment = assignment.trim()))
        }, enabled = valid) { Text("저장") }
    }, dismissButton = { TextButton(dismiss) { Text("취소") } })
}

@Composable
internal fun NumberBox(label: String, value: String, modifier: Modifier = Modifier, change: (String) -> Unit) {
    OutlinedTextField(value, { change(it.filter(Char::isDigit).take(3)) }, modifier,
        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text(label) })
}
