package com.example.littlestar.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.littlestar.data.local.entity.SheetPageEntity
import com.example.littlestar.domain.model.SheetPageCount
import kotlinx.coroutines.flow.Flow

@Dao
interface SheetPageDao {
    @Query("SELECT * FROM sheet_page WHERE sheetMusicId = :sheetId ORDER BY pageOrder ASC")
    fun observePages(sheetId: Long): Flow<List<SheetPageEntity>>

    @Query("SELECT * FROM sheet_page ORDER BY sheetMusicId, pageOrder ASC")
    suspend fun getAllOnce(): List<SheetPageEntity>

    @Query("SELECT * FROM sheet_page WHERE sheetMusicId = :sheetId ORDER BY pageOrder ASC")
    suspend fun getForSheetOnce(sheetId: Long): List<SheetPageEntity>

    @Query("SELECT MAX(pageOrder) FROM sheet_page WHERE sheetMusicId = :sheetId")
    suspend fun maxPageOrder(sheetId: Long): Int?

    @Query("SELECT * FROM sheet_page WHERE id = :id")
    suspend fun getById(id: Long): SheetPageEntity?

    @Query("""UPDATE sheet_page SET filePath=:next WHERE id=:id AND sheetMusicId=:sheetId
        AND pageOrder=:position AND filePath=:previous""")
    suspend fun replaceImage(id: Long, sheetId: Long, position: Int, previous: String, next: String): Int

    @Update
    suspend fun update(page: SheetPageEntity)

    @Query("SELECT sheetMusicId, COUNT(*) AS count FROM sheet_page GROUP BY sheetMusicId")
    fun observePageCounts(): Flow<List<SheetPageCount>>

    @Insert
    suspend fun insertAll(pages: List<SheetPageEntity>)

    @Insert
    suspend fun insert(page: SheetPageEntity): Long

    @Query("DELETE FROM sheet_page WHERE sheetMusicId = :sheetId")
    suspend fun deleteForSheet(sheetId: Long)

    @Query("DELETE FROM sheet_page WHERE id = :id")
    suspend fun deleteById(id: Long)

    /** 기존 페이지를 삭제하고 새 페이지로 교체한다. */
    @Transaction
    suspend fun replaceForSheet(sheetId: Long, pages: List<SheetPageEntity>) {
        deleteForSheet(sheetId)
        insertAll(pages)
    }
}
