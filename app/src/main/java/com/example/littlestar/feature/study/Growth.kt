package com.example.littlestar.feature.study

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.littlestar.core.design.components.*
import com.example.littlestar.core.util.formatPracticeTime
import com.example.littlestar.domain.model.*

@Composable
internal fun ReviewList(state: StudyState) {
    val reviews = remember(state) { state.reviews() }
    if (reviews.isEmpty()) return
    val nav = LocalStudyNav.current
    HorizontalDivider(Modifier.padding(vertical = 8.dp))
    SectionTitle("복습 추천")
    reviews.forEach { row ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(row.song.title, style = MaterialTheme.typography.titleSmall)
                Caption("${row.days}일 전 · ${row.reason}")
            }
            TextButton({ nav.practice(row.song.id) }) { Text("다시 연습") }
        }
    }
}

@Composable
internal fun Growth(state: StudyState, sessions: List<PracticeSession>) {
    val start = state.today.minusDays(6)
    val days = state.sessions.groupBy { it.startedAt.localDay() }
    val week = (0L..6L).map { days[start.plusDays(it)].orEmpty().seconds() }
    val previous = (1L..7L).sumOf { days[start.minusDays(it)].orEmpty().seconds() }
    val diff = week.sum() - previous
    val stamps = sessions.map { it.sheetMusicId to it.startedAt }.toSet()
    val results = state.exercises.filter { it.type == EntryType.RESULT && (it.song to it.at) in stamps }
    val successes = results.sumOf { it.outcome.success }
    val failures = results.sumOf { it.outcome.failed }
    val count = successes + failures
    PianoCard {
        SectionTitle("최근 7일")
        Caption("${week.count { it > 0 }}일 연습 · ${formatPracticeTime(week.sum())} · 이전 7일 대비 " +
            when { diff == 0L -> "동일"; diff > 0 -> "+${formatPracticeTime(diff)}"; else -> "−${formatPracticeTime(-diff)}" })
        val longest = week.maxOrNull()?.coerceAtLeast(1L) ?: 1L
        week.forEachIndexed { index, seconds ->
            val date = start.plusDays(index.toLong())
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Caption("${date.monthValue}/${date.dayOfMonth}", Modifier.width(48.dp))
                LinearProgressIndicator(progress = { seconds.toFloat() / longest }, modifier = Modifier.weight(1f))
                Caption(formatPracticeTime(seconds), Modifier.padding(start = 10.dp))
            }
        }
        if (results.isNotEmpty()) {
            HorizontalDivider(Modifier.padding(vertical = 10.dp))
            Text("선택한 기간의 연습 기록", style = MaterialTheme.typography.titleSmall)
            Caption("순연습 ${formatPracticeTime(results.sumOf { it.seconds.toLong() })} · 휴식 ${formatPracticeTime(results.sumOf { it.outcome.restSeconds.toLong() })}")
            if (count > 0) Caption("성공 ${successes}회 · 실패 ${failures}회 · 성공률 ${successes * 100L / count}%")
            val hard = results.filter { it.outcome.difficult }.groupBy { it.song to it.title }
                .maxByOrNull { it.value.size }
            if (hard != null) Caption("어려운 구간  ${state.byId[hard.key.first]?.title.orEmpty()} · ${hard.key.second.ifBlank { "전체" }}")
        }
    }
}
