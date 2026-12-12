package com.example.littlestar.domain.model

import java.time.temporal.ChronoUnit

data class Review(val song: StudySong, val days: Long, val reason: String)

/** 실제 마지막 연습일을 기준으로 추천한다. 통과나 연습 상태를 자동 변경하지 않는다. */
fun StudyState.reviews(): List<Review> {
    val results = exercises.filter { it.type == EntryType.RESULT }.groupBy { it.song }
    return songs.mapNotNull { song ->
        val plan = song.plan
        if (!plan.visible || plan.stage == Stage.HOLD || song.id in secondsToday) return@mapNotNull null
        val last = perSong[song.id]?.maxOfOrNull { it.startedAt } ?: plan.updatedAt.takeIf { it > 0 }
            ?: return@mapNotNull null
        val days = ChronoUnit.DAYS.between(last.localDay(), today)
        val area = results[song.id]?.maxByOrNull { it.at }?.takeIf { it.at >= last && it.outcome.difficult }
        val reason = when {
            area != null && days >= 1 -> "지난번에 어려웠던 ${area.title.ifBlank { "곡 전체" }}"
            plan.stage == Stage.AGAIN && days >= 1 -> "레슨 재연습 과제"
            plan.stage == Stage.REVIEW && days >= 3 -> "복습 중인 곡"
            plan.stage == Stage.PASS && days >= 7 -> "통과한 곡 다시 보기"
            plan.stage == Stage.KEEP && days >= 14 -> if (plan.memorized) "암보 점검" else "레퍼토리 점검"
            else -> return@mapNotNull null
        }
        Review(song, days, reason)
    }.sortedByDescending { it.days }.take(3)
}
