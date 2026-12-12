package com.example.littlestar.data.sync

import androidx.room.withTransaction
import com.example.littlestar.data.local.PianoFlowDatabase
import com.example.littlestar.data.local.entity.*
import com.example.littlestar.data.storage.SheetFileStorage
import com.example.littlestar.domain.model.*
import java.io.File
import java.security.MessageDigest

/** 기기마다 다른 로컬 번호는 전송하지 않는다. 원격 곡 ID와 쪽 ID를 사용한다. */
internal class StudySync(
    private val db: PianoFlowDatabase,
    private val store: SyncStore,
    private val files: SheetFileStorage,
    private val cloud: CloudLibrary,
) {
    private val dao = db.studyDao()
    private val links = db.syncDao()
    private val sheet = SyncTable.SHEET.tableName
    private val page = SyncTable.PAGE.tableName

    private suspend fun remote(id: Long) = links.linkForLocal(sheet, id)?.remoteId
    private suspend fun local(id: String) = links.linkForRemote(sheet, id)?.localId
    private fun Map<*, *>.long(key: String) = (get(key) as? Number)?.toLong()
    private fun Map<*, *>.int(key: String) = long(key)?.toInt()
    private fun Map<*, *>.text(key: String) = get(key) as? String ?: ""
    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }

    suspend fun pull(pagesReady: Boolean): Int {
        var count = 0
        for (collection in listOf("plans", "goals", "lessons", "ink")) {
            // 아직 연결되지 않은 쪽의 필기를 다음 동기화에서 다시 받을 수 있게 한다.
            if (collection == "ink" && !pagesReady) continue
            val key = "cursor.study.$collection"
            val rows = store.pull(collection, links.getState(key) ?: 0)
            for (rec in rows) {
                val f = rec.fields
                when (collection) {
                    "plans" -> count += cloud.merge.receive(collection, local(rec.remoteId) ?: continue, rec)
                    "goals" -> count += cloud.merge.receive(collection, 0, rec)
                    "lessons" -> if (!dao.hasLesson(rec.remoteId)) {
                        val lesson = LessonRow(rec.remoteId, f.long("date") ?: continue, f.long("nextDay"), f.text("note"), true, f.text("week"))
                        val items = (f["items"] as? List<*>).orEmpty().mapIndexed { i, row ->
                            val m = row as Map<*, *>
                            LessonItemRow(lesson.id, i, local(m.text("song")) ?: 0L, m.text("title"),
                                Stage.valueOf(m.text("stage")), m.text("feedback"), m.text("assignment"))
                        }
                        db.withTransaction {
                            dao.addLesson(lesson)
                            dao.addItems(items)
                            cloud.notice(rec.remoteId, 0, "새 레슨 · " + items.joinToString(" / ") {
                                "${it.title} ${it.stage.label}"
                            })
                        }
                        count++
                    }
                    "ink" -> if (receiveInk(rec)) count++
                }
            }
            rows.maxOfOrNull { it.updatedAt }?.let { links.setState(SyncStateEntity(key, it)) }
        }
        return count
    }

    suspend fun push(uid: String, only: Long?, transfers: TransferQueue): Int {
        var count = 0
        val now = System.currentTimeMillis()
        for ((id, p) in dao.allPlans()) {
            if (only != null && id != only) continue
            val key = "plan.$id"
            val remote = remote(id) ?: continue
            if (links.getState(key) == p.updatedAt) continue
            store.upsert("plans", remote, p.fields() + mapOf("revision" to p.updatedAt, "updatedAt" to now))
            cloud.merge.baseline("plans", id, p.fields())
            links.setState(SyncStateEntity(key, p.updatedAt))
            count++
        }
        if (only == null || only == 0L) dao.currentGoal()?.goal?.let { g ->
            if (links.getState("goal") != g.updatedAt) {
                store.upsert("goals", "daily", mapOf("type" to g.type.name, "minutes" to g.minutes,
                    "quietRecording" to g.quietRecording, "revision" to g.updatedAt, "updatedAt" to now))
                cloud.merge.baseline("goals", 0, g.fields())
                links.setState(SyncStateEntity("goal", g.updatedAt))
                count++
            }
        }
        for ((lesson, rows) in dao.pending()) {
            if (only != null && rows.none { it.sheetId == only }) continue
            val items = rows.sortedBy { it.position }.map {
                mapOf("song" to remote(it.sheetId), "title" to it.title, "stage" to it.stage.name,
                    "feedback" to it.feedback, "assignment" to it.assignment)
            }
            store.upsert("lessons", lesson.id, mapOf("date" to lesson.date, "nextDay" to lesson.nextDay,
                "note" to lesson.note, "week" to lesson.week, "items" to items, "updatedAt" to now))
            dao.markUploaded(lesson.id)
            count++
        }
        val ids = links.linksFor(page).associateBy { it.localId }
        val marks = links.linksFor("ink").associateBy { it.localId }
        for (row in db.sheetPageDao().getAllOnce()) {
            if (only != null && row.sheetMusicId != only) continue
            val remote = ids[row.id]?.remoteId ?: continue
            val old = marks[row.id]
            val file = inkFile(row)
            if (!file.exists() && old == null) continue
            val hash = if (file.exists()) transfers.digest("ink", row.id, row.sheetMusicId, file) else "empty"
            if (old?.lastHash == hash && old.remoteId == remote) continue
            val path = "users/$uid/$SYNC_VERSION/ink/$remote-$hash.dat"
            if (hash != "empty") store.uploadBytes(path, file.readBytes())
            store.upsert("ink", remote, mapOf("sha256" to hash, "storagePath" to path, "updatedAt" to now))
            links.upsertLink(SyncLinkEntity("ink", row.id, remote, hash, true))
            count++
        }
        return count
    }

    private fun inkFile(row: SheetPageEntity) = files.toFile(
        "${files.relativeDir(row.sheetMusicId)}/page-%03d-ink.dat".format(row.pageOrder)
    )

    private suspend fun receiveInk(rec: RemoteRecord): Boolean {
        val id = links.linkForRemote(page, rec.remoteId)?.localId ?: return false
        val row = db.sheetPageDao().getById(id) ?: return false
        val file = inkFile(row)
        val previous = links.linkForLocal("ink", id)?.lastHash
        val hash = rec.fields.text("sha256")
        if (previous == hash) return false
        fun current() = if (file.exists()) digest(file.readBytes()) else "empty"
        val before = current()
        if (before != hash) {
            // 양쪽에서 그렸다면 지금 기기의 사진과 필기를 한 쌍으로 복구 가능하게 둔다.
            if (before != (previous ?: "empty")) {
                cloud.history.capture(row.sheetMusicId, row.pageOrder, row.filePath, "필기 충돌 · 이 기기", true)
            }
            if (hash == "empty") {
                if (file.exists()) check(file.delete())
            } else {
                val data = requireNotNull(store.downloadBytes(rec.fields.text("storagePath")))
                check(digest(data) == hash)
                check(current() == before) { "필기가 바뀌어 다시 동기화합니다." }
                file.parentFile?.mkdirs()
                val temp = File(file.path + ".incoming")
                temp.writeBytes(data)
                check(temp.renameTo(file))
            }
        }
        links.upsertLink(SyncLinkEntity("ink", id, rec.remoteId, hash, true))
        return true
    }
}
