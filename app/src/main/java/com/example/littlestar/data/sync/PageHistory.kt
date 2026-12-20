package com.example.littlestar.data.sync

import androidx.room.withTransaction
import com.example.littlestar.data.local.PianoFlowDatabase
import com.example.littlestar.data.local.entity.CloudRow
import com.example.littlestar.data.local.entity.SheetPageEntity
import com.example.littlestar.data.storage.SheetFileStorage
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

// 구버전 이력도 같은 분류를 쓰도록 저장 당시의 사유와 정확히 일치할 때만 묶는다.
internal const val PHOTO_CONFLICT = "사진 충돌 · 이 기기"

internal fun CloudRow.isPhotoConflict(): Boolean =
    kind == "pageVersions" && song > 0 && json().let {
        it.optBoolean("conflict") && !it.optBoolean("removed") &&
            it.optInt("order") > 0 && it.optString("reason") == PHOTO_CONFLICT
    }

internal fun File.sha(): String {
    val hash = MessageDigest.getInstance("SHA-256")
    inputStream().buffered().use { input ->
        val buffer = ByteArray(65536)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            hash.update(buffer, 0, n)
        }
    }
    return hash.digest().joinToString("") { "%02x".format(it) }
}

internal fun archivePath(uid: String, kind: String, id: String): String {
    require(kind == "backups" || kind == "pageVersions")
    require(id.matches(Regex("[a-f0-9-]{36}")))
    return "users/$uid/$SYNC_VERSION/$kind/$id.zip"
}

internal fun SheetFileStorage.ink(sheet: Long, order: Int) =
    toFile("${relativeDir(sheet)}/page-%03d-ink.dat".format(order))

/** 사진과 해당 사진 위의 필기를 한 파일로 묶는다. 여러 번 오프라인으로 교체해도 각 시점이 남는다. */
class PageHistory internal constructor(
    private val db: PianoFlowDatabase, private val files: SheetFileStorage, private val store: SyncStore,
) {
    private val dao = db.syncDao()
    internal fun archive(id: String): File {
        require(id.matches(Regex("[a-f0-9-]{36}")))
        return files.toFile("versions/$id.zip")
    }

    suspend fun capture(song: Long, order: Int, path: String, reason: String = "교체 전",
                        conflict: Boolean = false, push: Boolean = true) = withContext(Dispatchers.IO) {
        val image = files.toFile(path)
        if (image.length() <= 0) return@withContext null
        val ink = files.ink(song, order)
        val id = newKey()
        val zip = archive(id)
        zip.parentFile?.mkdirs()
        try {
            ZipOutputStream(zip.outputStream().buffered()).use { stream ->
                for ((file, name) in listOf(image to "image", ink to "ink")) {
                    if (!file.isFile) continue
                    stream.putNextEntry(ZipEntry(name))
                    file.inputStream().use { it.copyTo(stream) }
                    stream.closeEntry()
                }
            }
            val info = JSONObject().put("order", order).put("reason", reason).put("conflict", conflict)
                .put("bytes", zip.length()).put("sha256", zip.sha()).put("ink", ink.exists())
                .put("title", db.sheetMusicDao().getById(song)?.title ?: "악보")
            dao.save(CloudRow("pageVersions", id, song, now(), info.toString(), push))
            zip
        } catch (e: Exception) {
            zip.delete()
            throw e
        }
    }

    internal suspend fun materialize(row: CloudRow, uid: String?): File {
        val target = archive(row.id)
        val info = row.json()
        val expected = info.getString("sha256")
        if (target.exists() && target.sha() == expected) return target
        check(!row.dirty && uid != null) { "보관한 원본을 찾지 못했어요." }
        val temp = File(target.path + ".part")
        target.parentFile?.mkdirs()
        try {
            store.receiveFile(archivePath(uid, row.kind, row.id), temp)
            check(temp.length() == info.getLong("bytes") && temp.sha() == expected) { "보관 파일을 확인할 수 없어요." }
            check(temp.renameTo(target))
        } finally {
            temp.delete()
        }
        return target
    }

    private fun unpack(file: File): Map<String, ByteArray> {
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(file.inputStream().buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                require(entry.name in setOf("image", "ink") && entry.name !in entries)
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(32768)
                while (true) {
                    val n = zip.read(buffer)
                    if (n < 0) break
                    require(output.size() + n <= 64 * 1024 * 1024)
                    output.write(buffer, 0, n)
                }
                entries[entry.name] = output.toByteArray()
            }
        }
        check(!entries["image"].isNullOrEmptyBytes())
        return entries
    }
    private fun ByteArray?.isNullOrEmptyBytes() = this == null || isEmpty()

    internal suspend fun compare(row: CloudRow, uid: String?): Pair<ByteArray?, ByteArray> {
        val order = row.json().getInt("order")
        val current = db.sheetPageDao().getForSheetOnce(row.song).firstOrNull { it.pageOrder == order }
        return current?.let { files.toFile(it.filePath).takeIf(File::exists)?.readBytes() } to
            unpack(materialize(row, uid)).getValue("image")
    }

    internal suspend fun restore(row: CloudRow, uid: String?) {
        check(dao.row(row.kind, row.id) == row)
        val order = row.json().getInt("order")
        require(order > 0 && db.sheetMusicDao().getById(row.song) != null)
        val pages = db.sheetPageDao()
        val current = pages.getForSheetOnce(row.song).firstOrNull { it.pageOrder == order }
        val ink = files.ink(row.song, order)
        val original = if (ink.isFile) ink.sha() else null
        val content = unpack(materialize(row, uid))
        if (current != null) capture(row.song, order, current.filePath, "복원 직전")
        val next = files.savePages(row.song, listOf(content.getValue("image")), order - 1).single()
        val prior = File(ink.path + ".${newKey()}.old")
        val tmp = File(ink.path + ".${newKey()}.new")
        var swapped = false
        try {
            content["ink"]?.let { tmp.writeBytes(it) }
            db.withTransaction {
                check(pages.getForSheetOnce(row.song).firstOrNull { it.pageOrder == order } == current)
                check((if (ink.isFile) ink.sha() else null) == original) { "필기가 변경됐어요. 다시 시도하세요." }
                if (current != null) pages.update(current.copy(filePath = next))
                else pages.insert(SheetPageEntity(sheetMusicId = row.song, pageOrder = order, filePath = next))
                if (ink.exists()) check(ink.renameTo(prior))
                swapped = true
                if (tmp.exists()) check(tmp.renameTo(ink))
                if (row.json().optBoolean("conflict")) acknowledge(row)
                db.queue(row.song, "${order}쪽 복원")
            }
        } catch (e: Exception) {
            if (swapped) {
                ink.delete()
                if (prior.exists()) check(prior.renameTo(ink))
            }
            files.toFile(next).delete()
            throw e
        } finally {
            tmp.delete()
        }
        prior.delete()
        current?.let { files.toFile(it.filePath).delete() }
    }

    internal suspend fun acknowledge(row: CloudRow) {
        val info = row.json()
        // 이미 동기화한 ZIP은 불변이다. 확인 상태만 전송하도록 로컬에 표시한다.
        if (!row.dirty && info.optString("sha256").isNotBlank()) {
            dao.save(CloudRow("base", "ack.${row.id}", row.song, row.at, info.getString("sha256")))
        }
        dao.save(row.copy(payload = info.put("conflict", false).toString(), dirty = true))
    }
}
