package com.example.littlestar.data.sync

import com.example.littlestar.data.local.dao.SyncDao
import com.example.littlestar.data.local.entity.CloudRow
import java.io.File

/** 곡 단위 대기열과 파일별 전송 확인표. 전체 재검사는 캐시를 사용하지 않는다. */
internal class TransferQueue(
    private val dao: SyncDao,
    private val pending: Set<Long>,
    private val full: Boolean,
) {
    private var receipts: Map<String, CloudRow>? = null
    private val uploaded = mutableSetOf<String>()

    suspend fun sendImage(store: SyncStore, path: String, file: File) {
        if (uploaded.add(path)) store.uploadImage(path, file)
    }

    suspend fun digest(kind: String, id: Long, song: Long, file: File): String {
        val key = "file.$kind.$id"
        fun signature() = "${file.name}|${file.length()}|${file.lastModified()}"
        val stamp = signature()
        val index = receipts ?: dao.receipts().associateBy { it.id }.also { receipts = it }
        val cached = index[key]
        if (!full && song !in pending && cached?.song == song && cached.payload.substringBeforeLast('|') == stamp) {
            return cached.payload.substringAfterLast('|')
        }
        val result = file.sha()
        check(stamp == signature()) { "파일이 변경되어 다시 확인합니다." }
        if (cached?.payload != "$stamp|$result") dao.save(CloudRow("base", key, song, now(), "$stamp|$result"))
        return result
    }
}
