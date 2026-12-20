package com.example.littlestar.data.sync

import androidx.room.withTransaction
import com.example.littlestar.data.local.PianoFlowDatabase
import com.example.littlestar.data.local.entity.*
import com.example.littlestar.data.storage.BackupManager
import com.example.littlestar.data.storage.SheetFileStorage
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

data class DeviceProfile(val id: String, val name: String, val onPage: (Long, Int) -> Unit = { _, _ -> })

/** SyncEngine과 같은 잠금을 사용하여 복원, 삭제 및 동기화가 서로 교차하지 않게 한다. */
class CloudLibrary internal constructor(
    private val db: PianoFlowDatabase, private val files: SheetFileStorage, private val store: SyncStore,
    private val lock: Mutex, val device: DeviceProfile?,
) {
    private val dao = db.syncDao()
    val rows = dao.observeCloud()
    val history = PageHistory(db, files, store)
    internal val merge = MergeChanges(db)
    private val active = MutableStateFlow(false)
    val running = active.asStateFlow()
    internal fun busy(value: Boolean) { active.value = value }

    private suspend fun owner(): String {
        val uid = requireNotNull(store.currentUid()) { "Google 로그인이 필요해요." }
        check(dao.owner() == "owner.$uid") { "먼저 보관함 계정으로 동기화하세요." }
        (store as? FirebaseSyncStore)?.bind(uid)
        return uid
    }

    internal suspend fun <T> exclusive(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        lock.withLock {
            busy(true)
            try { block() } finally { busy(false) }
        }
    }

    suspend fun inspect() = exclusive { auditLibrary(db, files) }

    suspend fun localBytes(): Long = withContext(Dispatchers.IO) {
        listOf("sheets", "recordings").sumOf { kind ->
            files.toFile(kind).walkTopDown().filter { it.isFile }.sumOf { it.length() }
        }
    }

    suspend fun queue(song: Long, label: String) = db.queue(song, label)
    suspend fun dismiss(id: String) = dao.drop("notice", id)
    internal suspend fun notice(id: String, song: Long, label: String) {
        dao.save(CloudRow("notice", id, song, now(), JSONObject().put("label", label).toString()))
        dao.rows("notice").drop(12).forEach { dao.drop(it.kind, it.id) }
    }
    suspend fun position(song: Long, index: Int, at: Long = now()) = db.withTransaction {
        if (db.sheetMusicDao().getById(song) == null) return@withTransaction
        val previous = dao.row("practicePosition", song.toString())
        if (previous?.dirty == true && previous.at > at) return@withTransaction
        val page = db.sheetPageDao().getForSheetOnce(song).getOrNull(index)
        val payload = JSONObject().put("index", index.coerceAtLeast(0)).put("page", page?.id)
        dao.save(CloudRow("practicePosition", song.toString(), song, at, payload.toString(), true))
    }

    internal suspend fun pull(): Int {
        var count = 0
        for (kind in listOf("exercises", "practicePosition", "conflicts", "pageVersions", "backups", "devices")) {
            val key = "cursor.cloud.$kind"
            val batch = store.pull(kind, dao.getState(key) ?: 0L)
            var ready = true
            for (record in batch) {
                val f = record.fields
                val remote = f["song"] as? String
                val local = remote?.let { dao.linkForRemote(SyncTable.SHEET.tableName, it)?.localId }
                if (remote != null && local == null && record.deletedAt == null) {
                    // 삭제된 곡의 이력은 전역 목록에 남기되 다른 곡과 연결하지 않는다.
                    if (kind == "practicePosition" || kind == "conflicts" || kind == "exercises") continue
                }
                val song = local ?: 0L
                val id = if (kind == "practicePosition") song.toString() else record.remoteId
                val old = dao.row(kind, id)
                if (record.deletedAt != null) {
                    if (kind == "exercises" && old?.dirty == true && !old.json().optBoolean("removed")) continue
                    if (kind == "pageVersions") {
                        history.archive(id).delete()
                        dao.drop("base", "ack.$id")
                    }
                    dao.drop(kind, id)
                    continue
                }
                val at = (f["at"] as? Number)?.toLong() ?: record.updatedAt
                val data = JSONObject(f["payload"] as? String ?: "{}")
                if (kind == "practicePosition") {
                    if (old?.dirty == true || old?.at == at && old.json().optInt("index") == data.optInt("index")) continue
                    val page = (f["page"] as? String)?.let { dao.linkForRemote(SyncTable.PAGE.tableName, it) }
                    val pages = db.sheetPageDao().getForSheetOnce(song)
                    val index = pages.indexOfFirst { it.id == page?.localId }.takeIf { it >= 0 }
                        ?: data.optInt("index").coerceIn(0, maxOf(pages.lastIndex, 0))
                    if (pages.isEmpty() && f["page"] != null) { ready = false; continue }
                    data.put("index", index).put("page", pages.getOrNull(index)?.id)
                    device?.onPage?.invoke(song, index)
                } else if (old?.dirty == true) continue
                val row = CloudRow(kind, id, song, at, data.toString())
                if (old == row) continue
                dao.save(row)
                if (kind != "devices") count++
            }
            if (ready) batch.maxOfOrNull { it.updatedAt }?.let { dao.setState(SyncStateEntity(key, it)) }
        }
        return count
    }

    /** 곡 영구 삭제 후에는 과제의 제목과 결과도 서버에 남기지 않는다. */
    internal suspend fun removeExercises(song: Long) = db.withTransaction {
        for (row in dao.exercises(song)) {
            dao.save(row.copy(payload = JSONObject().put("removed", true).toString(), dirty = true, at = now()))
        }
    }

    internal suspend fun publish(uid: String, only: Long?, removalsOnly: Boolean = false): Int {
        var count = 0
        for (kind in listOf("exercises", "practicePosition", "conflicts", "pageVersions", "backups")) {
            for (row in dao.pending(kind)) {
                if (only != null && row.song != only) continue
                val remote = dao.linkForLocal(SyncTable.SHEET.tableName, row.song)?.remoteId
                val info = row.json()
                val remove = info.optBoolean("removed")
                if (removalsOnly && !remove) continue
                if (row.song != 0L && remote == null && !remove) {
                    if (db.sheetMusicDao().getById(row.song) == null && kind != "pageVersions") dao.drop(kind, row.id)
                    if (kind != "pageVersions") continue
                }
                val id = if (kind == "practicePosition") remote ?: continue else row.id
                val archive = kind == "pageVersions" || kind == "backups"
                val path = if (archive) archivePath(uid, kind, id) else null
                if (remove && path != null) store.removeFile(path)
                if (!remove && kind == "pageVersions") {
                    val file = history.archive(id)
                    val acknowledged = dao.row("base", "ack.$id")?.payload == info.getString("sha256")
                    if (!acknowledged && file.exists()) {
                        check(file.sha() == info.getString("sha256"))
                        store.sendFile(requireNotNull(path), file)
                    }
                }
                val page = if (kind == "practicePosition") {
                    val pageId = info.optLong("page")
                    info.remove("page")
                    dao.linkForLocal(SyncTable.PAGE.tableName, pageId)?.remoteId
                } else null
                val payload = if (kind == "exercises" && remove) "{}" else info.toString()
                store.upsert(kind, id, mapOf("song" to remote, "page" to page, "at" to row.at,
                    "updatedAt" to now(), "payload" to payload, "deletedAt" to if (remove) now() else null))
                if (remove) {
                    if (kind == "pageVersions") history.archive(id).delete()
                    dao.drop(kind, id)
                } else dao.sent(kind, row.id, row.at, row.payload)
                if (kind == "pageVersions") dao.drop("base", "ack.$id")
                count++
            }
        }
        return count
    }

    internal suspend fun announce(changed: Boolean) {
        val me = device ?: return
        val old = dao.row("devices", me.id)
        val at = now()
        if (!changed && old != null && at - old.at < 60_000 && old.json().optString("name") == me.name) return
        val signal = if (changed) newKey() else old?.json()?.optString("signal").orEmpty()
        val data = JSONObject().put("name", me.name).put("signal", signal).toString()
        store.upsert("devices", me.id, mapOf("updatedAt" to at, "at" to at, "payload" to data, "signal" to signal))
        dao.save(CloudRow("devices", me.id, 0, at, data))
    }

    suspend fun choose(row: CloudRow, other: Boolean) = exclusive { merge.choose(row, other) }
    suspend fun keep(row: CloudRow) = exclusive {
        db.withTransaction {
            check(dao.row(row.kind, row.id) == row)
            history.acknowledge(row)
        }
    }

    /** 대화상자를 연 뒤 달라진 이력과 현재 사진이 없는 쪽은 개별 확인 대상으로 남긴다. */
    internal suspend fun keepPhotos(selected: List<CloudRow>): Int = exclusive {
        db.withTransaction {
            val pages = db.sheetPageDao().getAllOnce().associateBy { it.sheetMusicId to it.pageOrder }
            var kept = 0
            for (row in selected.distinctBy { it.id }) {
                if (!row.isPhotoConflict()) continue
                val current = dao.row(row.kind, row.id) ?: continue
                // 전송만 완료된 경우에는 같은 버전이다.
                if (current != row.copy(dirty = current.dirty)) continue
                val page = pages[row.song to row.json().getInt("order")] ?: continue
                val file = files.toFile(page.filePath)
                if (!file.isFile || file.length() == 0L) continue
                history.acknowledge(current)
                kept++
            }
            kept
        }
    }

    private suspend fun historyOwner(row: CloudRow): String? {
        require(row.kind == "pageVersions" && !row.json().optBoolean("removed"))
        return if (history.archive(row.id).isFile) null else owner()
    }
    suspend fun compare(row: CloudRow) = exclusive { history.compare(row, historyOwner(row)) }
    suspend fun restoreVersion(row: CloudRow) = exclusive { history.restore(row, historyOwner(row)) }

    suspend fun remove(selected: List<CloudRow>) = exclusive {
        val uid = owner()
        db.withTransaction {
            for (row in selected) {
                require(row.kind in setOf("backups", "pageVersions") && !row.dirty)
                require(!row.json().optBoolean("conflict") && dao.row(row.kind, row.id) == row)
                dao.save(row.copy(payload = row.json().put("removed", true).toString(), dirty = true))
            }
        }
        if (publish(uid, null, removalsOnly = true) > 0) announce(true)
    }

    suspend fun backup(manager: BackupManager) = exclusive {
        val uid = owner()
        val id = newKey()
        val temp = files.toFile("$id.zip")
        try {
            check(manager.forArchive(temp).backup()) { "백업 파일을 만들지 못했어요." }
            val info = JSONObject().put("sha256", temp.sha()).put("bytes", temp.length())
                .put("device", device?.name ?: "Android").toString()
            val at = now()
            val path = archivePath(uid, "backups", id)
            store.sendFile(path, temp)
            store.upsert("backups", id, mapOf("updatedAt" to at, "at" to at, "payload" to info))
            dao.save(CloudRow("backups", id, 0, at, info))
            announce(true)
        } finally { temp.delete() }
    }

    internal suspend fun downloadBackup(row: CloudRow, target: File) {
        require(row.kind == "backups" && !row.dirty && dao.row(row.kind, row.id) == row)
        store.receiveFile(archivePath(owner(), row.kind, row.id), target)
        check(target.length() == row.json().getLong("bytes") && target.sha() == row.json().getString("sha256")) {
            "백업 내용이 달라 복원을 중단했어요."
        }
    }

    suspend fun restoreBackup(row: CloudRow, manager: BackupManager, prepare: () -> Unit) = exclusive {
        val temp = files.toFile("${newKey()}.zip")
        try {
            downloadBackup(row, temp)
            check(manager.backup()) { "현재 데이터를 보관할 수 없어 복원을 중단했어요." }
            prepare()
            check(manager.forArchive(temp).restore()) { "백업을 복원하지 못했어요." }
        } finally { temp.delete() }
    }
}
