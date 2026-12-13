package com.example.littlestar.domain.model

import java.time.LocalDate

/** 월요일부터 일요일까지의 하루 출석 여부 */
data class DayAttendance(
    val dayLabel: String,
    val practiced: Boolean,
    val isToday: Boolean = false,
)

/** 대시보드에 표시할 연습 통계 */
data class DashboardStats(
    val todaySeconds: Long,
    val goalMinutes: Int,
    val weekSeconds: Long,
    val weeklyAttendance: List<DayAttendance>,
    /** 폴더를 바꿀 때 전체 기록을 다시 조회하지 않도록 곡별 마지막 연습 시각을 보관한다. */
    val lastPracticeBySheet: Map<Long, Long>,
    /** 날짜별 연습 내역(곡 단위로 합산) — 월간 캘린더/일별 상세용 */
    val practiceByDay: Map<LocalDate, List<PracticeOnDay>> = emptyMap(),
) {
    /** 목표 달성률 (0f ~ 1f) */
    val goalProgress: Float
        get() = if (goalMinutes == 0) 0f else (todaySeconds / 60f / goalMinutes).coerceIn(0f, 1f)
}

/** 하루 동안 연습한 한 곡의 합산 결과 */
data class PracticeOnDay(
    val sheetId: Long,
    val title: String,
    val totalSeconds: Long,
)
