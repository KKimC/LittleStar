package com.example.littlestar.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.littlestar.data.local.entity.PracticeSessionEntity
import com.example.littlestar.domain.model.SheetPracticeTotal
import kotlinx.coroutines.flow.Flow

@Dao
interface PracticeSessionDao {
    @Query("SELECT * FROM practice_session WHERE sheetMusicId = :sheetId ORDER BY startedAt DESC")
    fun observeBySheet(sheetId: Long): Flow<List<PracticeSessionEntity>>

    @Query("SELECT * FROM practice_session ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<PracticeSessionEntity>>

    @Query("SELECT * FROM practice_session WHERE status='COMPLETED' AND startedAt<:end AND (endedAt>=:start OR startedAt>=:start)")
    suspend fun between(start: Long, end: Long): List<PracticeSessionEntity>

    @Query("SELECT * FROM practice_session ORDER BY startedAt DESC")
    suspend fun getAllOnce(): List<PracticeSessionEntity>

    @Query("SELECT sheetMusicId, SUM(durationSeconds) AS totalSeconds FROM practice_session WHERE status = 'COMPLETED' GROUP BY sheetMusicId")
    fun observeTotalsBySheet(): Flow<List<SheetPracticeTotal>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(sessions: List<PracticeSessionEntity>)

    @Insert
    suspend fun insert(session: PracticeSessionEntity): Long

    @Update
    suspend fun update(session: PracticeSessionEntity)

    @Query("SELECT sheetMusicId FROM practice_session WHERE id = :id")
    suspend fun songId(id: Long): Long?

    @Query("SELECT * FROM practice_session WHERE id = :id")
    suspend fun getById(id: Long): PracticeSessionEntity?

    @Query("SELECT * FROM practice_session WHERE lakeTrace LIKE :prefix || '|%' LIMIT 1")
    suspend fun byTrace(prefix: String): PracticeSessionEntity?

    @Query("DELETE FROM practice_session WHERE id = :id")
    suspend fun deleteById(id: Long)

    // 늦게 도착한 체크포인트는 종료한 기록을 변경할 수 없다.
    @Query("""UPDATE practice_session SET endedAt=:end, durationSeconds=:seconds, lakeTrace=:trace
        WHERE id=:id AND status='RUNNING' AND (endedAt IS NULL OR endedAt < :end)""")
    suspend fun checkpoint(id: Long, end: Long, seconds: Int, trace: String): Int

    @Query("SELECT * FROM practice_session WHERE status='RUNNING' AND lakeTrace IS NOT NULL AND endedAt IS NOT NULL")
    suspend fun recoverable(): List<PracticeSessionEntity>

    @Query("UPDATE practice_session SET status = 'INTERRUPTED' WHERE status = 'RUNNING'")
    suspend fun interruptAllRunning(): Int
}
