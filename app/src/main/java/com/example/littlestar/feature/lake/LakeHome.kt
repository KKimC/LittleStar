package com.example.littlestar.feature.lake

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import com.example.littlestar.core.design.theme.Sky as SkyColors
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.littlestar.di.LocalAppContainer
import com.example.littlestar.domain.lake.*
import com.example.littlestar.domain.model.*
import com.example.littlestar.feature.practice.PracticeClock
import com.example.littlestar.feature.study.LocalStudyNav

@Composable
internal fun lakeEnabled() = LocalAppContainer.current.lake.level.collectAsState().value > 0

@Composable
internal fun TimerStar(clock: PracticeClock) {
    if (lakeEnabled()) {
        val confirmed by clock.star.collectAsState()
        Box(Modifier.padding(start = 6.dp).size(16.dp)) {
            if (confirmed) Icon(Icons.Default.Star, "오늘의 별 기록됨", tint = MaterialTheme.colorScheme.tertiary)
        }
    }
}

@Composable
internal fun LakeSettings() {
    val lake = LocalAppContainer.current.lake
    val level by lake.level.collectAsState()
    val reduce by lake.reduce.collectAsState()
    Text("별빛 호수", style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("끄기", "날짜 기록", "별자리", "도감", "리포트까지").forEachIndexed { index, title ->
            FilterChip(level == index, { lake.setLevel(index) }, { Text(title) })
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("움직임 줄이기", Modifier.weight(1f))
        Switch(reduce, lake::reduceMotion)
    }
    Text("서울 시간 기준으로 하루 순연습이 1분 이상이면 별 하나가 떠요. 표시 범위를 바꿔도 기록은 유지돼요.",
        style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun LakeHome(wide: Boolean = false) {
    val vm = lakeViewModel()
    val nav = LocalStudyNav.current
    val archive by vm.archive.collectAsState()
    val a = archive
    val height = (if (wide) 484.dp else 244.dp) + 108.dp * (LocalDensity.current.fontScale - 1f).coerceAtLeast(0f)
    val level by vm.lake.level.collectAsState()
    val reduced by vm.lake.reduce.collectAsState()
    val pending by vm.app.study.localFinish.collectAsState()
    val done by vm.finish.collectAsState()
    val sky = a?.current
    if (a == null || sky == null) {
        Box(Modifier.fillMaxWidth().height(height).background(night, rounded), contentAlignment = Alignment.Center) {
            Text("기록을 불러오는 중이에요", color = mist)
        }
        return
    }
    DisposableEffect(vm) { onDispose { vm.finish.value = null } }
    LaunchedEffect(pending, a) { pending?.let { vm.onHome(a, it) } }
    val result = done?.takeIf { f -> a.byDate[a.today]?.sessions?.any { it.id == f.id } == true }
    val hint = result?.label ?: when {
        a.calendar.isEmpty() -> "오늘 한 소절부터 시작해요  ·  사용법"
        a.welcome != null -> "다시 만나 반가워요. 지난 별들은 그대로 있어요."
        sky.count == 0 -> "오늘 한 소절부터 시작해요"
        sky.count == 11 -> "다음 별이 ${sky.shape}를 완성해요"
        sky.count == 12 -> null
        sky.complete -> "호수에 물결이 이어져요"
        else -> "하루에 별 하나"
    }
    val onOpen = { vm.finish.value = null; nav.lake() }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Scene(sky, Modifier.fillMaxWidth().height(height).clickable(onClickLabel = "밤하늘 보기") { onOpen() },
            hint?.let { "$it   ›" }, celebration = result, reduce = reduced, visible = level >= 2)
        if (result != null) {
            Text(listOfNotNull(result.badge?.takeIf { level >= 3 }, a.byDate[a.today]?.songs?.entries?.joinToString("  ·  ") {
                "${a.state.byId[it.key]?.title ?: "악보"} ${duration(it.value)}"
            }).joinToString("  ·  "), style = MaterialTheme.typography.bodySmall)
        }
        if (level >= 3) a.previous?.let { prev ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({
                    vm.save { vm.app.study.claimLake("month-${prev.month}") }
                    nav.lake("previous")
                }, Modifier.weight(1f)) { Text("지난달의 호수  ·  ${prev.title}  ·  별 ${prev.count}개") }
                TextButton({ vm.save { vm.app.study.claimLake("month-${prev.month}") } }) { Text("닫기") }
            }
        }
        if (level >= 4 && a.weekAvailable) {
            TextButton({
                vm.save { vm.app.study.claimLake("week-${a.latestWeek}") }
                nav.lake("week")
            }) { Text("지난주 연습 돌아보기") }
        }
        if (a.welcome != null) {
            TextButton({ vm.save { vm.app.study.claimLake("return-${a.welcome}") } }) { Text("반가워요 · 닫기") }
        }
        if (wide) a.state.sessions.filter { !it.dailyMemo.isNullOrBlank() }.maxByOrNull { it.startedAt }?.let {
            Text("지난 연습 메모  ·  ${it.dailyMemo}", maxLines = 2, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
internal fun LakeStart(state: StudyState, next: StudySong?, finished: Boolean, start: () -> Unit) {
    val nav = LocalStudyNav.current
    var chooser by rememberSaveable { mutableStateOf(false) }
    var chosen by rememberSaveable { mutableStateOf<Long?>(null) }
    if (chooser) AlertDialog(onDismissRequest = { chooser = false }, title = { Text("오늘은 어디서 시작할까요?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                state.current.forEachIndexed { index, song ->
                    TextButton({ chosen = song.id; chooser = false }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        val target = if (song.plan.minutes > 0) "${song.plan.minutes}분" else "자유 연습"
                        Text("${index + 1}   ${song.title}  ·  $target  ·  오늘 ${duration((state.secondsToday[song.id] ?: 0) * 1000)}")
                    }
                }
            }
        }, confirmButton = { TextButton({ chooser = false }) { Text("닫기") } })
    state.byId[chosen]?.let { song ->
        AlertDialog(onDismissRequest = { chosen = null }, title = { Text("${song.title}만 연습할까요?") },
            text = { Text("저장한 루틴은 그대로예요.") },
            confirmButton = { TextButton({ chosen = null; nav.practice(song.id) }) { Text("시작") } },
            dismissButton = { TextButton({ chosen = null }) { Text("취소") } })
    }
    Surface(color = surface, contentColor = ink, border = BorderStroke(1.dp, rim), shape = rounded) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("오늘의 루틴", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                if (next != null) TextButton({ chooser = true }) { Text("곡을 골라 연습", color = frost) }
            }
            Text(if (next == null) "연습할 곡을 골라 주세요" else state.current.joinToString("  →  ") {
                it.title + if (it.plan.minutes > 0) " ${it.plan.minutes}분" else ""
            }, color = mist, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(10.dp))
            Button(start, Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = rounded,
                colors = ButtonDefaults.buttonColors(frost, SkyColors.DeepBlue)) {
                Text(when {
                    next == null -> "연습곡 선택"
                    finished -> "다시 연습하기"
                    else -> "오늘의 연습 시작"
                }, fontWeight = FontWeight.Bold)
            }
            if (state.goal.type != GoalType.FREE || state.practicedToday.isNotEmpty()) {
                Text("오늘 ${duration(state.practicedToday.seconds() * 1000)}  ·  ${state.completedCount}/${state.current.size}곡 완료" +
                    if (state.goalReached) "  ·  목표 달성" else if (state.goal.type in listOf(GoalType.TIME, GoalType.BOTH))
                        "  ·  목표 ${state.goal.minutes}분" else "", Modifier.padding(top = 8.dp), color = mist,
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
