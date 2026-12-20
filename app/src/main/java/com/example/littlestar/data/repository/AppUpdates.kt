package com.example.littlestar.data.repository

import android.content.SharedPreferences
import com.example.littlestar.BuildConfig
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal data class UpdateState(
    val automatic: Boolean,
    val available: String? = null,
    val checking: Boolean = false,
    val checked: Boolean = false,
    val failed: Boolean = false,
)

/** 직접 배포하는 디버그 APK에서 버전 번호만 확인한다. 설치 파일은 사용자가 직접 연다. */
internal class AppUpdates(
    private val prefs: SharedPreferences,
    private val fetch: () -> String = ::fetchVersion,
) {
    private val lock = Mutex()
    private var lastFailure: Long? = null
    private val current = MutableStateFlow(
        UpdateState(
            automatic = prefs.getBoolean("auto", true),
            available = prefs.getString("name", null)?.takeIf { prefs.getInt("code", 0) > BuildConfig.VERSION_CODE },
            checked = prefs.getInt("code", 0) >= BuildConfig.VERSION_CODE,
        )
    )
    val state = current.asStateFlow()

    fun automatic(value: Boolean) {
        prefs.edit().putBoolean("auto", value).apply()
        current.update { it.copy(automatic = value) }
    }

    suspend fun check(manual: Boolean = false) = withContext(Dispatchers.IO) {
        if (!lock.tryLock()) return@withContext
        try {
            val now = System.currentTimeMillis()
            val elapsed = now - prefs.getLong("last", 0L)
            if (!manual) {
                if (!current.value.automatic || elapsed in 0L until 86_400_000L) return@withContext
                if (lastFailure?.let { now - it in 0L until 3_600_000L } == true) return@withContext
            }
            current.update { it.copy(checking = true, failed = false) }
            val version = JSONObject(fetch())
            val code = version.getInt("versionCode")
            val name = version.getString("versionName")
            require(code > 0 && name.matches(Regex("[0-9][a-zA-Z0-9._-]{0,31}")))
            lastFailure = null
            prefs.edit().putLong("last", now).putInt("code", code).putString("name", name).apply()
            current.update {
                it.copy(checked = true, available = name.takeIf { code > BuildConfig.VERSION_CODE })
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            lastFailure = System.currentTimeMillis()
            current.update { it.copy(failed = true) }
        } finally {
            current.update { it.copy(checking = false) }
            lock.unlock()
        }
    }
}

private fun fetchVersion(): String {
    val url = URL("https://raw.githubusercontent.com/KKimC/LittleStar/codex/frontend-refresh/updates/debug.json")
    val request = url.openConnection() as HttpURLConnection
    return try {
        request.connectTimeout = 5000
        request.readTimeout = 5000
        request.instanceFollowRedirects = false
        request.useCaches = false
        check(request.responseCode == HttpURLConnection.HTTP_OK)
        request.inputStream.bufferedReader().use {
            val buffer = CharArray(1025)
            var size = 0
            while (size < buffer.size) {
                val count = it.read(buffer, size, buffer.size - size)
                if (count == -1) break
                size += count
            }
            check(size < buffer.size)
            String(buffer, 0, size)
        }
    } finally {
        request.disconnect()
    }
}
