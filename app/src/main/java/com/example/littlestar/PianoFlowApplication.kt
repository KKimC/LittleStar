package com.example.littlestar

import android.app.Application
import kotlinx.coroutines.launch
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
        // PDF 렌더러의 격리 프로세스에서는 보관함, Firebase와 백그라운드 작업을 초기화하지 않는다.
        if (android.os.Process.myUid() != applicationInfo.uid ||
            (android.os.Build.VERSION.SDK_INT >= 28 && getProcessName() != packageName)) return
        val uid = com.example.littlestar.data.sync.SyncAuth(this).uid()
        val data = kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            com.example.littlestar.data.storage.LibraryContext.select(this@PianoFlowApplication, uid)
        }
        container = AppContainer(this, com.example.littlestar.data.local.PianoFlowDatabase.getInstance(data),
            userData = data)
        container.diagnosticStore.installCrashHandler()
        container.diagnostics.event(com.example.littlestar.core.util.AppDiagnostics.Event.LAUNCH)
        if (uid != null && container.syncPreferences.autoSyncEnabled) container.syncSoonIfEnabled()
        container.appScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            // 일시적인 작업 관리자 오류로 정리하지 못하면 다음 실행에서 재시도한다.
            runCatching { com.example.littlestar.data.storage.RetiredIntegrationCleanup.run(this@PianoFlowApplication) }
        }
        container.scheduleBackup()
        container.recoverRunningSessions()
        container.scheduleSyncIfEnabled()
    }
}
