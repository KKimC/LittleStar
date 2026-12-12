package com.example.littlestar.data.sync

import android.accounts.Account
import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.tasks.await
import org.json.JSONObject
import java.io.FilterInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

internal data class IncomingPdf(val id: String, val name: String, val sha256: String, val size: Long)

internal interface ScoreSource {
    suspend fun list(folder: String): List<IncomingPdf>
    fun download(file: IncomingPdf): InputStream
}

// Firebase ID 토큰은 Drive에서 사용하지 않는다. Drive 토큰도 디스크에 남기지 않는다.
internal suspend fun driveAuthorization(context: Context, email: String) =
    Identity.getAuthorizationClient(context).authorize(
        AuthorizationRequest.builder().setAccount(Account(email, "com.google"))
            .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/drive.readonly"))).build()
    ).await()

internal class DriveScores(private val token: String, private val lessons: Boolean = false) : ScoreSource {
    private val base = "https://www.googleapis.com/drive/v3/files"

    private fun open(uri: Uri): InputStream {
        val connection = URL(uri.toString()).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 12_000
            connection.readTimeout = 25_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Authorization", "Bearer $token")
            check(connection.responseCode == 200)
            return object : FilterInputStream(connection.inputStream) {
                override fun close() {
                    try { super.close() } finally { connection.disconnect() }
                }
            }
        } catch (e: Exception) {
            connection.disconnect()
            throw e
        }
    }

    private fun metadata(uri: Uri) = open(uri).bufferedReader().use { JSONObject(it.readText()) }

    override suspend fun list(folder: String): List<IncomingPdf> {
        require(folder.matches(Regex("[A-Za-z0-9_-]{8,200}")))
        val dir = metadata(base.toUri().buildUpon().appendPath(folder)
            .appendQueryParameter("fields", "mimeType,trashed,ownedByMe").build())
        check(dir.getString("mimeType") == "application/vnd.google-apps.folder" &&
            !dir.getBoolean("trashed") && dir.getBoolean("ownedByMe"))
        val files = mutableListOf<IncomingPdf>()
        var next = ""
        do {
            val query = "'$folder' in parents and 'me' in owners and trashed = false " +
                if (lessons) "and name contains 'LittleStar-Lesson-'"
                else "and mimeType = 'application/pdf' and name contains 'LittleStar - '"
            val uri = base.toUri().buildUpon()
                .appendQueryParameter("q", query)
                .appendQueryParameter("fields", "nextPageToken,files(id,name,sha256Checksum,size)")
                .appendQueryParameter("orderBy", "createdTime desc")
                .appendQueryParameter("pageSize", "100")
            if (next.isNotEmpty()) uri.appendQueryParameter("pageToken", next)
            val page = metadata(uri.build())
            val entries = page.getJSONArray("files")
            for (i in 0 until entries.length()) {
                val item = entries.getJSONObject(i)
                files += IncomingPdf(item.getString("id"), item.getString("name"),
                    item.optString("sha256Checksum"), item.optLong("size"))
            }
            next = page.optString("nextPageToken")
        } while (next.isNotEmpty() && files.size < 1000)
        return files
    }

    override fun download(file: IncomingPdf): InputStream =
        open(base.toUri().buildUpon().appendPath(file.id).appendQueryParameter("alt", "media").build())
}
