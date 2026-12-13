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

/** 수업을 이 기기에서 저장한 경우만 요약한다. 레슨일에는 출석 별을 만들지 않는다. */
@Composable
internal fun LessonPass() {
    val vm = lakeViewModel()
    val level by vm.lake.level.collectAsState()
    val key by vm.app.study.localLesson.collectAsState()
    if (level < 2 || key == null) return
    val state by vm.archive.collectAsState()
    val a = state ?: return
    val lesson = a.state.lessons.find { it.id == key } ?: return
    val date = lesson.date.lakeDate(a.zone)
    var accepted by rememberSaveable(lesson.id) { mutableStateOf<List<Long>?>(null) }
    val close = { vm.stop(); vm.app.study.localLesson.value = null }
    LaunchedEffect(lesson.id) {
        if (accepted != null) return@LaunchedEffect
        val passes = lesson.items.filter {
            it.stage == Stage.PASS && a.passes[it.sheetId]?.key == lesson.id && date == a.today
        }.filter {
            val n = a.state.byId[it.sheetId]?.sheet?.czernyNumber
            val key = if (n in 1..30) "pass-czerny-$n" else "pass-${lesson.id}-${lesson.items.indexOf(it)}"
            vm.app.study.claimLake(key)
        }
        if (passes.isEmpty()) close() else accepted = passes.map { it.sheetId }
    }
    val ids = accepted ?: return
    AlertDialog(close, title = { Text("오늘의 통과 기록") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            lesson.items.filter { it.sheetId in ids }.forEach { line ->
                Text("${line.title} 통과", fontWeight = FontWeight.Bold)
                val days = a.beforePass[line.sheetId].orEmpty()
                if (days.isNotEmpty()) {
                    Text("${days.first().date} ~ $date")
                    Text("실제 연습 ${days.size}일  ·  ${duration(days.sumOf { it.songs.getValue(line.sheetId) })}")
                }
                if (line.feedback.isNotBlank()) Text("선생님 피드백  ${line.feedback}")
                val files by vm.playable.collectAsState()
                val audio = a.recordings[line.sheetId].orEmpty().filter { it.id in files && it.createdAt <= lesson.date }
                if (audio.size >= 2) {
                    Text("첫 녹음과 최근 녹음 듣기")
                    Take(vm, audio.first(), "첫 녹음")
                    Take(vm, audio.last(), "최근 녹음")
                }
            }
            Text("내 루틴은 그대로예요.")
        }
    }, confirmButton = { TextButton(close) { Text("레슨으로 돌아가기") } })
}
