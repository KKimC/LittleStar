package com.example.littlestar.data.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.ExistingWorkPolicy
import com.example.littlestar.PianoFlowApplication
import java.util.concurrent.TimeUnit

/** 백그라운드 증분 동기화 워커. */
class SyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as PianoFlowApplication).container
        if (!container.syncPreferences.autoSyncEnabled) {
            return Result.success()
        }
        if (!container.syncAuth.isSignedIn()) {
            return Result.success()
        }
        val requested = container.syncPreferences.pendingRequest
        val result = container.syncEngine.sync()
        return if (result.success) {
            container.syncPreferences.setLastSyncAt(System.currentTimeMillis())
            // 백그라운드 동기화 직후 프로세스가 종료되어도 연결된 요약 파일을 갱신한다.
            container.coach.refresh(force = false)
            // 실행 중 KEEP으로 합쳐진 변경 요청도 한 번 더 처리한다.
            if (requested != container.syncPreferences.pendingRequest) Result.retry() else Result.success()
        } else {
            Result.retry()
        }
    }
}

/** 기기를 바꾸거나 로그아웃한 뒤에는 이전 예약으로 다른 보관함을 전송하지 않는다. */
class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = (applicationContext as PianoFlowApplication).container
        val uid = app.syncAuth.uid() ?: return Result.success()
        if (inputData.getString("owner") != uid || app.syncPreferences.backupInterval <= 0) return Result.success()
        return try {
            app.cloud.backup(app.backupManager)
            Result.success()
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val NAME = "daily_library_backup"
        fun schedule(context: Context, uid: String?, days: Int) {
            val manager = WorkManager.getInstance(context)
            if (uid == null || days !in setOf(1, 7)) {
                manager.cancelUniqueWork(NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<BackupWorker>(days.toLong(), TimeUnit.DAYS)
                .setInputData(androidx.work.workDataOf("owner" to uid))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED)
                    .setRequiresBatteryNotLow(true).build()).build()
            manager.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}

/** 설정에서 켠 자동 동기화만 예약한다. */
object SyncScheduler {

    private const val PERIODIC_WORK = "firebase_incremental_sync"

    private val constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    fun enablePeriodic(context: Context) {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    fun disablePeriodic(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK)
        WorkManager.getInstance(context).cancelUniqueWork("firebase_sync_soon")
    }

    fun syncSoon(context: Context) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .setInitialDelay(2, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "firebase_sync_soon", ExistingWorkPolicy.KEEP, request,
        )
    }
}
