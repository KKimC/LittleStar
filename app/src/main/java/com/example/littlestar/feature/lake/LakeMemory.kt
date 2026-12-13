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

@Composable
internal fun Take(vm: LakeViewModel, r: Recording, name: String) {
    val files by vm.playable.collectAsState()
    val active by vm.playing.collectAsState()
    val label = when {
        r.id == active -> "재생 중지"
        r.id !in files -> "녹음 파일 확인"
        else -> "녹음 듣기"
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("$name\n${r.createdAt.clockTime()}  ·  ${duration(r.durationSeconds * 1000L)}", Modifier.weight(1f))
        Action(label) { vm.play(r) }
    }
}

@Composable
internal fun DayDetails(vm: LakeViewModel, a: LakeArchive, date: LocalDate, song: (Long) -> Unit, removed: () -> Unit) {
    val day = a.byDate[date]
    val month = YearMonth.from(date)
    val audio = a.audio[date].orEmpty()
    var edit by rememberSaveable(date) { mutableStateOf<Long?>(null) }
    var delete by rememberSaveable(date) { mutableStateOf<Long?>(null) }
    Heading("${date.label()}  ·  ${duration(day?.net ?: 0)}")
    if (day?.overlap == true) Detail("시간이 겹친 기록이 있어요. 순연습에는 한 번만 반영했어요.")
    if (day?.approximate == true) Detail("이전 기록 · 휴식 시각과 자정 전후 시간 확인 필요")
    if (audio.isNotEmpty()) Panel {
        Text("그날의 연주", color = gold, fontWeight = FontWeight.Bold)
        audio.forEach { r -> Take(vm, r, a.state.byId[r.sheetMusicId]?.title ?: "녹음") }
    }
    for (session in day?.sessions.orEmpty().sortedBy { it.startedAt }) {
        val id = session.sheetMusicId
        val result = a.results[id to session.startedAt]
        val length = day?.lengths?.get(session.id) ?: session.durationSeconds?.times(1000L)
        Panel {
            Text(a.state.byId[id]?.title ?: "악보 기록", style = MaterialTheme.typography.titleMedium)
            Detail(listOfNotNull(session.startedAt.clockTime(), length?.let { duration(it) },
                session.hand, session.section, session.bpm?.let { "$it BPM" }, session.repetitions?.let { "${it}회" }).joinToString("  ·  "))
            result?.outcome?.let { outcome ->
                if (outcome.count != null) Text("성공 ${outcome.success}회  ·  실패 ${outcome.failed}회")
                if (outcome.difficulty.isNotBlank()) Detail(outcome.difficulty)
            }
            session.dailyMemo?.let { Text(it) }
            FlowRow {
                if (id in a.state.byId) Action("곡의 기록 보기") { song(id) }
                Action("메모 수정") { edit = session.id }
                Action("기록 삭제") { delete = session.id }
            }
        }
        if (edit == session.id) {
            var memo by rememberSaveable { mutableStateOf(session.dailyMemo.orEmpty()) }
            AlertDialog({ edit = null }, title = { Text("연습 메모") }, text = {
                OutlinedTextField(memo, { memo = it }, label = { Text("메모") })
            }, confirmButton = { Action("저장") { vm.save { vm.app.study.editMemo(session.id, memo) }; edit = null } },
                dismissButton = { Action("취소") { edit = null } })
        }
        if (delete == session.id) {
            val after by produceState<Int?>(null, a, session.id) { value = vm.afterDelete(a, session.id, month) }
            AlertDialog({ delete = null }, title = { Text("이 세션을 지울까요?") },
                text = { Text(if (after == null) "계산 중…" else
                    "이달의 별 ${a.sky(month).count}개 → ${after}개\n메모와 연습 결과도 삭제돼요. 녹음은 유지돼요.") },
                confirmButton = { TextButton({ vm.save { vm.app.study.deleteSession(session.id) }; delete = null; removed() },
                    enabled = after != null) { Text("삭제") } }, dismissButton = { Action("취소") { delete = null } })
        }
    }
    a.snapshots[date]?.let { snapshot ->
        Panel {
            Text("처음 시작한 루틴", color = gold)
            snapshot.forEach { item ->
                val target = if (item.goal == 0) "자유 연습" else "${item.goal}분"
                Detail("${item.page}   ${a.state.byId[item.song]?.title ?: "악보"}  ·  $target")
            }
        }
    }
    a.changes.filter { event -> event.at.lakeDate(a.zone) == date && event.key in a.meta }.forEach { event ->
        a.state.byId[event.song]?.let { item -> Action("${item.title}  ·  ${event.stage.label}") { song(item.id) } }
    }
    for (lesson in a.lessons[date].orEmpty()) Panel {
        Text("레슨", color = gold)
        if (lesson.note.isNotBlank()) Text(lesson.note)
        for (item in lesson.items) {
            Text("${item.title}  ·  ${item.stage.label}")
            if (item.feedback.isNotBlank()) Detail("선생님 피드백  ${item.feedback}")
            if (item.assignment.isNotBlank()) Detail("숙제  ${item.assignment}")
        }
    }
    if (day != null && !day.star) Detail("1분 미만의 기록도 여기에 남아요.")
}

@Composable
internal fun Books(a: LakeArchive, wide: Boolean, open: (Long) -> Unit) {
    val nav = LocalStudyNav.current
    Heading("간추린 체르니 100")
    Detail("30곡 중 ${a.graduates.size}곡 통과")
    val columns = when {
        LocalDensity.current.fontScale > 1.4f -> 3
        wide || LocalConfiguration.current.screenWidthDp >= 356 -> 6
        else -> 5
    }
    for (line in (1..30).chunked(columns)) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (number in line) {
            val song = a.czerny[number]
            val passed = number in a.graduates
            Surface({ if (song != null) open(song.id) else nav.go(com.example.littlestar.feature.study.Tab.MUSIC) },
                Modifier.weight(1f).heightIn(min = 52.dp).semantics {
                    contentDescription = "체르니 ${number}번 " + when {
                        passed -> "통과"
                        song == null -> "교재 연결"
                        else -> song.plan.stage.label
                    }
                }, color = if (passed) gold else surface, shape = rounded) {
                Box(contentAlignment = Alignment.Center) { Text("$number", color = if (passed) night else ink) }
            }
        }
    }
    a.state.lessons.firstOrNull()?.items?.filter { it.assignment.isNotBlank() && it.stage != Stage.PASS }?.forEach {
        Detail("다음 숙제  ·  ${it.title}  ${it.assignment}")
    }
    Detail("내 루틴은 그대로예요.")
    Heading("다른 악보와 레퍼토리")
    for (item in a.state.songs.filter { it.sheet.czernyNumber !in 1..30 && it.plan.visible }) {
        Action("${item.title}  ·  ${item.plan.stage.label}") { open(item.id) }
    }
}

@Composable
internal fun Journey(vm: LakeViewModel, a: LakeArchive, item: StudySong, open: (LocalDate) -> Unit) {
    val id = item.id
    val days = a.bySong[id].orEmpty()
    val pass = a.passes[id]?.at?.lakeDate(a.zone)
    val files by vm.playable.collectAsState()
    val takes = a.recordings[id].orEmpty().filter { it.id in files }
    Heading(item.title)
    Panel {
        Text(if (pass != null) "$pass 통과" + if (item.plan.stage == Stage.REVIEW) "  ·  복습 중" else ""
            else item.plan.stage.label, color = gold)
        val before = a.beforePass[id] ?: days
        if (before.isNotEmpty()) {
            Detail("${before.first().date} ~ ${pass ?: before.last().date}")
            Text("실제 연습 ${before.size}일  ·  ${duration(before.sumOf { it.songs.getValue(id) })}")
        }
        if (pass != null && before.isEmpty()) Detail("통과 기록만 있어요.")
        if (pass != null && days.size > before.size) Detail("통과 이후 연습 ${days.size - before.size}일")
        for (mark in (listOf(10, 25) + (50..days.size step 50)).filter { days.size >= it }) {
            val date = days[mark - 1].date
            Action("책갈피  ·  ${mark}일째  $date") { open(date) }
        }
        if (item.plan.assignment.isNotBlank()) Text("숙제  ${item.plan.assignment}")
        if (item.plan.feedback.isNotBlank()) Detail("선생님 피드백  ${item.plan.feedback}")
    }
    if (takes.isNotEmpty()) Panel {
        if (takes.size > 1) Text("첫 녹음과 최근 녹음 듣기", color = gold)
        Take(vm, takes.first(), "${takes.first().createdAt.lakeDate()}")
        if (takes.size > 1) Take(vm, takes.last(), "${takes.last().createdAt.lakeDate()}")
    }
    var limit by rememberSaveable(id) { mutableIntStateOf(30) }
    if (takes.size < a.recordings[id].orEmpty().size) Detail("이 기기에 없는 녹음이 있어요. 동기화 상태를 확인해 주세요.")
    for (day in days.asReversed().take(limit)) Action("${day.date}  ·  ${duration(day.songs.getValue(id))}") { open(day.date) }
    if (days.size > limit) Action("이전 기록 더 보기") { limit += 30 }
}
