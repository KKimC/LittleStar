package com.example.littlestar.feature.lake

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import com.example.littlestar.domain.lake.*
import com.example.littlestar.domain.model.*
import com.example.littlestar.feature.study.LocalStudyNav
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

import kotlinx.coroutines.launch
import java.time.temporal.TemporalAdjusters

@Composable
internal fun Reports(vm: LakeViewModel, a: LakeArchive, previous: Boolean, open: (LocalDate) -> Unit) {
    var monthly by rememberSaveable { mutableStateOf(false) }
    var offset by rememberSaveable { mutableIntStateOf(if (previous) 1 else 0) }
    val start = if (monthly) a.today.withDayOfMonth(1).minusMonths(offset.toLong())
        else a.today.with(DayOfWeek.MONDAY).minusWeeks(offset.toLong())
    val end = minOf(a.today, if (monthly) start.with(TemporalAdjusters.lastDayOfMonth()) else start.plusDays(6))
    val report = remember(a, start, end) { LakeReport(a, start, end) }
    var export by rememberSaveable { mutableStateOf(false) }
    var goals by rememberSaveable { mutableStateOf(false) }
    Heading("연습 리포트")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!monthly, { monthly = false; offset = 0 }, { Text("주간 보기") })
        FilterChip(monthly, { monthly = true; offset = 0 }, { Text("월간 보기") })
        Action("참고 목표") { goals = true }
    }
    Panel {
        Detail("이 기기 기준" + if (offset == 0) "  ·  진행 중" else "")
        Text(report.summary)
        Row {
            Action(if (monthly) "이전 달" else "이전 주") { offset++ }
            if (offset > 0) Action(if (monthly) "다음 달" else "다음 주") { offset-- }
        }
        if (report.rows.isEmpty()) Detail("이 기간에 남긴 연습 기록이 없어요.")
        val max = report.rows.maxOfOrNull { it.net }?.coerceAtLeast(1) ?: 1L
        for (day in report.rows) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { open(day.date) },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("${day.date.monthValue}/${day.date.dayOfMonth}")
            LinearProgressIndicator({ day.net.toFloat() / max }, Modifier.weight(1f), color = frost, trackColor = rim)
            Detail(duration(day.net))
        }
    }
    for ((id, times) in report.tracks) Panel {
        Text(a.state.byId[id]?.title ?: "악보")
        Detail("${times.size}일  ·  ${duration(times.sum())}")
        report.rows.flatMap { it.sessions }.firstOrNull { it.sheetMusicId == id && !it.dailyMemo.isNullOrBlank() }
            ?.dailyMemo?.let { Text(it) }
    }
    val recent = report.rows.asReversed().flatMap { it.sessions }.firstOrNull {
        !it.section.isNullOrBlank() && it.sheetMusicId in a.state.byId
    }
    if (recent != null) {
        val question = "${recent.section} ${recent.hand.orEmpty()} 부분을 어떻게 연습하면 좋을까요?"
        var ask by rememberSaveable(recent.id) { mutableStateOf(false) }
        Panel {
            Detail("레슨 질문 제안  ·  ${a.state.byId[recent.sheetMusicId]?.title}")
            Text(question)
            Action("레슨 노트에 담기") { ask = true }
        }
        if (ask) {
            var draft by rememberSaveable { mutableStateOf(question) }
            AlertDialog({ ask = false }, title = { Text("다음 레슨 질문") }, text = {
                OutlinedTextField(draft, { draft = it }, label = { Text("질문 수정") })
            }, confirmButton = { TextButton({
                vm.save { vm.app.study.notebook.save(Exercise(recent.sheetMusicId, EntryType.QUESTION, draft.trim())) }
                ask = false
            }, enabled = draft.isNotBlank()) { Text("저장") } }, dismissButton = { Action("취소") { ask = false } })
        }
    }
    if (a.stars.isNotEmpty()) {
        var show by rememberSaveable { mutableStateOf(false) }
        Action(if (show) "연속 기록 접기" else "연속 기록 보기") { show = !show }
        if (show) Detail("최근 ${a.streaks.first}일  ·  가장 긴 연속 기록 ${a.streaks.second}일")
    }
    if (report.rows.isNotEmpty()) Button({ export = true }) { Text("Dots용 요약 미리보기") }
    if (export) Export(report) { export = false }
    if (goals) Goals(vm, a) { goals = false }
}

@Composable
private fun Export(report: LakeReport, close: () -> Unit) {
    var selection by remember { mutableStateOf(ReportOptions()) }
    var consent by remember(selection, report) { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val text = remember(report, selection) { report.preview(selection) }
    AlertDialog(close, title = { Text("복사할 내용 확인") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Detail("선택한 항목은 클립보드에 복사돼요. Dots에 직접 붙여넣을 수 있어요.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selection.names, { selection = selection.copy(names = !selection.names) }, { Text("곡명") })
                FilterChip(selection.parts, { selection = selection.copy(parts = !selection.parts) }, { Text("손과 구간") })
                FilterChip(selection.notes, { selection = selection.copy(notes = !selection.notes) }, { Text("메모") })
                FilterChip(selection.feedback, { selection = selection.copy(feedback = !selection.feedback) }, { Text("피드백") })
            }
            Text(text)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(consent, { consent = it })
                Text("위 내용의 복사에 동의해요")
            }
        }
    }, confirmButton = { Button({
        scope.launch {
            clipboard.setClipEntry(ClipEntry(android.content.ClipData.newPlainText("LittleStar", text)))
            close()
        }
    }, enabled = consent) { Text("복사") } },
        dismissButton = { Action("취소", close) })
}

@Composable
private fun Goals(vm: LakeViewModel, a: LakeArchive, close: () -> Unit) {
    AlertDialog(close, title = { Text("연습일 참고 목표") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Detail("처음 설정하면 바로 적용돼요. 이후 변경은 다음 기간부터 적용돼요. 0은 끄기예요.")
            listOf("주간", "월간", "연간").forEachIndexed { index, label ->
                val records = a.meta.values.filter { it.task == "goal" && it.title == label }
                val prev = records.filter { it.at.lakeDate() <= a.today }.maxByOrNull { it.at }
                val next = when (index) {
                    0 -> a.today.with(DayOfWeek.MONDAY).plusWeeks(1)
                    1 -> a.today.withDayOfMonth(1).plusMonths(1)
                    else -> a.today.withDayOfYear(1).plusYears(1)
                }
                val from = if (records.isEmpty()) a.today else next
                val limit = listOf(7, from.lengthOfMonth(), from.lengthOfYear())[index]
                val current = prev?.goal ?: listOf(3, 12, 120)[index]
                var value by remember { mutableStateOf((records.maxByOrNull { it.at }?.goal ?: current).toString()) }
                val n = value.toIntOrNull()
                val start = listOf(a.today.with(DayOfWeek.MONDAY), a.today.withDayOfMonth(1), a.today.withDayOfYear(1))[index]
                if (current > 0) Text("$label  ·  ${a.stars.count { it in start..a.today }} / ${minOf(current, listOf(7, start.lengthOfMonth(), start.lengthOfYear())[index])}일")
                OutlinedTextField(value, { value = it.filter(Char::isDigit).take(3) }, label = { Text("$label 0~$limit 일") })
                TextButton({ vm.save { vm.lake.goal(label, from, requireNotNull(n)) }; close() },
                    enabled = n != null && n in 0..limit) { Text("$from 적용") }
            }
        }
    }, confirmButton = { Action("닫기", close) })
}
