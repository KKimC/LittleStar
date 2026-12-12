package com.example.littlestar.data.storage

import android.content.Context
import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.security.MessageDigest

/** 최초 연결한 계정은 기존 파일을 그대로 사용한다. 다른 계정과 로그아웃 상태는 각각 별도 경로다. */
internal class LibraryContext(base: Context, private val key: String) : ContextWrapper(base) {
    private fun File.partition() = resolve("accounts/$key").apply { mkdirs() }
    override fun getFilesDir() = super.getFilesDir().partition()
    override fun getNoBackupFilesDir() = super.getNoBackupFilesDir().partition()
    override fun getCacheDir() = super.getCacheDir().partition()
    override fun getExternalFilesDir(type: String?) = super.getExternalFilesDir(type)?.partition()
    override fun getDatabasePath(name: String): File =
        requireNotNull(super.getDatabasePath(name).parentFile).partition().resolve(name)
    override fun getSharedPreferences(name: String, mode: Int) =
        super.getSharedPreferences("${key}_$name", mode)

    companion object {
        private fun hash(uid: String) = MessageDigest.getInstance("SHA-256").digest(uid.toByteArray())
            .joinToString("") { "%02x".format(it) }

        @android.annotation.SuppressLint("UseKtx") // 기본 보관함 연결은 디스크 기록의 성공 여부까지 확인한다.
        fun select(context: Context, uid: String?): Context {
            val prefs = context.getSharedPreferences("library_index", Context.MODE_PRIVATE)
            val owner = prefs.getString("primary", null) ?: run {
                val db = context.getDatabasePath("pianoflow.db")
                val legacy = if (!db.exists()) null else runCatching {
                    SQLiteDatabase.openDatabase(db.path, null, SQLiteDatabase.OPEN_READONLY).use { source ->
                        source.rawQuery("SELECT name FROM sqlite_master WHERE name='sync_state'", null).use {
                            if (!it.moveToFirst()) return@runCatching null
                        }
                        source.rawQuery("SELECT key FROM sync_state WHERE key LIKE 'owner.%' LIMIT 1", null).use {
                            if (it.moveToFirst()) it.getString(0).removePrefix("owner.") else null
                        }
                    }
                }.getOrElse { return LibraryContext(context, uid?.let(::hash) ?: "guest") }
                hash(legacy ?: uid ?: return context).also {
                    check(prefs.edit().putString("primary", it).commit())
                }
            }
            val key = uid?.let(::hash) ?: "guest"
            return if (key == owner) context else LibraryContext(context, key)
        }
    }
}
