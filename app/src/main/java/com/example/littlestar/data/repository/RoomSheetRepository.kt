package com.example.littlestar.data.repository

import com.example.littlestar.data.local.dao.SheetDirectoryDao
import com.example.littlestar.data.local.dao.SheetMusicDao
import com.example.littlestar.data.local.dao.SheetPageDao
import com.example.littlestar.data.local.entity.SheetDirectoryEntity
import com.example.littlestar.domain.model.SheetDirectory
import com.example.littlestar.domain.model.SheetMusic
import com.example.littlestar.domain.model.SheetPage
import com.example.littlestar.domain.model.SheetPageCount
import com.example.littlestar.domain.repository.SheetRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomSheetRepository(
    private val sheetDirectoryDao: SheetDirectoryDao,
    private val sheetMusicDao: SheetMusicDao,
    private val sheetPageDao: SheetPageDao,
    private val changed: suspend (Long, String) -> Unit = { _, _ -> },
) : SheetRepository {

    override fun observeDirectories(): Flow<List<SheetDirectory>> =
        sheetDirectoryDao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeAllSheets(): Flow<List<SheetMusic>> =
        sheetMusicDao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeSheets(directoryId: Long): Flow<List<SheetMusic>> =
        sheetMusicDao.observeByDirectory(directoryId).map { list -> list.map { it.toDomain() } }

    override fun observeSheet(sheetId: Long): Flow<SheetMusic?> =
        sheetMusicDao.observeById(sheetId).map { it?.toDomain() }

    override fun observePages(sheetId: Long): Flow<List<SheetPage>> =
        sheetPageDao.observePages(sheetId).map { list -> list.map { it.toDomain() } }

    override fun observePageCounts(): Flow<List<SheetPageCount>> =
        sheetPageDao.observePageCounts()

    override suspend fun getSheet(sheetId: Long): SheetMusic? =
        sheetMusicDao.getById(sheetId)?.toDomain()

    override suspend fun insertDirectory(name: String): Long {
        val nextOrder = (sheetDirectoryDao.maxSortOrder() ?: 0) + 1
        val entity = SheetDirectoryEntity(name = name, sortOrder = nextOrder)
        return sheetDirectoryDao.insert(entity).also { changed(0, "새 교재") }
    }

    override suspend fun renameDirectory(id: Long, name: String) {
        sheetDirectoryDao.rename(id, name)
        changed(0, "교재 이름")
    }

    override suspend fun deleteDirectory(id: Long) {
        sheetDirectoryDao.deleteById(id)
        changed(0, "교재 삭제")
    }

    override suspend fun getSheets(directoryId: Long): List<SheetMusic> =
        sheetMusicDao.getByDirectory(directoryId).map { it.toDomain() }

    override suspend fun moveSheet(sheetId: Long, directoryId: Long) {
        sheetMusicDao.moveToDirectory(sheetId, directoryId)
        changed(sheetId, "악보 이동")
    }

    override suspend fun insertSheet(sheet: SheetMusic): Long =
        sheetMusicDao.insert(sheet.toEntity()).also { changed(it, "새 악보") }

    override suspend fun updateLessonNote(sheetId: Long, note: String?) {
        sheetMusicDao.updateLessonNote(sheetId, note, System.currentTimeMillis())
        changed(sheetId, "레슨 메모")
    }

    override suspend fun replacePages(sheetId: Long, pages: List<SheetPage>) {
        sheetPageDao.replaceForSheet(sheetId, pages.map { it.toEntity() })
        changed(sheetId, "악보 교체")
    }

    override suspend fun replaceImage(page: SheetPage, newPath: String) =
        (sheetPageDao.replaceImage(page.id, page.sheetMusicId, page.pageOrder, page.filePath, newPath) == 1)
            .also { if (it) changed(page.sheetMusicId, "${page.pageOrder}쪽 교체") }

    override suspend fun insertPages(pages: List<SheetPage>) {
        sheetPageDao.insertAll(pages.map { it.toEntity() })
        pages.map { it.sheetMusicId }.distinct().forEach { changed(it, "악보 추가") }
    }

    override suspend fun maxPageOrder(sheetId: Long): Int =
        sheetPageDao.maxPageOrder(sheetId) ?: 0

    override suspend fun deleteSheet(sheetId: Long) {
        sheetMusicDao.deleteById(sheetId)
        changed(sheetId, "악보 삭제")
    }
}
