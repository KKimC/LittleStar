package com.example.littlestar

import com.example.littlestar.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class CoachReportTest {
    private val day = LocalDate.of(2026, 12, 12)
    private fun at(days: Long) = day.minusDays(days).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val song = StudySong(SheetMusic(10, "소나티네\n1악장", null, 1, null, "악보 원본 메모", 0, 0), 4,
        Plan(Course.PIECE, stage = Stage.WORK, assignment = "왼손만 천천히", feedback = "피드백 비공개",
            targetBpm = 95, repetitions = 5))
    private val session = PracticeSession(1, 10, at(0), 0, at(0) + 90000, 90, "개인 비밀",
        PracticeSessionStatus.COMPLETED, bpm = 82, section = "9~16마디", hand = "왼손")
    private val data = StudyState(songs = listOf(song), today = day, sessions = listOf(session),
        lessons = listOf(Lesson("secret-lesson-id", at(1), day.plusDays(3).toEpochDay(), "레슨 메모", emptyList())),
        exercises = listOf(
            Exercise(10, EntryType.QUESTION, "손목 위치는?"), Exercise(10, EntryType.QUESTION, "해결함", done = true),
            Exercise(10, EntryType.RESULT, "9~16마디", hand = "왼손", at = at(0), outcome = Outcome(2, 1, "어려움")),
            Exercise(10, EntryType.BOOKMARK, "비공개 표식")
        ))

    @Test fun privateFieldsAndIdentifiersNeverLeaveTheLibrary() {
        val minimal = data.coachReport()
        val selected = data.coachReport(true)
        for (word in listOf("왼손만 천천히", "손목 위치는?")) {
            assertFalse(word in minimal)
            assertTrue(word in selected)
        }
        for (word in listOf("악보 원본 메모", "피드백 비공개", "개인 비밀", "레슨 메모", "secret-lesson-id",
            "해결함", "비공개 표식", "소나티네\n1악장")) {
            assertFalse(word in minimal || word in selected)
        }
        assertTrue("성공 2회 · 실패 1회" in selected)
        assertTrue("82 BPM" in selected && "95 BPM" in selected)
        assertTrue("다음 레슨 2026-12-15" in selected)
    }

    @Test fun calendarWindowAndTrashAreRespected() {
        val hidden = song.copy(sheet = song.sheet.copy(id = 11, title = "휴지통 악보"), plan = song.plan.copy(trashedAt = 1))
        val state = data.copy(songs = listOf(song, hidden), sessions = listOf(
            session.copy(startedAt = at(13)), session.copy(startedAt = at(14), section = "너무 오래됨"),
            session.copy(sheetMusicId = 11, section = "휴지통 구간"), session.copy(status = PracticeSessionStatus.RUNNING)))
        val report = state.coachReport()
        assertTrue("연습 1일 · 순연습 1분 30초" in report)
        assertFalse("너무 오래됨" in report || "휴지통" in report)
        assertFalse("성공 2회" in report)
        assertFalse("목표 5회 · 성공 5회" in report)
    }
}
