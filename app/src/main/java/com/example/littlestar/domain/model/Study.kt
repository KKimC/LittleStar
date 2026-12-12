package com.example.littlestar.domain.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class Stage(val label: String, val active: Boolean = false) {
    NEW("미시작"), WORK("연습 중", true), CHECK("검사 준비", true), PREVIEW("예습", true),
    AGAIN("재연습", true), PASS("통과"), HOLD("보류"), REVIEW("복습", true), KEEP("레퍼토리")
}

enum class Course(val label: String) { HANON("하농"), CZERNY("체르니"), PIECE("연주곡"), OTHER("기타") }
enum class GoalType(val label: String) { FREE("자유 연습"), TIME("시간"), SONGS("곡별"), BOTH("복합") }

data class PracticeGoal(
    val type: GoalType = GoalType.FREE,
    val minutes: Int = 60,
    val quietRecording: Boolean = true,
    val updatedAt: Long = 0,
)

// 곡과 별도로 유지한다. 진도를 바꿔도 원본 악보나 연습 기록은 건드리지 않는다.
data class Plan(
    val course: Course,
    val number: Int? = null,
    val stage: Stage = Stage.NEW,
    val position: Int = 0,
    val minutes: Int = 0,
    val targetBpm: Int? = null,
    val bpm: Int? = null,
    val section: String = "",
    val hand: String = "양손",
    val repetitions: Int = 0,
    val memorized: Boolean = false,
    val feedback: String = "",
    val assignment: String = "",
    val startedAt: Long? = null,
    val archived: Boolean = false,
    val trashedAt: Long? = null,
    val updatedAt: Long = 0,
) {
    val visible get() = !archived && trashedAt == null
    val active get() = stage.active && visible
}

// 9판의 잘못된 기본 행은 숨기되 기존 원격 연결은 유지한다. 늦게 도착하는 악보도 찾을 수 있다.
fun SheetMusic.legacyCzerny() = czernyNumber in 31..40 && title == "간추린 체르니 ${czernyNumber}번 곡"

fun SheetMusic.defaultPlan(): Plan = when {
    legacyCzerny() -> Plan(Course.OTHER, archived = true)
    czernyNumber in 1..30 -> Plan(Course.CZERNY, czernyNumber)
    composer == "하농" -> Plan(Course.HANON, Regex("[0-9]+").find(title)?.value?.toIntOrNull())
    else -> Plan(Course.PIECE)
}

data class LessonItem(
    val sheetId: Long, val title: String, val stage: Stage, val feedback: String, val assignment: String,
)
data class Lesson(
    val id: String, val date: Long, val nextDay: Long?, val note: String, val items: List<LessonItem>,
    val week: List<String> = emptyList(),
)

data class StudySong(val sheet: SheetMusic, val pages: Int, val plan: Plan) {
    val id get() = sheet.id
    val title get() = sheet.title
}

fun Long.localDay(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate()

data class StudyState(
    val songs: List<StudySong> = emptyList(),
    val sessions: List<PracticeSession> = emptyList(),
    val lessons: List<Lesson> = emptyList(),
    val goal: PracticeGoal = PracticeGoal(),
    val recordings: List<Recording> = emptyList(),
    val today: LocalDate = LocalDate.now(),
    val exercises: List<Exercise> = emptyList(),
) {
    val routine = exercises.firstOrNull { it.type == EntryType.HANON }
    val hanon = routine?.hanonToday(today).orEmpty()
    val current = songs.filter {
        it.plan.active || (it.plan.visible && it.plan.course == Course.HANON && it.plan.number in hanon)
    }.sortedWith(
        compareBy({ it.plan.position }, { it.plan.course.ordinal }, { it.plan.number ?: Int.MAX_VALUE }, { it.title })
    )
    val byId = songs.associateBy { it.id }
    val perSong = sessions.groupBy { it.sheetMusicId }
    val sinceLesson = sessions.filter { it.startedAt >= (lessons.firstOrNull()?.date ?: 0L) }
    val practicedToday = sessions.filter { it.startedAt.localDay() == today }
    val secondsToday = practicedToday.groupBy { it.sheetMusicId }.mapValues { (_, rows) -> rows.seconds() }
    fun done(song: StudySong): Boolean {
        val seconds = secondsToday[song.id] ?: return false
        return seconds > 0 && seconds >= song.plan.minutes * 60L
    }
    val completedCount = current.count(::done)
    val goalReached: Boolean get() {
        val all = current.isNotEmpty() && completedCount == current.size
        val time = practicedToday.seconds() >= goal.minutes * 60L
        return when (goal.type) {
            GoalType.FREE -> false
            GoalType.TIME -> time
            GoalType.SONGS -> all
            GoalType.BOTH -> all && time
        }
    }
    fun nextNumber(song: StudySong) = song.plan.number?.let { number ->
        if (song.sheet.czernyNumber == 30) return@let null
        songs.firstOrNull { it.sheet.directoryId == song.sheet.directoryId && it.plan.course == song.plan.course &&
            it.plan.number == number + 1 && it.plan.visible && it.plan.stage == Stage.NEW }
    }
}

fun List<PracticeSession>.seconds() = sumOf { it.durationSeconds?.toLong() ?: 0L }
fun List<PracticeSession>.days() = map { it.startedAt.localDay() }.distinct().size
