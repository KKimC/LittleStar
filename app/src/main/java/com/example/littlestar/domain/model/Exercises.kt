package com.example.littlestar.domain.model

import java.util.UUID
import java.time.LocalDate

enum class EntryType { TASK, QUESTION, BOOKMARK, RESULT, HANON, ROUTINE_START, LAKE }

data class Exercise(
    val song: Long,
    val type: EntryType,
    val title: String,
    val id: String = UUID.randomUUID().toString(),
    val page: Int = 1,
    val hand: String = "양손",
    val targetBpm: Int? = null,
    val goal: Int = 0,
    val done: Boolean = false,
    val task: String? = null,
    val at: Long = System.currentTimeMillis(),
    val seconds: Int = 0,
    val actual: Int? = null,
    val outcome: Outcome = Outcome(),
)

data class Outcome(
    val success: Int = 0, val failed: Int = 0, val difficulty: String = "",
    val restSeconds: Int = 0, val bpm: Int? = null,
) {
    val count get() = (success + failed).takeIf { it > 0 }
    val difficult get() = difficulty == "어려움" || failed > success
}

// 하농 루틴은 등록된 순서를 유지하고, 날짜 차이를 기준으로 순환한다.
fun Exercise.hanonToday(day: LocalDate): List<Int> {
    if (type != EntryType.HANON) return emptyList()
    val numbers = title.split(',').mapNotNull { it.trim().toIntOrNull()?.takeIf { n -> n in 1..60 } }.distinct()
    if (!done || numbers.isEmpty()) return numbers
    val offset = Math.floorMod(day.toEpochDay() - at.localDay().toEpochDay(), numbers.size.toLong())
    return listOf(numbers[offset.toInt()])
}

fun List<Exercise>.forSong(id: Long, type: EntryType) = filter { it.song == id && it.type == type }

fun List<Exercise>.hardest(): String? = filter { it.type == EntryType.RESULT && it.outcome.difficult }
    .groupingBy { it.title.ifBlank { "곡 전체" } }.eachCount().maxByOrNull { it.value }?.key

fun List<PracticeSession>.tempoChange(): String? {
    val bpms = sortedBy { it.startedAt }.mapNotNull { it.bpm }
    if (bpms.isEmpty()) return null
    return if (bpms.size == 1) "${bpms.last()} BPM" else "${bpms.first()} → ${bpms.last()} BPM"
}
