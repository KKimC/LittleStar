package com.example.littlestar.di

import android.content.Context
import com.example.littlestar.data.local.PianoFlowDatabase
import com.example.littlestar.data.repository.RoomPracticeRepository
import com.example.littlestar.data.repository.RoomRecordingRepository
import com.example.littlestar.data.repository.RoomSheetRepository
import com.example.littlestar.data.repository.SharedPrefsSettingsRepository
import com.example.littlestar.data.repository.StudyRepository
import com.example.littlestar.data.audio.MetronomePlayer
import com.example.littlestar.data.storage.BackupManager
import com.example.littlestar.data.storage.CoachFile
import com.example.littlestar.data.storage.HanonImporter
import com.example.littlestar.data.storage.InkStorage
import com.example.littlestar.data.storage.RecordingFileStorage
import com.example.littlestar.data.storage.SheetFileStorage
import com.example.littlestar.data.sync.FirebaseSyncStore
import com.example.littlestar.data.sync.SyncAuth
import com.example.littlestar.data.sync.DeviceProfile
import com.example.littlestar.data.sync.LiveSync
import com.example.littlestar.data.sync.SyncEngine
import com.example.littlestar.data.sync.SyncPreferences
import com.example.littlestar.data.sync.SyncScheduler
import com.example.littlestar.feature.metronome.MetronomeController
import com.example.littlestar.domain.repository.PracticeRepository
import com.example.littlestar.domain.repository.RecordingRepository
import com.example.littlestar.domain.repository.SettingsRepository
import com.example.littlestar.domain.repository.SheetRepository
import com.example.littlestar.domain.usecase.AppendSheetPagesUseCase
import com.example.littlestar.domain.usecase.DeleteDirectoryUseCase
import com.example.littlestar.domain.usecase.DeleteSheetUseCase
import com.example.littlestar.domain.usecase.GetDashboardStatsUseCase
import com.example.littlestar.domain.usecase.GetSheetDetailUseCase
import com.example.littlestar.domain.usecase.GetSheetsUseCase
import com.example.littlestar.domain.usecase.ReplaceSheetPagesUseCase
import com.example.littlestar.domain.usecase.SaveScannedSheetUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 수동 의존성 주입 컨테이너.
 * 앱 전체에서 공유되는 인스턴스(DB/리포지토리/유스케이스)를 생성/제공한다.
 */
class AppContainer(
    context: Context,
    private val database: PianoFlowDatabase = PianoFlowDatabase.getInstance(context.applicationContext),
    firebase: com.google.firebase.FirebaseApp? = null,
    private val userData: Context = context.applicationContext,
) {
    private val appContext = context.applicationContext

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    internal val diagnosticStore = com.example.littlestar.data.storage.DiagnosticStore(userData.noBackupFilesDir, scope)
    internal val diagnostics = diagnosticStore.log
    val practicePrefs = userData.getSharedPreferences("practice_tools", Context.MODE_PRIVATE)
    fun scheduleBackup() = com.example.littlestar.data.sync.BackupWorker.schedule(
        appContext, syncAuth.uid(), syncPreferences.backupInterval)
    val sheetRepository: SheetRepository =
        RoomSheetRepository(database.sheetDirectoryDao(), database.sheetMusicDao(), database.sheetPageDao(), diagnostics, ::recordChange)
    val practiceRepository: PracticeRepository =
        RoomPracticeRepository(database.practiceSessionDao(), { id -> study.deleteSession(id) }, ::recordChange)
    val recordingRepository: RecordingRepository =
        RoomRecordingRepository(database.recordingDao(), diagnostics, ::recordChange)
    val study: StudyRepository = StudyRepository(
        database, sheetRepository, practiceRepository, SharedPrefsSettingsRepository.initialGoal(userData), diagnostics, ::syncSoonIfEnabled,
    )
    internal val lake by lazy { com.example.littlestar.data.repository.LakeRepository(
        appContext.assets, practicePrefs, study, scope) }
    val settingsRepository: SettingsRepository = SharedPrefsSettingsRepository(userData, study)
    val scorePdf = com.example.littlestar.data.storage.ScorePdf(appContext, diagnostics)
    val sheetFileStorage = SheetFileStorage(userData)
    val inkStorage = InkStorage(userData)
    val recordingFileStorage = RecordingFileStorage(userData)
    val backupManager = BackupManager(userData, source = database.takeUnless { userData === appContext })
    val hanonImporter = HanonImporter(userData, database, sheetFileStorage, sheetRepository)

    // Firebase 증분 동기화
    val syncPreferences = SyncPreferences(userData)
    val syncAuth = SyncAuth(appContext, firebase)
    internal val scoreInbox = com.example.littlestar.data.storage.ScoreInbox(
        database, sheetFileStorage, scorePdf, ::syncSoonIfEnabled)
    val coach = CoachFile(userData, study.state, scope, syncAuth::uid)
    private val firebaseSyncStore = FirebaseSyncStore(appContext, firebase)
    val syncEngine = SyncEngine(database, sheetFileStorage, recordingFileStorage, firebaseSyncStore,
        DeviceProfile(syncPreferences.deviceId, android.os.Build.MODEL, settingsRepository::setLastPage), diagnostics)
    val cloud = syncEngine.cloud
    private val lessonOwner = syncAuth.uid()
    internal val lessonInbox = com.example.littlestar.data.storage.LessonInbox(
        userData, database, study, sheetFileStorage, scorePdf, cloud,
        { lessonOwner == syncAuth.uid() && !practicePrefs.contains("lesson_draft") }, ::syncSoonIfEnabled,
    )
    internal val dots = com.example.littlestar.data.sync.DotsImport(userData, syncAuth, scoreInbox, lessonInbox, diagnostics)
    val live = LiveSync(appContext, scope, firebaseSyncStore, syncPreferences, ::syncSoonIfEnabled)

    private suspend fun recordChange(id: Long, label: String) {
        cloud.queue(id, label)
        syncSoonIfEnabled()
    }

    fun markChanged(id: Long, label: String) {
        scope.launch {
            cloud.queue(id, label)
            syncSoonIfEnabled()
        }
    }

    fun rememberPage(id: Long, page: Int) {
        settingsRepository.setLastPage(id, page)
        val at = System.currentTimeMillis()
        scope.launch {
            cloud.position(id, page, at)
            syncSoonIfEnabled()
        }
    }

    val getSheetsUseCase = GetSheetsUseCase(sheetRepository, practiceRepository, settingsRepository, study.plans)
    val getDashboardStatsUseCase = GetDashboardStatsUseCase(sheetRepository, practiceRepository, settingsRepository)
    val getSheetDetailUseCase = GetSheetDetailUseCase(sheetRepository, practiceRepository)
    val saveScannedSheetUseCase = SaveScannedSheetUseCase(sheetRepository, sheetFileStorage)
    val replaceSheetPagesUseCase = ReplaceSheetPagesUseCase(sheetRepository, sheetFileStorage, cloud.history)
    val appendSheetPagesUseCase = AppendSheetPagesUseCase(sheetRepository, sheetFileStorage)
    val deleteSheetUseCase = DeleteSheetUseCase(sheetRepository, sheetFileStorage, recordingFileStorage)
    val deleteDirectoryUseCase = DeleteDirectoryUseCase(sheetRepository, sheetFileStorage, recordingFileStorage)

    val appScope: CoroutineScope get() = scope

    /**
     * 휴대폰 모드에서 홈/곡 화면이 함께 사용하는 전역 메트로놈.
     * 화면을 이동해도 재생 상태와 BPM이 유지된다.
     */
    val metronomeController = MetronomeController(scope, MetronomePlayer(), diagnostics)

    /** 앱 시작 시 이전 프로세스에서 남은 RUNNING 세션을 INTERRUPTED로 정리한다. */
    fun recoverRunningSessions() {
        scope.launch { practiceRepository.interruptRunningSessions() }
    }

    fun syncSoonIfEnabled() {
        if (syncPreferences.autoSyncEnabled && syncAuth.isSignedIn()) {
            syncPreferences.pendingRequest = java.util.UUID.randomUUID().toString()
            SyncScheduler.syncSoon(appContext)
        }
    }

    /** 자동 동기화가 켜져 있고 로그인되어 있으면 주기 동기화를 예약한다. */
    fun scheduleSyncIfEnabled() {
        if (syncPreferences.autoSyncEnabled && syncAuth.isSignedIn()) {
            SyncScheduler.enablePeriodic(appContext)
        }
    }
}
