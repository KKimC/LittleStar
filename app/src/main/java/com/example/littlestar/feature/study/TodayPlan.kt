package com.example.littlestar.feature.study

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.littlestar.core.design.components.PianoArtwork
import com.example.littlestar.core.design.components.PianoCard
import com.example.littlestar.core.design.theme.*
import com.example.littlestar.core.util.formatPracticeTime
import com.example.littlestar.core.util.koreanLabel
import com.example.littlestar.domain.model.*

@Composable
fun TodayPlan(split: Boolean = false) {
    val vm = studyViewModel()
    val state by vm.state.collectAsState()
    val nav = LocalStudyNav.current
    var edit by rememberSaveable { mutableStateOf(false) }
    val next = state.lessons.firstOrNull()?.nextDay
    val days = next?.minus(state.today.toEpochDay())
    val lesson = when {
        days == null || days < 0 -> "레슨 기록"
        days == 0L -> "오늘 레슨"
        else -> "레슨 D-$days"
    }
    val folders by vm.directories.collectAsState()
    val queue = state.current
    val upcoming = state.remaining.firstOrNull()
    val busy by vm.routineBusy.collectAsState()
    var startChoice by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    if (adding) RoutineEditor(state, vm, null, folders) { adding = false }
    if (startChoice && queue.isNotEmpty()) StartRoutineDialog(state, { startChoice = false }) { restart ->
        startChoice = false
        vm.startRoutine(restart, nav::routine)
    }
    RoutineError(vm)
    val first = upcoming ?: queue.firstOrNull()
    LaunchedEffect(queue.isEmpty()) { if (queue.isEmpty()) edit = false }
    val choose = { adding = true }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val start: () -> Unit = {
            if (!busy) when {
                first == null -> choose()
                state.canContinue -> startChoice = true
                else -> vm.startRoutine(upcoming == null, nav::routine)
            }
        }
        if (com.example.littlestar.feature.lake.lakeEnabled()) {
            if (!split) com.example.littlestar.feature.lake.LakeHome()
            com.example.littlestar.feature.lake.LakeStart(state, first, upcoming == null, start)
        } else PracticeSummary(state, first, upcoming == null, start)
        com.example.littlestar.feature.settings.UpdateNotice()
        PianoCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("연습 목록", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold)
                if (queue.isNotEmpty()) {
                    TextButton({ edit = !edit }) { Text(if (edit) "편집 완료" else "목록 편집") }
                }
                TextButton({ nav.go(Tab.LESSON) }) { Text(lesson) }
            }
            state.lessons.firstOrNull()?.let { record ->
                val index = (state.today.toEpochDay() - record.date.localDay().toEpochDay()).toInt()
                record.week.getOrNull(index)?.takeIf { it.isNotBlank() }?.let {
                    Caption("추천 연습 · ${index + 1}일차")
                    Text(it, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (queue.isEmpty()) {
                Caption("하농 루틴을 정하거나 연습할 곡을 골라 보세요.")
            }
            queue.forEachIndexed { index, song ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val folder = folders.find { it.id == song.sheet.directoryId }?.name
                key(song.id) {
                    PracticeRow(song, index, state, vm, edit, upcoming == song, folder)
                    if (edit) RoutineActions(song, index, state, vm, folders)
                }
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                HanonChooser(state, vm)
                TextButton(choose, enabled = !busy) { Text("곡 추가") }
                if (queue.isNotEmpty()) {
                    val total = queue.sumOf { it.plan.minutes }
                    val duration = when {
                        total == 0 -> "자유 연습"
                        queue.any { it.plan.minutes == 0 } -> "${total}분 + 자유 연습"
                        else -> "${total}분"
                    }
                    Caption("총 ${queue.size}곡 · $duration", Modifier.align(Alignment.CenterVertically))
                }
            }
            com.example.littlestar.feature.sync.HomeCloud(state)
            ReviewList(state)
        }
    }
}

@Composable
private fun PracticeSummary(state: StudyState, next: StudySong?, finished: Boolean, start: () -> Unit) {
    val goal = state.goal
    val timed = goal.type == GoalType.TIME || goal.type == GoalType.BOTH
    val seconds = state.practicedToday.seconds()
    val day = state.today
    Box(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(Sky.Lake)) {
        Box(Modifier.matchParentSize()) {
            PianoArtwork(Modifier.align(Alignment.BottomEnd).fillMaxWidth(.37f)
                .wrapContentWidth(Alignment.End).widthIn(max = 192.dp).fillMaxWidth()
                .height(174.dp).clipToBounds())
        }
        Column(Modifier.fillMaxWidth(.64f).padding(start = 20.dp, top = 19.dp, bottom = 16.dp)) {
            Text("${day.monthValue}월 ${day.dayOfMonth}일 ${day.dayOfWeek.koreanLabel()}요일",
                style = MaterialTheme.typography.labelMedium, color = Sky.Mist)
            Text("오늘의 연습", Modifier.padding(top = 3.dp), color = Sky.Moon, fontSize = 24.sp,
                lineHeight = 32.sp, fontWeight = FontWeight.Bold)
            val count = state.current.size
            val status = buildList {
                add(formatPracticeTime(seconds) + if (timed) " / ${goal.minutes}분" else "")
                if (count > 0) add("${count - state.remaining.size}/${count}곡 완료")
                if (state.goalReached) add("목표 달성")
            }
            Text(status.joinToString("  ·  "), Modifier.padding(top = 3.dp), color = Sky.Mist,
                style = MaterialTheme.typography.bodyMedium)
            if (timed) {
                LinearProgressIndicator(
                    progress = { (seconds / (60f * goal.minutes.coerceAtLeast(1))).coerceIn(0f, 1f) },
                    modifier = Modifier.padding(top = 10.dp).fillMaxWidth(.85f),
                    color = Sky.Gold, trackColor = Sky.Mist.copy(alpha = .22f),
                )
            }
            Button(onClick = start, shape = MaterialTheme.shapes.small,
                colors = ButtonDefaults.buttonColors(containerColor = Sky.Frost, contentColor = Sky.DeepBlue),
                contentPadding = PaddingValues(horizontal = 15.dp, vertical = 10.dp),
                modifier = Modifier.padding(top = 12.dp).heightIn(min = 46.dp)) {
                Icon(if (next == null) Icons.Default.Add else Icons.Default.PlayArrow, null, Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text(when {
                    next == null -> "연습곡 선택"
                    finished -> "다시 연습하기"
                    else -> "오늘의 연습 시작"
                }, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun PracticeRow(
    song: StudySong, index: Int, state: StudyState, vm: StudyViewModel,
    editing: Boolean, upcoming: Boolean, folder: String?,
) {
    val nav = LocalStudyNav.current
    val p = song.plan
    val duration = state.roundSeconds[song.id] ?: 0L
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (!editing) {
            Box(Modifier.size(30.dp).background(if (upcoming) colors.primaryContainer else colors.surfaceVariant,
                CircleShape), contentAlignment = Alignment.Center) {
                if (state.roundDone(song)) Icon(Icons.Default.Check, "오늘 연습 완료", Modifier.size(20.dp), tint = colors.primary)
                else Text((index + 1).toString(), style = MaterialTheme.typography.labelLarge)
            }
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f).clickable(enabled = !editing) { nav.open(song.id) }.padding(vertical = 12.dp)) {
            Text(song.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            val stage = if (p.course == Course.HANON && p.number in state.hanon) "하농 루틴" else p.stage.label
            Caption(listOfNotNull(folder, stage, formatPracticeTime(duration),
                if (p.minutes > 0) "목표 ${p.minutes}분" else null,
                if (song.pages == 0) "종이 악보" else null).joinToString(" · "))
            val focus = listOf(p.assignment, p.feedback, p.section).filter { it.isNotBlank() }.distinct()
            if (focus.isNotEmpty()) Text(focus.joinToString(" · "), Modifier.padding(top = 4.dp),
                color = colors.primary, style = MaterialTheme.typography.bodyMedium)
        }
        if (editing) {
            IconButton({ vm.move(song.id, -1) }, enabled = index > 0) { Icon(Icons.Default.ArrowUpward, "순서 올리기") }
            IconButton({ vm.move(song.id, 1) }, enabled = index < state.current.lastIndex) { Icon(Icons.Default.ArrowDownward, "순서 내리기") }
        } else {
            FilledIconButton({ nav.practice(song.id) }, colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = if (upcoming) colors.primary else colors.surfaceVariant,
                contentColor = if (upcoming) colors.onPrimary else colors.primary,
            )) { Icon(Icons.Default.PlayArrow, "${song.title} 연습 시작") }
        }
    }
}
