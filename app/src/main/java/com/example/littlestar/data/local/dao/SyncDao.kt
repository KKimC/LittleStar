package com.example.littlestar.data.local.dao

import androidx.room.Dao
import com.example.littlestar.data.local.entity.CloudRow
import kotlinx.coroutines.flow.Flow
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.littlestar.data.local.entity.SyncLinkEntity
import com.example.littlestar.data.local.entity.SyncStateEntity

@Dao
interface SyncDao {
    @Query("SELECT * FROM sync_link WHERE tableName = :table")
    suspend fun linksFor(table: String): List<SyncLinkEntity>

    @Query("SELECT * FROM sync_link WHERE tableName = :table AND localId = :localId LIMIT 1")
    suspend fun linkForLocal(table: String, localId: Long): SyncLinkEntity?

    @Query("SELECT * FROM sync_link WHERE tableName = :table AND remoteId = :remoteId LIMIT 1")
    suspend fun linkForRemote(table: String, remoteId: String): SyncLinkEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLink(link: SyncLinkEntity)

    @Query("DELETE FROM sync_link WHERE tableName = :table AND localId = :localId")
    suspend fun deleteLink(table: String, localId: Long)

    @Query("SELECT value FROM sync_state WHERE key = :key")
    suspend fun getState(key: String): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun setState(state: SyncStateEntity)

    @Query("SELECT key FROM sync_state WHERE key LIKE 'owner.%' LIMIT 1")
    suspend fun owner(): String?

    @Query("DELETE FROM sync_state WHERE key LIKE 'cursor.%'")
    suspend fun clearState()

    @Query("SELECT * FROM cloud_journal WHERE kind != 'base' ORDER BY at DESC")
    fun observeCloud(): Flow<List<CloudRow>>

    @Query("SELECT * FROM cloud_journal WHERE kind = 'exercises' ORDER BY at DESC")
    fun observeExercises(): Flow<List<CloudRow>>

    @Query("DELETE FROM cloud_journal WHERE kind = 'exercises' AND song = :song")
    suspend fun forgetExercises(song: Long)

    @Query("SELECT * FROM cloud_journal WHERE kind = :kind ORDER BY at DESC")
    suspend fun rows(kind: String): List<CloudRow>

    @Query("SELECT * FROM cloud_journal WHERE kind = 'base' AND id LIKE 'file.%'")
    suspend fun receipts(): List<CloudRow>

    @Query("SELECT * FROM cloud_journal WHERE kind = :kind AND dirty = 1 ORDER BY at DESC")
    suspend fun pending(kind: String): List<CloudRow>

    @Query("SELECT * FROM cloud_journal WHERE kind = 'exercises' AND song = :song")
    suspend fun exercises(song: Long): List<CloudRow>

    @Query("SELECT * FROM cloud_journal WHERE kind = :kind AND id = :id")
    suspend fun row(kind: String, id: String): CloudRow?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(row: CloudRow)

    @Query("DELETE FROM cloud_journal WHERE kind = :kind AND id = :id")
    suspend fun drop(kind: String, id: String)

    @Query("DELETE FROM cloud_journal WHERE kind = :kind AND id = :id AND at = :at")
    suspend fun dropIfUnchanged(kind: String, id: String, at: Long)

    @Query("UPDATE cloud_journal SET dirty = 0 WHERE kind = :kind AND id = :id AND at = :at AND payload = :payload")
    suspend fun sent(kind: String, id: String, at: Long, payload: String)
}
