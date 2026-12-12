package com.example.littlestar.data.storage

import androidx.room.withTransaction
import com.example.littlestar.data.local.PianoFlowDatabase
import com.example.littlestar.data.local.entity.*
import com.example.littlestar.data.sync.ScoreSource
import com.example.littlestar.data.sync.queue
import com.example.littlestar.domain.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class ImportSummary(val added: Int, val failed: Int, val last: String?, val more: Boolean) {
    fun message() = buildString {
        append("새 악보 ${added}개")
        if (last != null) append(" · $last")
        if (failed > 0) append(" · 실패 ${failed}개 (PDF 크기·암호·네트워크 확인)")
        if (more) append(" · 남은 파일은 다음 확인 때 가져와요.")
    }
}

/** 내려받은 PDF 해시, 모든 페이지와 동기화 대기 행을 한 트랜잭션으로 저장한다. */
internal class ScoreInbox(
    private val db: PianoFlowDatabase,
    private val storage: SheetFileStorage,
    private val pdf: ScorePdf,
    private val sync: () -> Unit,
) {
    private val lock = Mutex()
    private val receipts = db.syncDao()

    suspend fun receive(source: ScoreSource, folder: String, active: () -> Boolean): ImportSummary =
        withContext(Dispatchers.IO) {
            lock.withLock {
                var added = 0
                var failed = 0
                var last: String? = null
                var more = false
                for (file in source.list(folder)) {
                    ensureActive()
                    if (!active()) break
                    if (!isDotsScore(file.name)) continue
                    if (file.sha256.isNotBlank() && receipts.getState("pdf.${file.sha256}") != null) continue
                    if (added >= 5) {
                        more = true
                        break
                    }
                    try {
                        require(file.size in 1..(40L * 1024 * 1024))
                        val score = pdf.read(file.name) { source.download(file) }
                        check(file.sha256.isBlank() || file.sha256.equals(score.digest, ignoreCase = true))
                        ensureActive()
                        if (active() && save(score, active) != null) {
                            last = score.title
                            added++
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { failed++ }
                }
                ImportSummary(added, failed, last, more)
            }
        }

    // 교재 번호가 명확하고 현재 보이는 빈 칸만 사용한다. 저장 직전에 다시 확인한다.
    suspend fun emptySlot(title: String): Long? {
        val number = condensedNumber(title) ?: return null
        val row = db.sheetMusicDao().getByNumber(number) ?: return null
        if (db.studyDao().plan(row.id)?.plan?.visible == false) return null
        return row.id.takeIf { db.sheetPageDao().maxPageOrder(it) == null }
    }

    suspend fun fillSlot(score: PdfScore, expected: Long): Long? =
        lock.withLock { save(score, { true }, expected) }

    private suspend fun newSong(title: String): Long {
        val dirs = db.sheetDirectoryDao()
        val folder = dirs.getAllOnce().firstOrNull { it.name == SCORE_INBOX }?.id
            ?: dirs.insert(SheetDirectoryEntity(name = SCORE_INBOX,
                sortOrder = (dirs.maxSortOrder() ?: 0) + 1)).also { db.queue(0, "Dots 악보함") }
        val now = System.currentTimeMillis()
        return db.sheetMusicDao().insert(SheetMusicEntity(title = title, composer = null,
            directoryId = folder, czernyNumber = null, lessonNote = null, createdAt = now, updatedAt = now))
    }

    private suspend fun save(
        score: PdfScore,
        active: () -> Boolean,
        expected: Long? = null,
    ): Long? = withContext(NonCancellable) {
        var paths: List<String> = emptyList()
        val saved = try {
            db.withTransaction {
                val key = "pdf.${score.digest}"
                if (receipts.getState(key) != null || !active()) return@withTransaction null
                val slot = emptySlot(score.title)
                if (expected != null && expected != slot) return@withTransaction null
                val id = slot ?: newSong(score.title)
                paths = storage.savePages(id, score.pages)
                db.sheetPageDao().insertAll(paths.mapIndexed { index, path ->
                    SheetPageEntity(sheetMusicId = id, pageOrder = index + 1, filePath = path)
                })
                check(active())
                receipts.setState(SyncStateEntity(key, id))
                db.queue(id, "Dots PDF 악보")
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
