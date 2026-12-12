package com.example.littlestar.data.local.dao

import androidx.room.*
import com.example.littlestar.data.local.entity.*
import kotlinx.coroutines.flow.Flow

@Dao
interface StudyDao {
    @Query("SELECT * FROM practice_plan") fun plans(): Flow<List<PlanRow>>
    @Query("SELECT * FROM practice_plan") suspend fun allPlans(): List<PlanRow>
    @Query("SELECT * FROM practice_plan WHERE sheetId = :id") suspend fun plan(id: Long): PlanRow?
    @Upsert suspend fun put(row: PlanRow)
    @Query("SELECT * FROM practice_goal WHERE id = 1") fun goal(): Flow<GoalRow?>
    @Query("SELECT * FROM practice_goal WHERE id = 1") suspend fun currentGoal(): GoalRow?
    @Upsert suspend fun putGoal(row: GoalRow)

    @Transaction @Query("SELECT * FROM lesson ORDER BY date DESC") fun lessons(): Flow<List<LessonWithItems>>
    @Transaction @Query("SELECT * FROM lesson WHERE uploaded = 0") suspend fun pending(): List<LessonWithItems>
    @Query("SELECT EXISTS(SELECT 1 FROM lesson WHERE id = :id)") suspend fun hasLesson(id: String): Boolean
    @Query("UPDATE lesson SET uploaded = 1 WHERE id = :id") suspend fun markUploaded(id: String)
    @Query("SELECT MAX(date) FROM lesson") suspend fun latestDate(): Long?
    @Insert suspend fun addLesson(row: LessonRow)
    @Insert suspend fun addItems(rows: List<LessonItemRow>)
}
