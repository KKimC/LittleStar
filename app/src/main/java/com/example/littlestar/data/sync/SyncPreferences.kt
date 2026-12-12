package com.example.littlestar.data.sync

import android.content.Context

/** 동기화 관련 로컬 설정(자동 동기화 여부, 마지막 동기화 시각). */
class SyncPreferences(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var autoSyncEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_SYNC, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_SYNC, value).apply()

    fun lastSyncAt(): Long? =
        prefs.getLong(KEY_LAST_SYNC, 0L).takeIf { it > 0L }

    fun setLastSyncAt(millis: Long) {
        prefs.edit().putLong(KEY_LAST_SYNC, millis).apply()
    }

    companion object {
        private const val PREFS_NAME = "pianoflow_sync"
        private const val KEY_AUTO_SYNC = "auto_sync"
        private const val KEY_LAST_SYNC = "last_sync_at"
    }
}
