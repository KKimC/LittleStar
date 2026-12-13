package com.example.littlestar.data.local

import com.example.littlestar.data.local.entity.SheetDirectoryEntity
import com.example.littlestar.data.local.entity.SheetMusicEntity
import com.example.littlestar.domain.model.CZERNY_FOLDER
import com.example.littlestar.domain.model.PRINT_FOLDER

/**
 * 데이터베이스가 비어 있을 때 기본 디렉토리/악보를 채운다.
 *  - 간추린 체르니 100 : 30곡
 *  - 프린트 악보       : 빈 그룹
 *  - 하농              : 60곡(빈 악보)
 *
 * 기존 사용자 DB에는 [MIGRATION_8_9]가 하농을 1회 추가한다.
 */
object SeedData {

    private const val CERNY_DIR_ID = 1L
    private const val PRINT_DIR_ID = 2L
    private const val HANON_DIR_ID = 3L

    suspend fun seed(db: PianoFlowDatabase) {
        val directoryDao = db.sheetDirectoryDao()
        if (directoryDao.count() == 0) {
            directoryDao.insert(SheetDirectoryEntity(id = CERNY_DIR_ID, name = CZERNY_FOLDER, sortOrder = 1))
            directoryDao.insert(SheetDirectoryEntity(id = PRINT_DIR_ID, name = PRINT_FOLDER, sortOrder = 2))
            directoryDao.insert(SheetDirectoryEntity(id = HANON_DIR_ID, name = "하농", sortOrder = 3))

            directoryDao.insert(SheetDirectoryEntity(name = "연주곡", sortOrder = 4))
            val now = System.currentTimeMillis()

            // "간추린 체르니 100"은 30번 곡까지 있다.
            val cerny = (1..30).map { n ->
                SheetMusicEntity(
                    id = n.toLong(),
                    title = "간추린 체르니 ${n}번 곡",
                    composer = "카를 체르니",
                    directoryId = CERNY_DIR_ID,
                    czernyNumber = n,
                    lessonNote = null,
                    createdAt = now,
                    updatedAt = now,
                )
            }
            db.sheetMusicDao().insertAll(cerny)

            // 하농 1~60번(빈 악보)
            val hanon = (1..60).map { n ->
                SheetMusicEntity(
                    title = "하농 ${n}번",
                    composer = "하농",
                    directoryId = HANON_DIR_ID,
                    czernyNumber = null,
                    lessonNote = null,
                    createdAt = now,
                    updatedAt = now,
                )
            }
            db.sheetMusicDao().insertAll(hanon)
        }

        applyHanonTips(db)
    }

    /** 하농 곡의 레슨 노트가 비어 있으면 연주 팁을 채운다(사용자가 수정한 노트는 유지). */
    private suspend fun applyHanonTips(db: PianoFlowDatabase) {
        val hanonDir = db.sheetDirectoryDao().getAllOnce()
            .firstOrNull { it.name == "하농" } ?: return
        val titleRegex = Regex("""하농\s*(\d+)\s*번""")
        val now = System.currentTimeMillis()
        for (sheet in db.sheetMusicDao().getByDirectory(hanonDir.id)) {
            if (!sheet.lessonNote.isNullOrBlank()) continue
            val number = titleRegex.find(sheet.title)
                ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: continue
            val tip = hanonTips[number] ?: continue
            db.sheetMusicDao().updateLessonNote(sheet.id, tip, now)
        }
    }
}
