package com.example.littlestar.data.storage

import androidx.room.withTransaction
import com.example.littlestar.data.local.PianoFlowDatabase
import com.example.littlestar.data.local.entity.*
import com.example.littlestar.data.sync.queue
import com.example.littlestar.domain.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 사용자가 선택한 PDF 해시, 모든 페이지와 동기화 대기 행을 한 트랜잭션으로 저장한다. */
internal class ScoreInbox(
    private val db: PianoFlowDatabase,
    private val storage: SheetFileStorage,
    private val sync: () -> Unit,
) {
    private val lock = Mutex()
    private val receipts = db.syncDao()

    // 교재 번호가 명확하고 현재 보이는 빈 칸만 사용한다. 저장 직전에 다시 확인한다.
    suspend fun emptySlot(title: String): Long? {
        val number = condensedNumber(title) ?: return null
        val row = db.sheetMusicDao().getByNumber(number) ?: return null
        if (db.studyDao().plan(row.id)?.plan?.visible == false) return null
        return row.id.takeIf { db.sheetPageDao().maxPageOrder(it) == null }
    }

    suspend fun fillSlot(score: PdfScore, expected: Long): Long? =
        lock.withLock { save(score, expected) }

    private suspend fun save(score: PdfScore, expected: Long): Long? = withContext(NonCancellable) {
        var paths: List<String> = emptyList()
        val saved = try {
            db.withTransaction {
                val key = "pdf.${score.digest}"
                if (receipts.getState(key) != null) return@withTransaction null
                val id = emptySlot(score.title)?.takeIf { it == expected } ?: return@withTransaction null
                paths = storage.savePages(id, score.pages)
                db.sheetPageDao().insertAll(paths.mapIndexed { index, path ->
                    SheetPageEntity(sheetMusicId = id, pageOrder = index + 1, filePath = path)
                })
                receipts.setState(SyncStateEntity(key, id))
                db.queue(id, "PDF 악보 등록")
                id
            }
        } catch (e: Exception) {
            storage.removePages(paths)
            throw e
        }
        if (saved != null) sync()
        saved
    }
}
