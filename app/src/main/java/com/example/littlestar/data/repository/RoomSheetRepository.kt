package com.example.littlestar.data.repository

import com.example.littlestar.core.util.AppDiagnostics
import com.example.littlestar.core.util.AppDiagnostics.Operation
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
    private val diagnostics: AppDiagnostics = AppDiagnostics(),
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

    override suspend fun insertDirectory(name: String): Long = diagnostics.measure(Operation.FOLDER_ADD) {
        val nextOrder = (sheetDirectoryDao.maxSortOrder() ?: 0) + 1
        val entity = SheetDirectoryEntity(name = name, sortOrder = nextOrder)
        sheetDirectoryDao.insert(entity).also { changed(0, "새 교재") }
    }

    override suspend fun renameDirectory(id: Long, name: String) = diagnostics.measure(Operation.FOLDER_RENAME, folder = id) {
        sheetDirectoryDao.rename(id, name)
        changed(0, "교재 이름")
    }

    override suspend fun deleteDirectory(id: Long) = diagnostics.measure(Operation.FOLDER_DELETE, folder = id) {
        sheetDirectoryDao.deleteById(id)
        changed(0, "교재 삭제")
    }

    override suspend fun getSheets(directoryId: Long): List<SheetMusic> =
        sheetMusicDao.getByDirectory(directoryId).map { it.toDomain() }

    override suspend fun moveSheet(sheetId: Long, directoryId: Long) = diagnostics.measure(Operation.SHEET_MOVE, sheetId, directoryId) {
        check(sheetMusicDao.moveToDirectory(sheetId, directoryId) == 1) { "이동할 악보가 없습니다." }
        changed(sheetId, "악보 이동")
    }

    override suspend fun insertSheet(sheet: SheetMusic): Long =
        diagnostics.measure(Operation.SHEET_ADD, folder = sheet.directoryId) {
            sheetMusicDao.insert(sheet.toEntity()).also { changed(it, "새 악보") }
        }

    override suspend fun updateLessonNote(sheetId: Long, note: String?) = diagnostics.measure(Operation.NOTE_SAVE, sheetId) {
        sheetMusicDao.updateLessonNote(sheetId, note, System.currentTimeMillis())
        changed(sheetId, "레슨 메모")
    }

    override suspend fun replacePages(sheetId: Long, pages: List<SheetPage>) = diagnostics.measure(Operation.PAGES_REPLACE, sheetId, count = pages.size) {
        sheetPageDao.replaceForSheet(sheetId, pages.map { it.toEntity() })
        changed(sheetId, "악보 교체")
    }

    override suspend fun replaceImage(page: SheetPage, newPath: String) =
        diagnostics.measure(Operation.PAGE_REPLACE, page.sheetMusicId) {
            (sheetPageDao.replaceImage(page.id, page.sheetMusicId, page.pageOrder, page.filePath, newPath) == 1)
                .also { if (it) changed(page.sheetMusicId, "${page.pageOrder}쪽 교체") }
        }

    override suspend fun insertPages(pages: List<SheetPage>) = diagnostics.measure(Operation.PAGES_ADD, pages.firstOrNull()?.sheetMusicId, count = pages.size) {
        sheetPageDao.insertAll(pages.map { it.toEntity() })
        pages.map { it.sheetMusicId }.distinct().forEach { changed(it, "악보 추가") }
    }

    override suspend fun maxPageOrder(sheetId: Long): Int =
        sheetPageDao.maxPageOrder(sheetId) ?: 0

    override suspend fun deleteSheet(sheetId: Long) = diagnostics.measure(Operation.SHEET_DELETE, sheetId) {
        sheetMusicDao.deleteById(sheetId)
        changed(sheetId, "악보 삭제")
    }
}
