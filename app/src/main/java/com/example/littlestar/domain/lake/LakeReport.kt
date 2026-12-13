package com.example.littlestar.domain.lake

import java.time.*

data class ReportOptions(val names: Boolean = false, val parts: Boolean = false,
                         val notes: Boolean = false, val feedback: Boolean = false)

class LakeReport(val archive: LakeArchive, val start: LocalDate, val end: LocalDate) {
    val rows = archive.days.filter { it.date in start..end }
    val ms = rows.sumOf { it.net }
    val stars = rows.count { it.star }
    val tracks = rows.flatMap { it.songs.keys }.distinct().associateWith { id ->
        rows.mapNotNull { it.songs[id] }
    }
    val summary = "$start ~ $end\n별 ${stars}개 · 순연습 ${duration(ms)}"
    fun preview(options: ReportOptions) = buildString {
        appendLine("LittleStar  ·  ${archive.zone}  ·  이 기기 기준")
        appendLine(summary)
        tracks.entries.forEachIndexed { index, (id, times) ->
            val title = if (options.names) archive.state.byId[id]?.title else null
            val ref = "곡 ${index + 1}"
            appendLine("${title ?: ref}  ·  ${times.size}일  ·  ${times.sum() / 1000}초")
            val sessions = rows.flatMap { it.sessions }.distinctBy { it.id }.filter { it.sheetMusicId == id }
            for (s in sessions) {
                if (options.parts) listOfNotNull(s.hand, s.section).joinToString(" ").takeIf { it.isNotBlank() }
                    ?.let { appendLine("구간  $it") }
                if (options.notes) s.dailyMemo?.let { appendLine("메모  ${it.take(160)}") }
            }
            if (options.feedback) archive.lessons.filterKeys { it in start..end }.values.flatten()
                .flatMap { it.items }.filter { it.sheetId == id && it.feedback.isNotBlank() }
                .forEach { appendLine("피드백  ${it.feedback.take(160)}") }
        }
    }.trim()
}
