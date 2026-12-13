package com.example.littlestar.domain.lake

import com.example.littlestar.domain.model.*
import java.time.*
import java.util.UUID

val lakeZone: ZoneId = ZoneId.of("Asia/Seoul")
fun Long.lakeDate(zone: ZoneId = lakeZone): LocalDate = Instant.ofEpochMilli(this).atZone(zone).toLocalDate()

/** 세션 UUID와 시작 이후의 구간만 기록한다. 휴식 중이거나 기기 시계를 바꿔도 누적 시간이 늘지 않는다. */
class ActiveTrace(private val key: String = UUID.randomUUID().toString()) {
    private val spans = mutableListOf<String>()
    private var from: Long? = 0L
    fun pause(at: Long) {
        from?.let { if (at > it) spans += "$it:$at" }
        from = null
    }
    fun resume(at: Long) { if (from == null) from = at }
    fun snapshot(at: Long): String {
        val start = from
        return key + "|" + (if (start != null && start < at) spans + "$start:$at" else spans).joinToString(",")
    }
}

data class LakeDay(
    val date: LocalDate,
    val net: Long,
    val songs: Map<Long, Long>,
    val sessions: List<PracticeSession>,
    val overlap: Boolean,
    val approximate: Boolean,
    val lengths: Map<Long, Long> = emptyMap(),
) {
    val star get() = net >= 60_000L
}

private class Bucket(val date: LocalDate) {
    val songs = mutableMapOf<Long, Long>()
    val sources = linkedSetOf<PracticeSession>()
    val lengths = mutableMapOf<Long, Long>()
    var overlap = false
    var estimated = false
    var net = 0L
    fun freeze() = LakeDay(date, net, songs, sources.toList(), overlap, estimated, lengths)
}

private data class Span(val key: String, val start: Long, val end: Long, val row: PracticeSession)

/** 앞서 시작한 구간부터 덮인 끝을 전진시킨다. 자정은 다음 날짜의 실제 시작 시각이다. */
fun lakeDays(rows: List<PracticeSession>, zone: ZoneId = lakeZone): List<LakeDay> {
    val days = sortedMapOf<LocalDate, Bucket>()
    fun bucket(day: LocalDate) = days.getOrPut(day) { Bucket(day) }
    val spans = mutableListOf<Span>()
    val seen = mutableSetOf<String>()
    for (row in rows) {
        if (row.status != PracticeSessionStatus.COMPLETED || row.startedAt < 0) continue
        val trace = row.lakeTrace
        val key = trace?.substringBefore('|') ?: "legacy-${row.id}"
        if (!seen.add(key)) continue
        val first = bucket(row.startedAt.lakeDate(zone))
        first.sources.add(row)
        if (trace == null) {
            // 이전 버전은 초 합계만 확정된다. 휴식 위치나 자정 분배를 추정해 별을 두 개 만들지 않는다.
            val duration = (row.durationSeconds ?: 0).coerceAtLeast(0) * 1000L
            val end = row.endedAt
            first.estimated = true
            if (duration > 0 && (end == null || end >= row.startedAt)) {
                val midnight = first.date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                spans += Span(key, row.startedAt, minOf(midnight, row.startedAt + duration), row)
            }
            continue
        }
        val limit = (row.endedAt ?: continue) - row.startedAt
        if (limit < 0 || limit > 366L * 86_400_000) { first.estimated = true; continue }
        for ((i, part) in trace.substringAfter('|', "").split(',').withIndex()) {
            if (part.isEmpty()) continue
            val from = part.substringBefore(':').toLongOrNull()
            val to = part.substringAfter(':').toLongOrNull()
            if (from == null || to == null || from < 0 || to <= from || to > limit) {
                first.estimated = true
                continue
            }
            spans += Span("$key-$i", row.startedAt + from, row.startedAt + to, row)
        }
    }
    var covered = Long.MIN_VALUE
    for (span in spans.sortedWith(compareBy({ it.start }, { it.key }))) {
        var cursor = span.start
        while (cursor < span.end) {
            val day = bucket(cursor.lakeDate(zone))
            val end = minOf(span.end, day.date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
            day.sources.add(span.row)
            day.lengths[span.row.id] = (day.lengths[span.row.id] ?: 0L) + (end - cursor)
            if (cursor < covered) day.overlap = true
            val ms = end - maxOf(cursor, covered)
            if (ms > 0) {
                day.net += ms
                val song = span.row.sheetMusicId
                if (song > 0) day.songs[song] = (day.songs[song] ?: 0L) + ms
            }
            cursor = end
        }
        covered = maxOf(covered, span.end)
    }
    return days.values.map { it.freeze() }
}
