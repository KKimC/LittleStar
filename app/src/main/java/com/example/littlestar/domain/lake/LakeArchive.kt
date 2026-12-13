package com.example.littlestar.domain.lake

import com.example.littlestar.domain.model.*
import java.time.*

data class StageEvent(val song: Long, val stage: Stage, val at: Long, val key: String)
data class Badge(val id: String, val title: String, val date: LocalDate, val song: Long? = null) {
    val quiet get() = id in setOf("L07", "L09", "L10", "L11", "L12", "L14", "L16", "M08")
}

/** Room 원본에서 재구성한다. 도안 위치나 보상 개수는 저장하거나 동기화하지 않는다. */
class LakeArchive(val state: StudyState, val atlas: Atlas, val today: LocalDate, val zone: ZoneId = lakeZone) {
    val days = lakeDays(state.sessions, zone)
    val byDate = days.associateBy { it.date }
    val stars = days.filter { it.star }.map { it.date }
    val month = YearMonth.from(today)
    val meta = state.exercises.filter { it.type == EntryType.LAKE }.associateBy { it.id }
    private val byMonth = days.groupBy { YearMonth.from(it.date) }
    val months = byMonth.mapValues { (ym, rows) -> atlas.project(ym, rows, meta["name-$ym"]?.title) }
    fun sky(ym: YearMonth) = months[ym] ?: atlas.project(ym, emptyList(), meta["name-$ym"]?.title)
    val current = sky(month)
    val bySong = buildMap<Long, MutableList<LakeDay>> {
        for (day in days) for ((song, duration) in day.songs) if (duration >= 1000) getOrPut(song) { mutableListOf() }.add(day)
    }
    val audio = state.recordings.sortedBy { it.createdAt }.groupBy { it.createdAt.lakeDate(zone) }
    val lessons = state.lessons.groupBy { it.date.lakeDate(zone) }
    val changes = buildList {
        for (lesson in state.lessons) for (line in lesson.items)
            add(StageEvent(line.sheetId, line.stage, lesson.date, lesson.id))
        for (entry in meta.values) {
            if (entry.task != "stage") continue
            val stage = Stage.entries.find { it.name == entry.title } ?: continue
            add(StageEvent(entry.song, stage, entry.at, entry.id))
        }
    }.sortedWith(compareBy({ it.at }, { it.key }, { it.song }))
    val calendar = (byDate.keys + audio.keys + lessons.keys + changes.map { it.at.lakeDate(zone) }).sortedDescending()
    val passes = changes.filter { it.stage == Stage.PASS }.distinctBy { it.song }.associateBy { it.song }
    val czerny = state.songs.filter { it.sheet.czernyNumber in 1..30 }.associateBy { it.sheet.czernyNumber!! }
    val graduates = passes.values.mapNotNull { event ->
        state.byId[event.song]?.sheet?.czernyNumber?.takeIf { it in 1..30 }?.let { it to event }
    }.distinctBy { it.first }.toMap()
    val badges = achievements()
    val snapshots = meta.values.filter { it.task?.startsWith("routine-") == true }.groupBy { it.at.lakeDate(zone) }
        .mapValues { (_, items) ->
            val first = items.minBy { it.at }.task
            items.filter { it.task == first }.sortedBy { it.page }
        }
    val results = state.exercises.filter { it.type == EntryType.RESULT }.associateBy { it.song to it.at }
    val recordings = state.recordings.groupBy { it.sheetMusicId }.mapValues { it.value.sortedBy { r -> r.createdAt } }
    val lastStar = stars.lastOrNull()
    val streaks = run {
        var length = 0
        var best = 0
        for ((index, date) in stars.withIndex()) {
            length = if (index > 0 && stars[index - 1].plusDays(1) == date) length + 1 else 1
            best = maxOf(best, length)
        }
        length to best
    }
    val previous = months[month.minusMonths(1)]?.takeUnless { "seen-month-${it.month}" in meta }
    val latestWeek = today.with(DayOfWeek.MONDAY).minusWeeks(1)
    val weekAvailable = today.dayOfWeek == DayOfWeek.MONDAY && "seen-week-$latestWeek" !in meta &&
        days.any { it.date >= latestWeek && it.date < today }
    val beforePass = passes.keys.associateWith { throughPass(it) }
    private fun throughPass(song: Long): List<LakeDay> {
        val at = passes[song]?.at ?: return bySong[song].orEmpty()
        val date = at.lakeDate(zone)
        val rows = bySong[song].orEmpty().takeWhile { it.date <= date }
        if (rows.lastOrNull()?.date != date || at == date.atStartOfDay(zone).toInstant().toEpochMilli()) return rows
        val last = rows.last()
        val clipped = last.sessions.filter { it.startedAt < at }.map { row ->
            if (row.endedAt == null || row.endedAt <= at) return@map row
            val end = at - row.startedAt
            val trace = row.lakeTrace?.let { raw ->
                raw.substringBefore('|') + "|" + raw.substringAfter('|').split(',').mapNotNull { item ->
                    val from = item.substringBefore(':').toLongOrNull() ?: return@mapNotNull null
                    val to = item.substringAfter(':').toLongOrNull() ?: return@mapNotNull null
                    if (from < end) "$from:${minOf(end, to)}" else null
                }.joinToString(",")
            }
            row.copy(endedAt = at, lakeTrace = trace,
                durationSeconds = row.durationSeconds?.coerceAtMost((end / 1000).toInt()))
        }
        return rows.dropLast(1) + lakeDays(clipped, zone).filter { it.date == date && (it.songs[song] ?: 0) >= 1000 }
    }
    val welcome = lastStar?.takeIf { it.plusDays(8) <= today && "seen-return-$it" !in meta }

    private fun achievements(): List<Badge> {
        val awards = mutableMapOf<String, Badge>()
        fun earn(id: String, name: String, date: LocalDate?, song: Long? = null) {
            if (date != null && (awards[id]?.date ?: LocalDate.MAX) > date) awards[id] = Badge(id, name, date, song)
        }
        val titles = listOf("첫 물빛", "일곱 번의 저녁", "서른 장의 음표", "백 번째 건반", "별로 채운 한 해", "천 밤의 연주")
        listOf(1, 7, 30, 100, 365, 1000).forEachIndexed { i, n ->
            earn("L0${i + 1}", titles[i], stars.getOrNull(n - 1))
        }
        stars.forEachIndexed { i, day ->
            if (i >= 6 && stars[i - 6].plusDays(6) == day) earn("L07", "일주일의 선율", day)
            if (i > 0 && stars[i - 1].plusDays(8) <= day) earn("L12", "돌아온 선율", day)
        }
        val skies = months.values.filter { it.count > 0 }
        for (sky in skies) {
            earn("L08", "첫 별자리", sky.dates.getOrNull(11))
            earn("L09", "빛이 깊은 달", sky.dates.getOrNull(24))
            earn("L14", "두 겹의 물결", sky.dates.getOrNull(22))
        }
        earn("L15", "열두 폭의 호수", skies.filter { it.complete }.getOrNull(11)?.dates?.get(11))
        earn("L16", "열두 달의 일기", skies.getOrNull(11)?.dates?.first())
        var total = 0L
        var hanon = 0L
        for (day in days) {
            total += day.net
            hanon += day.songs.filterKeys { state.byId[it]?.plan?.course == Course.HANON }.values.sum()
            if (total >= 360_000_000L) earn("L10", "백 시간의 울림", day.date)
            if (hanon >= 36_000_000L) earn("L11", "손끝의 물결", day.date)
        }
        for ((id, rows) in bySong) {
            earn("L13", "다시 펼친 악보", rows.getOrNull(9)?.date, id)
            val pass = passes[id]?.at?.lakeDate(zone) ?: continue
            earn("M08", "다시 만난 곡", rows.firstOrNull { it.date > pass && it.songs.getValue(id) >= 60_000 }?.date, id)
        }
        val milestones = listOf("첫 연습곡의 졸업", "열 번째 악장", "서른 곡의 별무리")
        listOf(1, 10, 30).forEachIndexed { i, n ->
            graduates.values.elementAtOrNull(n - 1)?.let { earn("M0${i + 1}", milestones[i], it.at.lakeDate(zone), it.song) }
        }
        val repertoire = mutableSetOf<Long>()
        for (event in changes) {
            if (event.stage == Stage.KEEP) repertoire += event.song else repertoire -= event.song
            if (repertoire.size >= 5) earn("M04", "작은 독주회", event.at.lakeDate(zone), event.song)
            if (repertoire.size >= 10) earn("M05", "두 번째 무대", event.at.lakeDate(zone), event.song)
        }
        for ((id, group) in state.recordings.groupBy { it.sheetMusicId }) {
            val dates = group.map { it.createdAt.lakeDate(zone) }.distinct().sorted()
            earn("M06", "첫 소리", dates.firstOrNull(), id)
            earn("M07", "같은 곡, 다른 날", dates.getOrNull(1), id)
        }
        return awards.values.sortedWith(compareBy({ it.date }, { it.id }))
    }
}

fun duration(ms: Long): String {
    if (ms in 1..999) return "1초 미만"
    val s = ms / 1000
    return listOfNotNull((s / 3600).takeIf { it > 0 }?.let { "${it}시간" },
        (s / 60 % 60).takeIf { it > 0 }?.let { "${it}분" },
        (s % 60).takeIf { it > 0 || s == 0L }?.let { "${it}초" }).joinToString(" ")
}
