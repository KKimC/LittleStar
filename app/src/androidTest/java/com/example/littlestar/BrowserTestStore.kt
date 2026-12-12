package com.example.littlestar

import android.util.Base64
import com.example.littlestar.data.sync.RemoteRecord
import com.example.littlestar.data.sync.SyncStore
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Socket

/**
 * 테스트 APK 전용 전송 구현. adb reverse로 연결한 PC의 Firebase 웹 SDK에 합성 데이터만
 * 전달한다. 이 APK는 Google 로그인 정보나 실제 UID를 받지 않는다.
 */
internal class BrowserTestStore(private val run: String) : SyncStore {
    init { require(run.matches(Regex("[a-f0-9]{32}"))) }
    override fun currentUid() = "test"
    override fun isConfigured() = true

    private fun call(op: String, vararg args: Pair<String, Any?>): JSONObject {
        val request = JSONObject(mapOf("op" to op, "run" to run) + args)
        return Socket().use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", 18261), 5000)
            socket.soTimeout = 60000
            socket.getOutputStream().write((request.toString() + "\n").toByteArray())
            val reply = JSONObject(requireNotNull(socket.getInputStream().bufferedReader().readLine()))
            check(reply.optBoolean("ok")) { "Firebase $op ${reply.optString("error")}" }
            reply
        }
    }

    private fun decode(value: Any?): Any? = when (value) {
        null, JSONObject.NULL -> null
        is JSONArray -> List(value.length()) { decode(value.get(it)) }
        is JSONObject -> fields(value)
        else -> value
    }
    private fun fields(value: JSONObject): Map<String, Any?> =
        value.keys().asSequence().associateWith { decode(value.get(it)) }

    override suspend fun pull(collection: String, since: Long, limit: Int): List<RemoteRecord> {
        val rows = call("pull", "collection" to collection, "since" to since).getJSONArray("rows")
        return List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            val data = fields(row.getJSONObject("fields"))
            RemoteRecord(row.getString("id"), (data.getValue("updatedAt") as Number).toLong(),
                (data["deletedAt"] as? Number)?.toLong(), data)
        }
    }

    override suspend fun upsert(collection: String, remoteId: String, fields: Map<String, Any?>) {
        call("put", "collection" to collection, "id" to remoteId, "fields" to fields)
    }

    override suspend fun uploadBytes(path: String, bytes: ByteArray) {
        call("upload", "path" to path, "content" to Base64.encodeToString(bytes, Base64.NO_WRAP))
    }

    override suspend fun removeFile(path: String) {
        call("remove", "path" to path)
    }

    override suspend fun downloadBytes(path: String): ByteArray =
        Base64.decode(call("download", "path" to path).getString("content"), Base64.NO_WRAP)
}
