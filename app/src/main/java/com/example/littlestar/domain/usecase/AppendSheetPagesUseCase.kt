package com.example.littlestar.domain.usecase

import com.example.littlestar.data.storage.SheetFileStorage
import com.example.littlestar.domain.model.SheetPage
import com.example.littlestar.domain.repository.SheetRepository

/**
 * 이미 등록된 악보에 페이지 이미지를 뒤에 추가하는 유스케이스.
 * 기존 페이지는 그대로 두고 마지막 페이지 번호 다음부터 이어서 저장한다.
 */
class AppendSheetPagesUseCase(
    private val sheetRepository: SheetRepository,
    private val fileStorage: SheetFileStorage,
) {
    suspend operator fun invoke(sheetId: Long, images: List<ByteArray>): Boolean {
        if (images.isEmpty()) return false
        val startOrder = sheetRepository.maxPageOrder(sheetId)
        val paths = fileStorage.savePages(sheetId, images, startOrder)
        if (paths.isEmpty()) return false
        val pages = paths.mapIndexed { index, path ->
            SheetPage(
                id = 0,
                sheetMusicId = sheetId,
                pageOrder = startOrder + index + 1,
                filePath = path,
            )
        }
        try {
            sheetRepository.insertPages(pages)
        } catch (e: Exception) {
            fileStorage.removePages(paths)
            throw e
        }
        return true
    }
}
