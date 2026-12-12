package com.example.littlestar.domain.usecase

import com.example.littlestar.data.storage.SheetFileStorage
import com.example.littlestar.domain.model.SheetPage
import kotlinx.coroutines.flow.first
import com.example.littlestar.domain.repository.SheetRepository

/**
 * 기존 악보의 페이지 이미지를 새로 스캔한 이미지로 교체하는 유스케이스.
 * 악보 메타데이터/연습 기록/메모는 유지된다.
 */
class ReplaceSheetPagesUseCase(
    private val sheetRepository: SheetRepository,
    private val fileStorage: SheetFileStorage,
    private val history: com.example.littlestar.data.sync.PageHistory? = null,
) {
    suspend fun page(sheetId: Long, pageId: Long): SheetPage? =
        sheetRepository.observePages(sheetId).first().firstOrNull { it.id == pageId }

    // 촬영하는 동안 다른 기기에서 갱신된 페이지를 덮어쓰지 않는다.
    suspend fun replaceOne(page: SheetPage, image: ByteArray): Boolean =
        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
            val paths = fileStorage.savePages(page.sheetMusicId, listOf(image), page.pageOrder - 1)
            val saved = try {
                if (page(sheetId = page.sheetMusicId, pageId = page.id) != page) false
                else {
                    history?.capture(page.sheetMusicId, page.pageOrder, page.filePath)
                    sheetRepository.replaceImage(page, paths.single())
                }
            } catch (e: Exception) {
                fileStorage.removePages(paths)
                throw e
            }
            fileStorage.removePages(if (saved) listOf(page.filePath) else paths)
            saved
        }

    suspend operator fun invoke(sheetId: Long, images: List<ByteArray>) {
        val old = sheetRepository.observePages(sheetId).first()
        val paths = fileStorage.savePages(sheetId, images)
        val pages = paths.mapIndexed { index, path ->
            SheetPage(id = 0, sheetMusicId = sheetId, pageOrder = index + 1, filePath = path)
        }
        try {
            old.forEach { history?.capture(sheetId, it.pageOrder, it.filePath) }
            sheetRepository.replacePages(sheetId, pages)
        } catch (e: Exception) {
            fileStorage.removePages(paths)
            throw e
        }
        fileStorage.removePages(old.map { it.filePath })
    }
}
