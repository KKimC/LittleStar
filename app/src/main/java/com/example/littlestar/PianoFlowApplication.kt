package com.example.littlestar

import android.app.Application
import com.example.littlestar.di.AppContainer

/**
 * 앱 전역 상태(의존성 컨테이너)를 보관한다.
 * 프로세스 시작 시 한 번만 실행되므로, 여기서 RUNNING 세션 복구도 처리한다.
 */
class PianoFlowApplication : Application() {

    lateinit var container: AppContainer
        @androidx.annotation.VisibleForTesting
        internal set

    override fun onCreate() {
        super.onCreate()
        val uid = com.example.littlestar.data.sync.SyncAuth(this).uid()
        val data = kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            com.example.littlestar.data.storage.LibraryContext.select(this@PianoFlowApplication, uid)
        }
        container = AppContainer(this, com.example.littlestar.data.local.PianoFlowDatabase.getInstance(data),
            userData = data)
        if (uid != null && container.syncPreferences.autoSyncEnabled) container.syncSoonIfEnabled()
        container.scheduleBackup()
        container.recoverRunningSessions()
        container.scheduleSyncIfEnabled()
    }
}
