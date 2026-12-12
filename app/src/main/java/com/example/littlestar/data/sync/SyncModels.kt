package com.example.littlestar.data.sync

/**
 * 동기화 대상 테이블. push/pull 순서(부모 → 자식)를 지키기 위해 선언 순서를 사용한다.
 */
enum class SyncTable(val tableName: String, val collection: String) {
    DIRECTORY("sheet_directory", "directories"),
    SHEET("sheet_music", "sheets"),
    PAGE("sheet_page", "pages"),
    SESSION("practice_session", "sessions"),
    RECORDING("recording", "recordings"),
}

/** 서버에서 읽어온 단일 문서. */
data class RemoteRecord(
    val remoteId: String,
    val updatedAt: Long,
    val deletedAt: Long?,
    val fields: Map<String, Any?>,
)

/**
 * 원격 데이터 경로 버전. 스키마/테스트 데이터를 분리할 때 올린다.
 * Firestore: users/{uid}/{collection}_{SYNC_VERSION}
 * Storage  : users/{uid}/{SYNC_VERSION}/pages|recordings/...
 */
const val SYNC_VERSION = "v3"

/** 동기화 결과 요약. */
data class SyncResult(
    val pushed: Int = 0,
    val pulled: Int = 0,
    val error: String? = null,
) {
    val success: Boolean get() = error == null
}

/** 동기화 전송 계층(현재 Firebase 구현, 테스트 시 대체 가능). */
interface SyncStore {
    fun isConfigured(): Boolean
    fun currentUid(): String?
    /** since 이후 모든 문서를 반환한다. limit은 요청 한 번의 묶음 크기다. */
    suspend fun pull(collection: String, since: Long, limit: Int = 200): List<RemoteRecord>
    suspend fun upsert(collection: String, remoteId: String, fields: Map<String, Any?>)
    suspend fun uploadImage(path: String, file: java.io.File) = uploadBytes(path, file.readBytes())
    suspend fun uploadBytes(path: String, bytes: ByteArray)
    suspend fun downloadBytes(path: String): ByteArray?

    // 큰 백업은 Android에서 스트리밍한다. 테스트 전송 구현은 작은 합성 파일만 사용한다.
    suspend fun sendFile(path: String, file: java.io.File) = uploadBytes(path, file.readBytes())
    suspend fun receiveFile(path: String, file: java.io.File) {
        file.writeBytes(requireNotNull(downloadBytes(path)))
    }
    suspend fun removeFile(path: String): Unit = error("저장소 삭제 기능을 사용할 수 없어요.")
}
