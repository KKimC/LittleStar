package com.example.littlestar.data.sync

import android.content.Context
import android.net.Uri
import com.google.firebase.storage.StorageException
import java.io.File
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.google.firebase.storage.FirebaseStorage
import kotlinx.coroutines.tasks.await

/**
 * Firestore + Storage 기반 동기화 전송 구현.
 * Firebase 설정(google-services.json)이 없으면 [isConfigured]가 false가 되어 동기화를 건너뛴다.
 *
 * Firestore 문서는 users/{uid}/{collection}_{version}/{remoteId} 아래에 둔다.
 * 이미지, 녹음, 필기 파일의 실제 저장 위치는 각 문서의 storagePath를 따른다.
 */
class FirebaseSyncStore(
    private val context: Context,
    private val firebaseApp: FirebaseApp? = null,
) : SyncStore {

    private val sinceByCollection = mutableMapOf<String, Long>()
    private val observed = mutableMapOf<String, Long>()
    private val floor = mutableMapOf<String, Long>()
    private var bound: String? = null

    /** 동기화 도중 계정이 바뀌어도 다른 사용자의 경로에 쓰지 않는다. */
    internal fun bind(uid: String) {
        if (bound != uid) {
            sinceByCollection.clear()
            observed.clear()
            floor.clear()
            bound = uid
        }
    }
    private fun owner(): String = requireNotNull(currentUid()).also {
        check(bound == null || bound == it) { "동기화 계정이 변경됐어요." }
    }
    private fun checked(path: String): String {
        require(path.startsWith("users/${owner()}/") && ".." !in path)
        return path
    }

    /** 기기별 변경 번호만 구독한다. 접속 시간 갱신은 상대방의 동기화를 재호출하지 않는다. */
    fun listen(device: String, change: () -> Unit, failed: () -> Unit): () -> Unit {
        val uid = currentUid() ?: return {}
        val seen = mutableMapOf<String, String>()
        val listener = firestore().collection(USERS).document(uid).collection("devices_$SYNC_VERSION")
            .addSnapshotListener(com.google.firebase.firestore.MetadataChanges.INCLUDE) { data, error ->
                if (error != null) failed()
                if (data != null && currentUid() == uid && !data.metadata.isFromCache) {
                    var changed = false
                    for (doc in data.documents) {
                        if (doc.id == device) continue
                        val signal = doc.getString("signal") ?: continue
                        if (signal.isNotEmpty() && seen.put(doc.id, signal) != signal) changed = true
                    }
                    if (changed) change()
                }
            }
        return { listener.remove() }
    }

    private fun app(): FirebaseApp? = firebaseApp ?: FirebaseApp.getApps(context)
        .firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME }

    override fun isConfigured(): Boolean = app() != null

    override fun currentUid(): String? {
        val firebaseApp = app() ?: return null
        return runCatching { FirebaseAuth.getInstance(firebaseApp).currentUser?.uid }.getOrNull()
    }

    private fun firestore(): FirebaseFirestore {
        val firebaseApp = requireNotNull(app()) { "Firebase가 초기화되지 않았습니다." }
        return FirebaseFirestore.getInstance(firebaseApp)
    }

    private fun storage(): FirebaseStorage {
        val firebaseApp = requireNotNull(app()) { "Firebase가 초기화되지 않았습니다." }
        return FirebaseStorage.getInstance(firebaseApp)
    }

    override suspend fun pull(collection: String, since: Long, limit: Int): List<RemoteRecord> {
        val uid = owner()
        val query = firestore()
            .collection(USERS).document(uid)
            .collection("${collection}_$SYNC_VERSION")
            .whereGreaterThan("updatedAt", since)
            .orderBy("updatedAt")
            .limit(limit.toLong())
        // 한 번의 업로드로 200개 이상이 같은 시각을 가질 수 있다. 문서 위치까지 이어 읽는다.
        val records = mutableListOf<RemoteRecord>()
        var batch = query.get(Source.SERVER).await()
        while (true) {
            val docs = batch.documents
            for (doc in docs) {
                val data = doc.data ?: continue
                records += RemoteRecord(
                    remoteId = doc.id,
                    updatedAt = (data["updatedAt"] as Number).toLong(),
                    deletedAt = (data["deletedAt"] as? Number)?.toLong(),
                    fields = data,
                )
            }
            if (docs.size < limit) {
                floor[collection] = maxOf(since, records.lastOrNull()?.updatedAt ?: 0L)
                sinceByCollection[collection] = since
                for (row in records) observed["$collection/${row.remoteId}"] = row.updatedAt
                return records
            }
            batch = query.startAfter(docs.last()).get(Source.SERVER).await()
        }
    }

    override suspend fun upsert(collection: String, remoteId: String, fields: Map<String, Any?>) {
        val uid = owner()
        val fs = firestore()
        val doc = fs.collection(USERS).document(uid)
            .collection("${collection}_$SYNC_VERSION").document(remoteId)
        val clock = fs.collection(USERS).document(uid).collection("syncClock_$SYNC_VERSION").document(collection)
        // 기존 v3 자료의 최대 커서부터 시작한다. pull 없이 실행되는 백업도 같은 순서를 쓴다.
        val lower = floor[collection] ?: doc.parent.orderBy("updatedAt",
            com.google.firebase.firestore.Query.Direction.DESCENDING).limit(1).get(Source.SERVER)
            .await().documents.firstOrNull()?.getLong("updatedAt") ?: 0L
        val key = "$collection/$remoteId"
        val seen = maxOf(observed[key] ?: 0L, sinceByCollection[collection] ?: 0L)
        val stamp = fs.runTransaction { tx ->
            val current = tx.get(doc)
            val prior = current.getLong("updatedAt") ?: 0L
            if (collection == SyncTable.SESSION.collection && fields["deletedAt"] == null) {
                check(current.getLong("deletedAt") == null) { "삭제된 연습 기록이에요. 변경 사항을 다시 확인합니다." }
            }
            if (collection !in setOf("devices", "backups", "pageVersions", "conflicts", "practicePosition", "lessons")) {
                check(prior <= seen) { "상대 기기의 새 변경이 있어 다시 확인합니다." }
            }
            // 문서와 컬렉션 순번을 함께 커밋한다. 기기 시계가 느려도 마지막 커서 뒤에 도착한다.
            val next = Math.addExact(maxOf(tx.get(clock).getLong("sequence") ?: 0L, prior, lower), 1L)
            tx.set(clock, mapOf("sequence" to next))
            tx.set(doc, fields + mapOf("updatedAt" to next,
                "serverAt" to com.google.firebase.firestore.FieldValue.serverTimestamp()), SetOptions.merge())
            next
        }.await()
        observed[key] = stamp
        floor[collection] = stamp
    }

    override suspend fun uploadImage(path: String, file: File) {
        val ref = storage().reference.child(checked(path))
        try {
            if (ref.metadata.await().sizeBytes == file.length()) return
        } catch (e: StorageException) {
            if (e.errorCode != StorageException.ERROR_OBJECT_NOT_FOUND) throw e
        }
        ref.putFile(Uri.fromFile(file)).await()
    }

    override suspend fun uploadBytes(path: String, bytes: ByteArray) {
        storage().reference.child(checked(path)).putBytes(bytes).await()
    }

    override suspend fun downloadBytes(path: String): ByteArray? {
        return storage().reference.child(checked(path)).getBytes(MAX_DOWNLOAD_BYTES).await()
    }

    override suspend fun sendFile(path: String, file: File) {
        storage().reference.child(checked(path)).putFile(Uri.fromFile(file)).await()
    }

    override suspend fun receiveFile(path: String, file: File) {
        storage().reference.child(checked(path)).getFile(file).await()
    }

    override suspend fun removeFile(path: String) {
        try {
            storage().reference.child(checked(path)).delete().await()
        } catch (e: StorageException) {
            if (e.errorCode != StorageException.ERROR_OBJECT_NOT_FOUND) throw e
        }
    }

    companion object {
        private const val USERS = "users"
        private const val MAX_DOWNLOAD_BYTES = 100L * 1024 * 1024
    }
}
