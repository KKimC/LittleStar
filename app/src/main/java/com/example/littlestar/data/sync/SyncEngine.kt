package com.example.littlestar.data.sync

import com.example.littlestar.core.util.AppDiagnostics
import com.example.littlestar.core.util.AppDiagnostics.Event
import com.example.littlestar.core.util.AppDiagnostics.Operation
import android.util.Log
import com.example.littlestar.data.local.PianoFlowDatabase
import com.example.littlestar.data.local.entity.PracticeSessionEntity
import com.example.littlestar.data.local.entity.RecordingEntity
import com.example.littlestar.data.local.entity.SheetDirectoryEntity
import com.example.littlestar.data.local.entity.SheetMusicEntity
import com.example.littlestar.data.local.entity.SheetPageEntity
import com.example.littlestar.data.local.entity.SyncLinkEntity
import com.example.littlestar.data.local.entity.SyncStateEntity
import com.example.littlestar.data.storage.RecordingFileStorage
import com.example.littlestar.data.storage.SheetFileStorage
import com.example.littlestar.domain.model.PracticeSessionStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.room.withTransaction
import java.util.UUID

/**
 * 증분 동기화 엔진.
 *
 * 전략: "pull 먼저, push 나중"
 *  - pull: `updatedAt > 마지막커서`인 문서만 받아 로컬에 반영하고 커서를 갱신한다.
 *          기본 연습곡을 연결하되 제목이 같은 사용자 악보는 구분한다.
 *  - push: 로컬 행의 동기화 필드 해시를 [SyncLinkEntity.lastHash]와 비교해 변경분만 업로드.
 *          로컬에서 사라진 행은 tombstone(deletedAt) 문서로 남긴다.
 *  - 파일(악보 이미지/녹음)은 Storage에 업로드하고 문서에는 storagePath만 저장한다.
 *  - 교재 진도, 레슨과 페이지별 필기는 부모 곡과 페이지가 연결된 후 동기화한다.
 */
class SyncEngine(
    private val db: PianoFlowDatabase,
    private val sheetFileStorage: SheetFileStorage,
    private val recordingFileStorage: RecordingFileStorage,
    private val store: SyncStore,
    device: DeviceProfile? = null,
    private val diagnostics: AppDiagnostics = AppDiagnostics(),
) {

    private val lock = Mutex()
    val cloud = CloudLibrary(db, sheetFileStorage, store, lock, device)
    private var only: Long? = null
    private lateinit var transfers: TransferQueue
    private var pendingFiles = 0
    private var currentSong = 0L

    /** 수동 실행과 WorkManager 실행이 같은 로컬 행을 두 번 올리지 않게 한다. */
    suspend fun sync(full: Boolean = false, song: Long? = null): SyncResult = lock.withLock {
        withContext(Dispatchers.IO) {
            val op = when {
                full -> Operation.SYNC_FULL
                song != null -> Operation.SYNC_SONG
                else -> Operation.SYNC
            }
            val span = diagnostics.begin(op, song)
            if (!store.isConfigured()) {
                diagnostics.event(Event.SYNC_UNCONFIGURED)
                span.finish(false)
                return@withContext SyncResult(error = "Firebase 설정이 없습니다.")
            }
            val uid = store.currentUid() ?: run {
                diagnostics.event(Event.SYNC_SIGNED_OUT)
                span.finish(false)
                return@withContext SyncResult(error = "로그인이 필요합니다.")
            }
            cloud.busy(true)
            only = song
            currentSong = song ?: 0L
            try {
                val dao = db.syncDao()
                val owner = "owner.$uid"
                check((dao.owner() ?: owner) == owner) {
                    "이 보관함을 동기화한 기존 계정으로 로그인하세요."
                }
                (store as? FirebaseSyncStore)?.bind(uid)
                dao.setState(SyncStateEntity(owner, 1))
                val queue = (dao.rows("pending") + dao.rows("error")).filter { song == null || it.song == song }
                transfers = TransferQueue(dao, queue.map { it.song }.toSet(), full || song != null)
                if (full) dao.clearState()
                pendingFiles = 0
                // 옛 버전이 파일 없이 완료 처리한 행도 다시 내려받는다.
                if (db.sheetPageDao().getAllOnce().any { sheetFileStorage.toFile(it.filePath).length() == 0L }) {
                    dao.setState(SyncStateEntity("cursor.files.pages", 0))
                }
                if (db.recordingDao().getAllOnce().any { recordingFileStorage.toFile(it.fileName).length() == 0L }) {
                    dao.setState(SyncStateEntity("cursor.files.recordings", 0))
                }
                val journal = StudySync(db, store, sheetFileStorage, cloud)
                diagnostics.event(Event.SYNC_PULL, song, count = queue.size)
                val libraryCount = pullLibrary() + pullPages()
                val pagesReady = pendingFiles == 0
                val pulled = libraryCount + pullSessions() + pullRecordings() + journal.pull(pagesReady) + cloud.pull()
                check(store.currentUid() == uid) { "로그인 계정이 바뀌었습니다." }
                diagnostics.event(Event.SYNC_PUSH, song, count = pulled)
                val pushed = pushDirectories() + pushSheets() + pushPages(uid) + pushSessions() + pushRecordings(uid) +
                    journal.push(uid, song, transfers) + cloud.publish(uid, song)
                if (pushed > 0) dao.setState(SyncStateEntity("notify", 1))
                cloud.announce(dao.getState("notify") == 1L)
                dao.setState(SyncStateEntity("notify", 0))
                if (pendingFiles == 0) {
                    queue.forEach { dao.dropIfUnchanged(it.kind, it.id, it.at) }
                    dao.setState(SyncStateEntity("lastSuccess", now()))
                    dao.save(com.example.littlestar.data.local.entity.CloudRow("status", "success", 0, now(), "{}"))
                } else errorRow("원본 파일 ${pendingFiles}개 확인 필요")
                span.finish(success = pendingFiles == 0, pushed = pushed, pulled = pulled, pending = pendingFiles)
                Log.d(TAG, "sync done: pushed=$pushed pulled=$pulled pending=$pendingFiles")
                SyncResult(pushed, pulled, if (pendingFiles > 0) {
                    "파일 ${pendingFiles}개가 대기 중입니다. 원본 기기에서 동기화한 뒤 다시 시도하세요."
                } else null)
            } catch (e: CancellationException) {
                span.finish(failure = e)
                throw e
            } catch (e: Exception) {
                span.finish(failure = e)
                runCatching { errorRow("연결 또는 원본 확인 필요") }
                Log.e(TAG, "sync failed · ${AppDiagnostics.reason(e)}")
                SyncResult(error = e.message ?: "동기화 중 오류가 발생했습니다.")
            } finally {
                cloud.busy(false)
            }
        }
    }

    private suspend fun errorRow(label: String) {
        db.syncDao().save(com.example.littlestar.data.local.entity.CloudRow("error",
            currentSong.toString(), currentSong, now(), org.json.JSONObject().put("label", label).toString()))
    }

    private fun selected(id: Long): Boolean {
        if (only != null && id != only) return false
        currentSong = id
        return true
    }

    // ---------------------------------------------------------------- push

    private suspend fun pushDirectories(): Int {
        val dao = db.syncDao()
        val now = System.currentTimeMillis()
        val links = dao.linksFor(SyncTable.DIRECTORY.tableName).associateBy { it.localId }
        val rows = db.sheetDirectoryDao().getAllOnce()
        var count = 0
        for (row in rows) {
            val hash = hashOf("dir", row.name, row.sortOrder)
            val link = links[row.id]
            if (link == null || link.lastHash != hash) {
                val remoteId = link?.remoteId ?: UUID.randomUUID().toString()
                store.upsert(
                    SyncTable.DIRECTORY.collection,
                    remoteId,
                    mapOf(
                        "name" to row.name,
                        "sortOrder" to row.sortOrder,
                        "updatedAt" to now,
                        "deletedAt" to null,
                    ),
                )
                dao.upsertLink(SyncLinkEntity(SyncTable.DIRECTORY.tableName, row.id, remoteId, hash, false))
                count++
            }
        }
        count += pushTombstones(SyncTable.DIRECTORY, links, rows.map { it.id }.toSet(), now)
        return count
    }

    private fun traceSheet(upload: Boolean, id: Long, folder: Long, remoteId: String) {
        if (!diagnostics.detailed()) return
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest("LittleStar/sheet/$remoteId".toByteArray())
        diagnostics.transfer(upload, id, folder, java.nio.ByteBuffer.wrap(bytes).long ushr 24)
    }

    private suspend fun pushSheets(): Int {
        val dao = db.syncDao()
        val now = System.currentTimeMillis()
        val links = dao.linksFor(SyncTable.SHEET.tableName).associateBy { it.localId }
        val rows = db.sheetMusicDao().getAllOnce()
        var count = 0
        for (row in rows) {
            if (!selected(row.id)) continue
            val directoryRemote = dao.linkForLocal(
                SyncTable.DIRECTORY.tableName, row.directoryId
            )?.remoteId ?: continue
            val hash = hashOf(
                "sheet", row.title, row.composer, row.directoryId, row.czernyNumber,
                row.lessonNote, row.createdAt,
            )
            val link = links[row.id]
            if (link == null || link.lastHash != hash) {
                val remoteId = link?.remoteId ?: UUID.randomUUID().toString()
                store.upsert(
                    SyncTable.SHEET.collection,
                    remoteId,
                    mapOf(
                        "title" to row.title,
                        "composer" to row.composer,
                        "directoryRemoteId" to directoryRemote,
                        "czernyNumber" to row.czernyNumber,
                        "lessonNote" to row.lessonNote,
                        "createdAt" to row.createdAt,
                        "updatedAt" to now,
                        "deletedAt" to null,
                    ),
                )
                cloud.merge.baseline("sheets", row.id, row.fields())
                dao.upsertLink(SyncLinkEntity(SyncTable.SHEET.tableName, row.id, remoteId, hash, false))
                traceSheet(true, row.id, row.directoryId, remoteId)
                count++
            }
        }
        val existing = rows.map { it.id }.toSet()
        for (id in links.keys - existing) if (only == null || only == id) cloud.removeExercises(id)
        count += pushTombstones(SyncTable.SHEET, links, existing, now)
        return count
    }

    private suspend fun pushPages(uid: String): Int {
        val dao = db.syncDao()
        val now = System.currentTimeMillis()
        val links = dao.linksFor(SyncTable.PAGE.tableName).associateBy { it.localId }
        val rows = db.sheetPageDao().getAllOnce()
        var count = 0
        for (row in rows) {
            if (!selected(row.sheetMusicId)) continue
            val sheetRemote = dao.linkForLocal(
                SyncTable.SHEET.tableName, row.sheetMusicId
            )?.remoteId ?: continue
            val link = links[row.id]
            val file = sheetFileStorage.toFile(row.filePath)
            if (file.length() == 0L) {
                pendingFiles++
                continue
            }
            val digest = transfers.digest("page", row.id, row.sheetMusicId, file)
            val hash = hashOf("page", row.pageOrder, digest)
            if (link?.lastHash == hash && link.fileSynced) continue
            val remoteId = link?.remoteId ?: UUID.randomUUID().toString()
            // 새 이미지 업로드 뒤 문서 쓰기가 실패해도 이전 이미지 주소는 유효하다.
            val storagePath = "users/$uid/$SYNC_VERSION/pages/$digest.img"
            transfers.sendImage(store, storagePath, file)
            store.upsert(
                SyncTable.PAGE.collection, remoteId,
                mapOf(
                    "sheetRemoteId" to sheetRemote,
                    "pageOrder" to row.pageOrder,
                    "sha256" to digest,
                    "storagePath" to storagePath,
                    "updatedAt" to now,
                    "deletedAt" to null,
                ),
            )
            dao.upsertLink(SyncLinkEntity(SyncTable.PAGE.tableName, row.id, remoteId, hash, true))
            count++
        }
        count += pushTombstones(SyncTable.PAGE, links, rows.map { it.id }.toSet(), now)
        return count
    }

    // 이관만으로 예전 세션 전체를 다시 업로드하지 않는다.
    private fun String.withLake(trace: String?, version: String?) =
        if (trace == null && version == null) this else hashOf(this, trace, version)

    private suspend fun pushSessions(): Int {
        val dao = db.syncDao()
        val now = System.currentTimeMillis()
        val links = dao.linksFor(SyncTable.SESSION.tableName).associateBy { it.localId }
        val rows = db.practiceSessionDao().getAllOnce()
        var count = 0
        for (row in rows) {
            // 진행 중인 세션은 다른 기기에 노출하지 않는다(종료 후 동기화).
            if (row.status == PracticeSessionStatus.RUNNING) continue
            if (!selected(row.sheetMusicId)) continue
            val sheetRemote = dao.linkForLocal(
                SyncTable.SHEET.tableName, row.sheetMusicId
            )?.remoteId ?: continue
            val hash = hashOf(
                "session", row.startedAt, row.endedAt, row.durationSeconds,
                row.dailyMemo, row.status.name, row.bpm, row.section, row.hand, row.repetitions,
            ).withLake(row.lakeTrace, row.memoVersion)
            val link = links[row.id]
            if (link == null || link.lastHash != hash) {
                val remoteId = link?.remoteId ?: row.lakeTrace?.substringBefore('|')?.let {
                    runCatching { UUID.fromString(it).toString() }.getOrNull()
                } ?: UUID.randomUUID().toString()
                store.upsert(
                    SyncTable.SESSION.collection,
                    remoteId,
                    mapOf(
                        "sheetRemoteId" to sheetRemote,
                        "startedAt" to row.startedAt,
                        "endedAt" to row.endedAt,
                        "durationSeconds" to row.durationSeconds,
                        "dailyMemo" to row.dailyMemo,
                        "lakeTrace" to row.lakeTrace, "memoVersion" to row.memoVersion,
                        "bpm" to row.bpm, "section" to row.section, "hand" to row.hand, "repetitions" to row.repetitions,
                        "status" to row.status.name,
                        "updatedAt" to now,
                        "deletedAt" to null,
                    ),
                )
                dao.upsertLink(SyncLinkEntity(SyncTable.SESSION.tableName, row.id, remoteId, hash, false))
                count++
            }
        }
        count += pushTombstones(SyncTable.SESSION, links, rows.map { it.id }.toSet(), now)
        return count
    }

    private suspend fun pushRecordings(uid: String): Int {
        val dao = db.syncDao()
        val now = System.currentTimeMillis()
        val links = dao.linksFor(SyncTable.RECORDING.tableName).associateBy { it.localId }
        val rows = db.recordingDao().getAllOnce()
        var count = 0
        for (row in rows) {
            if (!selected(row.sheetMusicId)) continue
            val sheetRemote = dao.linkForLocal(
                SyncTable.SHEET.tableName, row.sheetMusicId
            )?.remoteId ?: continue
            val link = links[row.id]
            val file = recordingFileStorage.toFile(row.fileName)
            if (file.length() == 0L) {
                pendingFiles++
                continue
            }
            val digest = transfers.digest("recording", row.id, row.sheetMusicId, file)
            val hash = hashOf("rec", row.durationSeconds, row.createdAt, row.isRepresentative, digest)
            if (link?.lastHash == hash && link.fileSynced) continue
            val remoteId = link?.remoteId ?: UUID.randomUUID().toString()
            val storagePath = "users/$uid/$SYNC_VERSION/recordings/$remoteId.m4a"
            if (link?.fileSynced != true || link.lastHash?.substringAfterLast('|') != digest) {
                store.uploadBytes(storagePath, file.readBytes())
            }
            store.upsert(
                SyncTable.RECORDING.collection, remoteId,
                mapOf(
                    "sheetRemoteId" to sheetRemote,
                    "durationSeconds" to row.durationSeconds,
                    "createdAt" to row.createdAt,
                    "isRepresentative" to row.isRepresentative,
                    "sha256" to digest,
                    "storagePath" to storagePath,
                    "updatedAt" to now,
                    "deletedAt" to null,
                ),
            )
            dao.upsertLink(SyncLinkEntity(SyncTable.RECORDING.tableName, row.id, remoteId, hash, true))
            count++
        }
        count += pushTombstones(SyncTable.RECORDING, links, rows.map { it.id }.toSet(), now)
        return count
    }

    /** 로컬에서 사라진 행을 서버 tombstone으로 남긴다. */
    private suspend fun pushTombstones(
        table: SyncTable,
        links: Map<Long, SyncLinkEntity>,
        localIds: Set<Long>,
        now: Long,
    ): Int {
        val dao = db.syncDao()
        var count = 0
        for (link in links.values) {
            if (link.localId in localIds) continue
            if (only != null && table == SyncTable.SHEET && only != link.localId) continue
            store.upsert(
                table.collection,
                link.remoteId,
                mapOf("deletedAt" to now, "updatedAt" to now),
            )
            if (table == SyncTable.SESSION) {
                dao.setState(SyncStateEntity("deleted.session.${link.remoteId}", now))
                dao.drop("memoConflict", link.remoteId)
            }
            dao.deleteLink(table.tableName, link.localId)
            count++
        }
        return count
    }

    // ---------------------------------------------------------------- pull

    private suspend fun pullLibrary(): Int {
        val dao = db.syncDao()
        val key = "cursor.directories"
        val batch = store.pull(SyncTable.DIRECTORY.collection, dao.getState(key) ?: 0L)
        var total = 0
        for (rec in batch) if (rec.deletedAt == null) total += pullDirectory(rec)
        // 먼저 곡 이동을 적용한다. 폴더부터 삭제하면 CASCADE가 옮긴 곡과 연습 기록까지 삭제한다.
        total += pullSheets()
        for (rec in batch) {
            if (rec.deletedAt == null) continue
            val table = SyncTable.DIRECTORY.tableName
            val link = dao.linkForRemote(table, rec.remoteId) ?: continue
            db.withTransaction {
                // 아직 올리지 않은 새 곡이 있다면 새 폴더로 보존한다.
                if (db.sheetMusicDao().countByDirectory(link.localId) == 0) {
                    db.sheetDirectoryDao().deleteById(link.localId)
                }
                dao.deleteLink(table, link.localId)
            }
        }
        batch.maxOfOrNull { it.updatedAt }?.let { dao.setState(SyncStateEntity(key, it)) }
        return total
    }

    private suspend fun pullDirectory(rec: RemoteRecord): Int {
        val dao = db.syncDao()
        val link = dao.linkForRemote(SyncTable.DIRECTORY.tableName, rec.remoteId)
        val name = rec.fields.str("name") ?: return 0
        val sortOrder = rec.fields.num("sortOrder")?.toInt() ?: 0
        val hash = hashOf("dir", name, sortOrder)
        if (link == null) {
            // 같은 이름의 로컬 디렉토리(시드 포함)가 있으면 새로 만들지 않고 연결한다.
            val existing = db.sheetDirectoryDao().getAllOnce().firstOrNull {
                it.name == name && dao.linkForLocal(SyncTable.DIRECTORY.tableName, it.id) == null
            }
            if (existing != null) {
                // 원격 값 기준 해시를 저장해, 로컬 값이 다르면 다음 push에서 로컬 우선으로 반영되게 한다.
                dao.upsertLink(
                    SyncLinkEntity(SyncTable.DIRECTORY.tableName, existing.id, rec.remoteId, hash, false)
                )
                return 0
            }
            val localId = db.sheetDirectoryDao().insert(
                SheetDirectoryEntity(name = name, sortOrder = sortOrder)
            )
            dao.upsertLink(SyncLinkEntity(SyncTable.DIRECTORY.tableName, localId, rec.remoteId, hash, false))
        } else {
            if (link.lastHash == hash) return 0
            db.sheetDirectoryDao().update(SheetDirectoryEntity(link.localId, name, sortOrder))
            dao.upsertLink(link.copy(lastHash = hash))
        }
        return 1
    }

    // 다른 기기의 영구 삭제와 이 기기의 미전송 변경이 겹치면 모든 자식 연결을 떼고 복구본으로 유지한다.
    private suspend fun preserveChangedSong(id: Long): Boolean {
        val dao = db.syncDao()
        val sheet = db.sheetMusicDao().getById(id) ?: return false
        val pages = db.sheetPageDao().getForSheetOnce(id)
        val changed = dao.row("pending", id.toString()) != null || pages.any { page ->
            val previous = dao.linkForLocal(SyncTable.PAGE.tableName, page.id)?.lastHash?.substringAfterLast('|')
            val file = sheetFileStorage.toFile(page.filePath)
            val ink = sheetFileStorage.ink(id, page.pageOrder)
            val mark = dao.linkForLocal("ink", page.id)?.lastHash ?: "empty"
            (file.exists() && previous != file.digest()) || (if (ink.exists()) ink.digest() else "empty") != mark
        }
        if (!changed) return false
        dao.deleteLink(SyncTable.SHEET.tableName, id)
        pages.forEach { dao.deleteLink(SyncTable.PAGE.tableName, it.id); dao.deleteLink("ink", it.id) }
        db.practiceSessionDao().getAllOnce().filter { it.sheetMusicId == id }.forEach {
            dao.deleteLink(SyncTable.SESSION.tableName, it.id)
        }
        db.recordingDao().getAllOnce().filter { it.sheetMusicId == id }.forEach {
            dao.deleteLink(SyncTable.RECORDING.tableName, it.id)
        }
        dao.setState(SyncStateEntity("plan.$id", -1))
        cloud.notice(newKey(), id, "${sheet.title} · 다른 기기에서 삭제했지만 수정본을 보존했어요.")
        return true
    }

    private suspend fun pullSheets(): Int = pullPaged(
        SyncTable.SHEET.collection, "cursor.${SyncTable.SHEET.collection}"
    ) { rec ->
        val dao = db.syncDao()
        val link = dao.linkForRemote(SyncTable.SHEET.tableName, rec.remoteId)
        if (rec.deletedAt != null) {
            link?.let {
                if (db.withTransaction { preserveChangedSong(it.localId) }) return@pullPaged 0
                db.withTransaction {
                    db.sheetMusicDao().deleteById(it.localId)
                    dao.forgetExercises(it.localId)
                    dao.deleteLink(SyncTable.SHEET.tableName, it.localId)
                }
                sheetFileStorage.deleteSheet(it.localId)
                recordingFileStorage.deleteSheet(it.localId)
            }
            return@pullPaged 0
        }
        val directoryRemote = rec.fields.str("directoryRemoteId") ?: return@pullPaged 0
        val directoryLocal = dao.linkForRemote(
            SyncTable.DIRECTORY.tableName, directoryRemote
        )?.localId ?: return@pullPaged 0
        val title = rec.fields.str("title") ?: return@pullPaged 0
        val composer = rec.fields.str("composer")
        val czerny = rec.fields.num("czernyNumber")?.toInt()
        val lessonNote = rec.fields.str("lessonNote")
        val createdAt = rec.fields.num("createdAt")?.toLong() ?: rec.updatedAt
        val hash = hashOf("sheet", title, composer, directoryLocal, czerny, lessonNote, createdAt)
        if (link == null && czerny != null) {
            // 두 기기에서 동시에 생성된 같은 기본 연습곡은 고유 번호로 한 번만 연결한다.
            val seed = db.sheetMusicDao().getByNumber(czerny)
            if (seed != null && dao.linkForLocal(SyncTable.SHEET.tableName, seed.id) != null) {
                return@pullPaged 0
            }
        }
        if (link == null) {
            // 기본 제공 곡만 자연 키로 맞춘다. 사용자가 같은 제목으로 저장한 두 곡은 별개다.
            val existing = db.sheetMusicDao().getAllOnce().firstOrNull {
                val seed = (czerny != null && it.czernyNumber == czerny) ||
                    (composer == "하농" && it.composer == composer && it.title == title)
                (seed || (it.title == title && it.createdAt == createdAt && it.directoryId == directoryLocal)) &&
                    dao.linkForLocal(SyncTable.SHEET.tableName, it.id) == null
            }
            if (existing != null) {
                val localNote = existing.lessonNote
                db.sheetMusicDao().update(existing.copy(
                    directoryId = directoryLocal, createdAt = createdAt,
                    lessonNote = if (existing.updatedAt > existing.createdAt && localNote != null &&
                        existing.updatedAt > rec.updatedAt) localNote else lessonNote,
                ))
                cloud.merge.baseline("sheets", existing.id, existing.copy(lessonNote = lessonNote,
                    directoryId = directoryLocal).fields())
                dao.upsertLink(SyncLinkEntity(SyncTable.SHEET.tableName, existing.id, rec.remoteId, hash))
                traceSheet(false, existing.id, directoryLocal, rec.remoteId)
                return@pullPaged 0
            }
            val localId = db.sheetMusicDao().insert(
                SheetMusicEntity(
                    title = title,
                    composer = composer,
                    directoryId = directoryLocal,
                    czernyNumber = czerny,
                    lessonNote = lessonNote,
                    createdAt = createdAt,
                    updatedAt = rec.updatedAt,
                )
            )
            cloud.merge.baseline("sheets", localId, requireNotNull(db.sheetMusicDao().getById(localId)).fields())
            dao.upsertLink(SyncLinkEntity(SyncTable.SHEET.tableName, localId, rec.remoteId, hash, false))
            traceSheet(false, localId, directoryLocal, rec.remoteId)
        } else {
            // 직전에 올린 값이 다시 내려와도 그 사이에 수정한 노트/폴더를 덮지 않는다.
            if (link.lastHash == hash) return@pullPaged 0
            var destination = directoryLocal
            db.withTransaction {
                val local = db.sheetMusicDao().getById(link.localId)
                val remote = SheetMusicEntity(link.localId, title, composer, directoryLocal, czerny,
                    lessonNote, createdAt, rec.updatedAt)
                if (local == null) {
                    db.sheetMusicDao().insert(remote)
                    cloud.notice(newKey(), link.localId, "$title · 삭제와 수정이 겹쳐 변경본을 보존했어요.")
                } else {
                    val dirty = link.lastHash != hashOf("sheet", local.title, local.composer, local.directoryId,
                        local.czernyNumber, local.lessonNote, local.createdAt)
                    val combined = cloud.merge.combine("sheets", link.localId, local.fields(), remote.fields(), dirty)
                    val updated = remote.applyFields(combined)
                    destination = updated.directoryId
                    db.sheetMusicDao().update(updated)
                }
                dao.upsertLink(link.copy(lastHash = hash))
            }
            traceSheet(false, link.localId, destination, rec.remoteId)
        }
        1
    }

    private suspend fun pullPages(): Int = pullPaged(
        SyncTable.PAGE.collection, "cursor.files.pages"
    ) { rec ->
        val dao = db.syncDao()
        val pages = db.sheetPageDao()
        val table = SyncTable.PAGE.tableName
        val link = dao.linkForRemote(table, rec.remoteId)
        if (rec.deletedAt != null) {
            link?.let {
                val old = pages.getById(it.localId)
                if (old != null) {
                    val local = sheetFileStorage.toFile(old.filePath)
                    val ink = sheetFileStorage.ink(old.sheetMusicId, old.pageOrder)
                    val priorInk = dao.linkForLocal("ink", old.id)?.lastHash ?: "empty"
                    if ((local.exists() && local.digest() != it.lastHash?.substringAfterLast('|')) ||
                        (if (ink.exists()) ink.digest() else "empty") != priorInk) {
                        cloud.history.capture(old.sheetMusicId, old.pageOrder, old.filePath, "삭제 전 수정본", true)
                    }
                }
                db.withTransaction {
                    pages.deleteById(it.localId)
                    dao.deleteLink(table, it.localId)
                }
                old?.let { page -> sheetFileStorage.toFile(page.filePath).delete() }
            }
            return@pullPaged 0
        }
        val sheet = localSheet(rec) ?: return@pullPaged 0
        currentSong = sheet
        val order = rec.fields.num("pageOrder")?.toInt() ?: return@pullPaged 0
        val current = if (link != null) {
            // 이 기기에서 다시 스캔하거나 삭제한 옛 페이지는 push에서 삭제를 알린다.
            pages.getById(link.localId) ?: return@pullPaged 0
        } else pages.getForSheetOnce(sheet).firstOrNull { it.pageOrder == order }
        val old = current?.let { sheetFileStorage.toFile(it.filePath) }
        // 같은 페이지 ID를 유지하는 부분 교체에서도 이전 업로드의 응답이 로컬 수정을 덮지 않는다.
        val remoteDigest = rec.fields.str("sha256")
        if (remoteDigest != null && link?.lastHash == hashOf("page", order, remoteDigest) &&
            link.fileSynced && old != null && old.length() > 0 && old.digest() != remoteDigest
        ) return@pullPaged 0
        val incoming = fetchFile(rec, link, old) ?: return@pullPaged 0
        // 해시가 없는 구버전 문서는 내려받은 실제 파일로 동일본과 직전 업로드를 구분한다.
        val file = if (remoteDigest == null && incoming.bytes != null && link != null &&
            old != null && old.length() > 0) {
            if (link.fileSynced && link.lastHash == hashOf("page", order, incoming.digest)) return@pullPaged 0
            if (old.digest() == incoming.digest) incoming.copy(bytes = null) else incoming
        } else incoming
        val collision = link == null && current != null && dao.linkForLocal(table, current.id) == null &&
            old != null && old.length() > 0 && old.digest() != file.digest
        val existing = if (collision) null else current
        val hash = hashOf("page", order, file.digest)
        if (file.bytes == null && link?.lastHash == hash && link.fileSynced) return@pullPaged 0
        if (file.bytes != null && existing != null && old != null && old.exists() && link != null &&
            old.digest() != link.lastHash?.substringAfterLast('|')) {
            cloud.history.capture(sheet, order, existing.filePath, PHOTO_CONFLICT, true)
        }
        val path = if (file.bytes == null) requireNotNull(existing).filePath
            else sheetFileStorage.savePages(sheet, listOf(file.bytes), order - 1).single()
        db.withTransaction {
            if (existing != null) check(pages.getById(existing.id) == existing) { "악보가 변경되어 다시 확인합니다." }
            // 파일 검증이 끝난 후에만 번호를 옮겨 두 기기가 각각 추가한 페이지를 보존한다.
            if (collision) {
                val next = (pages.maxPageOrder(sheet) ?: 0) + 1
                pages.update(requireNotNull(current).copy(pageOrder = next))
            }
            val row = SheetPageEntity(sheetMusicId = sheet, pageOrder = order, filePath = path)
            val id = if (existing == null) pages.insert(row) else {
                pages.update(row.copy(id = existing.id))
                existing.id
            }
            dao.upsertLink(SyncLinkEntity(table, id, rec.remoteId, hash, true))
        }
        if (existing != null && path != existing.filePath) {
            old?.delete()
            cloud.notice(rec.remoteId, sheet, "${db.sheetMusicDao().getById(sheet)?.title} · ${order}쪽 업데이트")
        }
        1
    }

    private suspend fun pullSessions(): Int = pullPaged(
        SyncTable.SESSION.collection, "cursor.${SyncTable.SESSION.collection}"
    ) { rec -> db.withTransaction { mergeSession(rec) } }

    private suspend fun mergeSession(rec: RemoteRecord): Int {
        val dao = db.syncDao()
        val table = SyncTable.SESSION.tableName
        val sessions = db.practiceSessionDao()
        val tombstone = "deleted.session.${rec.remoteId}"
        // 전송 직후 연결 행을 쓰기 전에 중단되어도 UUID로 원래 세션에 다시 연결한다.
        val link = dao.linkForRemote(table, rec.remoteId) ?: run {
            if (runCatching { UUID.fromString(rec.remoteId).toString() }.getOrNull() == rec.remoteId) {
                sessions.byTrace(rec.remoteId)?.let {
                    SyncLinkEntity(table, it.id, rec.remoteId, "", false).also { found -> dao.upsertLink(found) }
                }
            } else null
        }
        if (rec.deletedAt != null) {
            dao.setState(SyncStateEntity(tombstone, rec.updatedAt))
            dao.drop("memoConflict", rec.remoteId)
            link?.let {
                sessions.deleteById(it.localId)
                dao.deleteLink(table, it.localId)
            }
            return 0
        }
        if (dao.getState(tombstone) != null) return 0
        val sheet = localSheet(rec) ?: return 0
        val fields = rec.fields
        val row = PracticeSessionEntity(
            id = link?.localId ?: 0L, sheetMusicId = sheet, startedRealtimeMs = 0L,
            startedAt = fields.num("startedAt")?.toLong() ?: return 0,
            endedAt = fields.num("endedAt")?.toLong(), durationSeconds = fields.num("durationSeconds")?.toInt(),
            dailyMemo = fields.str("dailyMemo"), bpm = fields.num("bpm")?.toInt(),
            section = fields.str("section"), hand = fields.str("hand"),
            repetitions = fields.num("repetitions")?.toInt(), lakeTrace = fields.str("lakeTrace"),
            memoVersion = fields.str("memoVersion"),
            status = PracticeSessionStatus.entries.find { it.name == fields.str("status") } ?: PracticeSessionStatus.COMPLETED,
        )
        val hash = hashOf("session", row.startedAt, row.endedAt, row.durationSeconds, row.dailyMemo,
            row.status.name, row.bpm, row.section, row.hand, row.repetitions).withLake(row.lakeTrace, row.memoVersion)
        if (link == null) {
            val id = sessions.insert(row)
            dao.upsertLink(SyncLinkEntity(table, id, rec.remoteId, hash, false))
            return 1
        }
        // 같은 부모에서 갈라진 메모는 논리 순번과 작업 UUID로 결정한다. 삭제된 로컬 행은 되살리지 않는다.
        val local = sessions.getById(link.localId) ?: return 0
        val version = row.memoVersion
        if (local.memoVersion != null && version != null && local.memoVersion != version &&
            local.memoVersion.substringBefore('-') == version.substringBefore('-')) {
            val alternate = if (local.memoVersion > version) row.dailyMemo else local.dailyMemo
            dao.save(com.example.littlestar.data.local.entity.CloudRow("memoConflict", rec.remoteId,
                local.sheetMusicId, rec.updatedAt, org.json.JSONObject().put("memo", alternate.orEmpty()).toString()))
        }
        if (local.memoVersion.orEmpty() > version.orEmpty() || link.lastHash == hash) return 0
        sessions.update(row)
        dao.upsertLink(link.copy(lastHash = hash))
        return 1
    }

    private suspend fun pullRecordings(): Int = pullPaged(
        SyncTable.RECORDING.collection, "cursor.files.recordings"
    ) { rec ->
        val dao = db.syncDao()
        val recordings = db.recordingDao()
        val table = SyncTable.RECORDING.tableName
        val link = dao.linkForRemote(table, rec.remoteId)
        val existing = link?.let { recordings.getById(it.localId) }
        if (rec.deletedAt != null) {
            link?.let {
                db.withTransaction {
                    recordings.deleteById(it.localId)
                    dao.deleteLink(table, it.localId)
                }
                existing?.let { row -> recordingFileStorage.delete(row.fileName) }
            }
            return@pullPaged 0
        }
        if (link != null && existing == null) return@pullPaged 0
        val sheet = localSheet(rec) ?: return@pullPaged 0
        val duration = rec.fields.num("durationSeconds")?.toInt() ?: 0
        val createdAt = rec.fields.num("createdAt")?.toLong() ?: rec.updatedAt
        val star = rec.fields.bool("isRepresentative")
        val old = existing?.let { recordingFileStorage.toFile(it.fileName) }
        val file = fetchFile(rec, link, old) ?: return@pullPaged 0
        val hash = hashOf("rec", duration, createdAt, star, file.digest)
        if (file.bytes == null && link?.lastHash == hash && link.fileSynced) return@pullPaged 0
        val path = if (file.bytes == null) requireNotNull(existing).fileName else {
            val name = "${recordingFileStorage.relativeDir(sheet)}/rec-${UUID.randomUUID()}.m4a"
            recordingFileStorage.prepareFile(name).writeBytes(file.bytes)
            name
        }
        db.withTransaction {
            val row = RecordingEntity(
                sheetMusicId = sheet, fileName = path, durationSeconds = duration,
                createdAt = createdAt, isRepresentative = star,
            )
            val id = if (existing == null) recordings.insert(row) else {
                recordings.update(row.copy(id = existing.id))
                existing.id
            }
            dao.upsertLink(SyncLinkEntity(table, id, rec.remoteId, hash, true))
        }
        if (existing != null && path != existing.fileName) old?.delete()
        1
    }

    private suspend fun localSheet(rec: RemoteRecord): Long? {
        val remote = rec.fields.str("sheetRemoteId") ?: return null
        val id = db.syncDao().linkForRemote(SyncTable.SHEET.tableName, remote)?.localId ?: return null
        return id.takeIf { db.sheetMusicDao().getById(it) != null }
    }

    private suspend fun pullPaged(
        collection: String,
        cursorKey: String,
        handle: suspend (RemoteRecord) -> Int,
    ): Int {
        val dao = db.syncDao()
        val since = dao.getState(cursorKey) ?: 0L
        val before = pendingFiles
        val batch = store.pull(collection, since)
        var total = 0
        // 교체된 페이지의 새 파일이 준비되기 전에 이전 쪽을 삭제하지 않는다.
        for (rec in batch.sortedBy { it.deletedAt != null }) {
            if (pendingFiles > before && rec.deletedAt != null) continue
            total += handle(rec)
        }
        if (pendingFiles == before) {
            batch.maxOfOrNull { it.updatedAt }?.let { dao.setState(SyncStateEntity(cursorKey, it)) }
        }
        return total
    }

    private data class IncomingFile(val digest: String, val bytes: ByteArray?)

    private suspend fun fetchFile(rec: RemoteRecord, link: SyncLinkEntity?, old: File?): IncomingFile? {
        val path = rec.fields.str("storagePath")
        if (path == null) {
            // 구 버전에서 원본 업로드가 빠진 경우, 원본이 있는 기기만 다시 올린다.
            if (link != null && old != null && old.length() > 0) {
                db.syncDao().upsertLink(link.copy(fileSynced = false))
            } else pendingFiles++
            return null
        }
        val expected = rec.fields.str("sha256")
        if (link != null && old != null && old.length() > 0) {
            val local = old.digest()
            if (local == (expected ?: link.lastHash?.substringAfterLast('|'))) return IncomingFile(local, null)
        }
        val bytes = store.downloadBytes(path)
        check(bytes != null && bytes.isNotEmpty()) { "파일을 받지 못했습니다. 다시 동기화하세요." }
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).hex()
        check(expected == null || digest == expected) { "파일 내용이 일치하지 않습니다. 다시 동기화하세요." }
        return IncomingFile(digest, bytes)
    }

    private fun File.digest() = sha()

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    private fun hashOf(vararg parts: Any?): String =
        parts.joinToString("|") { it?.toString() ?: "" }

    companion object {
        private const val TAG = "SyncEngine"
    }
}

private fun Map<String, Any?>.str(key: String): String? =
    this[key]?.toString()?.takeIf { it.isNotBlank() }

private fun Map<String, Any?>.num(key: String): Number? = this[key] as? Number

private fun Map<String, Any?>.bool(key: String): Boolean = when (val v = this[key]) {
    is Boolean -> v
    is Number -> v.toInt() != 0
    else -> false
}
