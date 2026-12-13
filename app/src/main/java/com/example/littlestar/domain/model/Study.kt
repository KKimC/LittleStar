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
    // 레슨 진도와 독립적으로, 직접 편집한 연습 목록에만 사용한다.
    val inRoutine: Boolean = false,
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
        it.plan.visible && (it.plan.inRoutine || (it.plan.course == Course.HANON && it.plan.number in hanon))
    }.sortedWith(
        compareBy({ it.plan.position }, { it.plan.course.ordinal }, { it.plan.number ?: Int.MAX_VALUE }, { it.title })
    )
    val byId = songs.associateBy { it.id }
    val currentIds = current.mapTo(mutableSetOf()) { it.id }
    fun practiceQueue(ids: LongArray?): List<StudySong> = if (ids == null) current else
        ids.asSequence().mapNotNull(byId::get).filter { it.plan.visible }.toList()
    // 새 숙제는 다음 레슨 준비에 남기되, 직접 편집한 연습 목록은 바꾸지 않는다.
    val lessonSongs = (current + lessons.firstOrNull()?.items.orEmpty().mapNotNull { byId[it.sheetId] })
        .distinctBy { it.id }.filter { it.plan.active }
    val perSong = sessions.groupBy { it.sheetMusicId }
    val sinceLesson = sessions.filter { it.startedAt >= (lessons.firstOrNull()?.date ?: 0L) }
    val practicedToday = sessions.filter { it.startedAt.localDay() == today }
    val secondsToday = practicedToday.groupBy { it.sheetMusicId }.mapValues { (_, rows) -> rows.seconds() }
    // 처음부터 연습해도 일일 목표와 통계에는 앞선 연습까지 모두 포함한다.
    private val restart = exercises.firstOrNull { it.type == EntryType.ROUTINE_START && it.at.localDay() == today }?.at
    val roundSeconds = if (restart == null) secondsToday else practicedToday.filter { it.startedAt >= restart }
        .groupBy { it.sheetMusicId }.mapValues { (_, rows) -> rows.seconds() }
    private fun reached(song: StudySong, seconds: Long?) =
        seconds != null && seconds > 0 && seconds >= song.plan.minutes * 60L

    fun roundDone(song: StudySong) = reached(song, roundSeconds[song.id])
    val remaining = current.filterNot(::roundDone)
    val canContinue = remaining.isNotEmpty() && current.any { (roundSeconds[it.id] ?: 0L) > 0 }
    fun done(song: StudySong) = reached(song, secondsToday[song.id])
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
