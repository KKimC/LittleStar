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
internal fun Yearbook(a: LakeArchive, selected: YearMonth, wide: Boolean, open: (YearMonth) -> Unit) {
    var year by rememberSaveable { mutableIntStateOf(selected.year) }
    val months = remember(a, year) { (1..12).map { a.sky(YearMonth.of(year, it)) } }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        Action("이전 해") { year-- }
        Text("${year}년의 호수", style = MaterialTheme.typography.titleMedium, color = gold)
        if (year < a.today.year) Action("다음 해") { year++ } else Spacer(Modifier.width(64.dp))
    }
    Detail("별 ${months.sumOf { it.count }}개  ·  완성 ${months.count { it.complete }}개  ·  ${duration(months.sumOf { it.ms })}")
    val columns = if (LocalDensity.current.fontScale > 1.35f) 2 else if (wide) 4 else 3
    for (line in months.chunked(columns)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (sky in line) {
            val future = sky.month > a.month
            Surface({ open(sky.month) }, Modifier.weight(1f), enabled = !future, color = surface, shape = rounded) {
                Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${sky.month.monthValue}월", color = if (sky.complete) gold else mist)
                    Stars(sky, Modifier.fillMaxWidth().height(if (wide) 106.dp else 68.dp), mini = true)
                    Detail(when { future -> "—"; sky.count == 0 -> "고요"; else -> "별 ${sky.count}개" })
                }
            }
        }
    }
    val years = (a.calendar.map { it.year } + a.today.year).distinct().sortedDescending()
    FlowRow { years.forEach { y -> Action("${y}년") { year = y } } }
}

@Composable
internal fun Collection(a: LakeArchive, openMonth: (YearMonth) -> Unit, openDate: (LocalDate) -> Unit) {
    var mode by rememberSaveable { mutableIntStateOf(0) }
    Heading("내가 모은 밤")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("모든 달", "완성한 그림", "이름 붙인 그림", "업적 보기").forEachIndexed { i, title ->
            FilterChip(mode == i, { mode = i }, { Text(title) })
        }
    }
    if (mode == 3) {
        if (a.badges.isEmpty()) Detail("첫 연습을 마치면 여기에 남아요.")
        for (badge in a.badges.asReversed()) {
            val title = a.state.byId[badge.song]?.title?.let { "  ·  $it" }.orEmpty()
            Action("✦  ${badge.title}  ·  ${badge.date}$title") { openDate(badge.date) }
        }
    } else {
        val list = a.months.values.filter {
            when (mode) {
                1 -> it.complete
                2 -> !a.meta["name-${it.month}"]?.title.isNullOrBlank()
                else -> true
            }
        }.reversed()
        if (list.isEmpty()) Detail("아직 이곳에 담긴 그림이 없어요.")
        for (sky in list) Surface({ openMonth(sky.month) }, Modifier.fillMaxWidth(), color = surface, shape = rounded) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Stars(sky, Modifier.size(100.dp, 75.dp), mini = true)
                Column(Modifier.padding(start = 16.dp)) {
                    Text(sky.title, color = ink)
                    Detail("${sky.month.label()}  ·  별 ${sky.count}개")
                }
            }
        }
    }
}
