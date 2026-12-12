package com.example.littlestar.data.storage

import android.content.Context
import com.example.littlestar.data.local.PianoFlowDatabase
import com.example.littlestar.domain.model.SheetPage
import com.example.littlestar.domain.repository.SheetRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class HanonImportResult(
    val imported: Int,
    val skipped: Int,
    val missing: Int,
)

/**
 * 미리 변환해 둔 하농 이미지(N01.jpg ~ N60.jpg)를
 * 앱의 하농 악보 1쪽으로 일괄 등록하는 유틸리티.
 *
 * 이미지 위치: 기기 외부 앱 폴더 `Android/data/<package>/files/hanon-import/`
 * (adb로 push 가능하며 별도 저장소 권한이 필요 없다.)
 */
class HanonImporter(
    private val context: Context,
    private val db: PianoFlowDatabase,
    private val fileStorage: SheetFileStorage,
    private val sheetRepository: SheetRepository,
) {

    suspend fun import(sourceDirName: String = "hanon-import"): HanonImportResult =
        withContext(Dispatchers.IO) {
            val sourceDir = context.getExternalFilesDir(sourceDirName)
                ?: return@withContext HanonImportResult(0, 0, 0)
            if (!sourceDir.exists()) return@withContext HanonImportResult(0, 0, 0)

            val hanonDir = db.sheetDirectoryDao().getAllOnce()
                .firstOrNull { it.name == "하농" }
                ?: return@withContext HanonImportResult(0, 0, 0)

            val sheets = db.sheetMusicDao().getByDirectory(hanonDir.id)
            val titleRegex = Regex("""하농\s*(\d+)\s*번""")

            var imported = 0
            var skipped = 0
            var missing = 0

            for (sheet in sheets) {
                val number = titleRegex.find(sheet.title)
                    ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: continue

                // N01-1.jpg, N01-2.jpg ... (여러 페이지) 또는 N01.jpg(단일 페이지)
                val multiPagePattern = Regex("^N%02d-\\d+\\.jpg$".format(number))
                val multi = sourceDir.listFiles { f -> multiPagePattern.matches(f.name) }
                    ?.sortedBy { it.nameWithoutExtension.substringAfterLast('-').toIntOrNull() }
                    ?: emptyList()
                val single = File(sourceDir, "N%02d.jpg".format(number))
                val sources = if (multi.isNotEmpty()) multi else listOfNotNull(single.takeIf { it.exists() })

                if (sources.isEmpty()) {
                    missing++
                    continue
                }
                if (db.sheetPageDao().getForSheetOnce(sheet.id).isNotEmpty()) {
                    skipped++
                    continue
                }

                val pages = mutableListOf<SheetPage>()
                sources.forEachIndexed { index, source ->
                    val pageOrder = index + 1
                    val relative = fileStorage.pageRelativePath(sheet.id, pageOrder)
                    val target = fileStorage.toFile(relative)
                    target.parentFile?.mkdirs()
                    source.copyTo(target, overwrite = true)
                    pages += SheetPage(
                        id = 0,
                        sheetMusicId = sheet.id,
                        pageOrder = pageOrder,
                        filePath = relative,
                    )
                }
                sheetRepository.insertPages(pages)
                imported++
            }

            HanonImportResult(imported = imported, skipped = skipped, missing = missing)
        }
}
