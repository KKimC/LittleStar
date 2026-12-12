package com.example.littlestar

import com.example.littlestar.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class StudyStateTest {
    private val today = 1_700_000_000_000L
    private fun song(id: Long, number: Int) = StudySong(
        SheetMusic(id, "체르니 $number", null, 1, number, null, 0, 0),
        0, Plan(Course.CZERNY, number, Stage.WORK, minutes = 1)
    )
    private fun session(id: Long, seconds: Int) =
        PracticeSession(id, id, today, 0, today + seconds * 1000L, seconds, null, PracticeSessionStatus.COMPLETED)

    @Test fun combinedGoalRequiresTimeAndEveryActiveSong() {
        val state = StudyState(listOf(song(1, 1), song(2, 2)), sessions = listOf(session(1, 300)),
            goal = PracticeGoal(GoalType.BOTH, 5), today = today.localDay())
        assertFalse(state.goalReached)
        assertTrue(state.copy(goal = PracticeGoal(GoalType.TIME, 5)).goalReached)
        assertFalse(state.copy(sessions = state.sessions + session(2, 59)).goalReached)
        val complete = state.copy(sessions = state.sessions + session(2, 60))
        assertTrue(complete.goalReached)
        assertTrue(complete.copy(goal = PracticeGoal(GoalType.SONGS)).goalReached)
        assertFalse(complete.copy(goal = PracticeGoal()).goalReached)
        assertEquals(0, complete.copy(today = today.localDay().plusDays(1)).completedCount)
    }

    @Test fun endOfBookDoesNotSuggestAFictitiousExercise() {
        val book = StudyState(listOf(song(29, 29), song(30, 30), song(31, 31)).map {
            it.copy(plan = it.plan.copy(stage = Stage.NEW))
        })
        assertEquals(30, book.nextNumber(book.songs[0])?.plan?.number)
        assertNull(book.nextNumber(book.songs[1]))
    }
}
