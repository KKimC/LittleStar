package com.example.littlestar

import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.littlestar.data.local.PianoFlowDatabase
import com.example.littlestar.data.local.entity.SheetPageEntity
import com.example.littlestar.data.sync.*
import com.example.littlestar.di.AppContainer
import com.example.littlestar.domain.model.*
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.storage.FirebaseStorage
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.tasks.await
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 전용 AVD의 실제 Activity, WorkManager 및 구독을 로컬 전용 계정으로 실행한다. */
@RunWith(AndroidJUnit4::class)
class LiveCloudJourneyTest {
    @get:Rule val ui = createEmptyComposeRule()

    private fun find(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        ui.waitUntil(16000) { ui.onAllNodes(matcher).fetchSemanticsNodes().size == 1 }
        return ui.onNode(matcher)
    }

    private fun click(label: String) {
        val node = find(hasText(label) and hasClickAction() and isEnabled())
        node.performScrollTo()
        node.performClick()
    }

    @Test fun liveChangesAndBackupControls() {
        val mode = InstrumentationRegistry.getArguments().getString("cloudMode")
        assumeTrue(mode == "PHONE" || mode == "TABLET")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as PianoFlowApplication
        val original = app.container
        check(!original.syncAuth.isSignedIn())
        val key = UUID.randomUUID().toString()
        val dbName = "cloud-$key.db"
        val db = Room.databaseBuilder(app, PianoFlowDatabase::class.java, dbName).build()
        val root = File(app.cacheDir, key).apply { mkdirs() }
        val config = object : ContextWrapper(app) {
            override fun getFilesDir() = root
            override fun getExternalFilesDir(type: String?) = root
            override fun getDatabasePath(name: String) = app.getDatabasePath(dbName)
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                app.getSharedPreferences("$key-$name", mode)
        }
        val fb = FirebaseApp.initializeApp(app, FirebaseOptions.Builder()
            .setProjectId("demo-littlestar").setApplicationId("1:123456789:android:0000000000000000")
            .setApiKey("local-only").setStorageBucket("demo-littlestar.appspot.com").build(), key)
        val auth = FirebaseAuth.getInstance(fb).apply { useEmulator("127.0.0.1", 19099) }
        FirebaseFirestore.getInstance(fb).useEmulator("127.0.0.1", 18080)
        FirebaseStorage.getInstance(fb).useEmulator("127.0.0.1", 19199)
        val isolated = AppContainer(app, db, fb, config)
        val store = FirebaseSyncStore(app, fb)
        try {
            val id = runBlocking {
                auth.signInAnonymously().await()
                isolated.settingsRepository.setAppMode(AppMode.valueOf(requireNotNull(mode)))
                isolated.syncPreferences.autoSyncEnabled = false
                val dir = isolated.sheetRepository.insertDirectory("연습")
                val song = isolated.sheetRepository.insertSheet(SheetMusic(0, "Sonatina", null, dir, null, null, 1L, 1L))
                isolated.study.change(song) { it.copy(stage = Stage.WORK, bpm = 75, section = "A") }
                isolated.cloud.position(song, 0)
                isolated.syncPreferences.autoSyncEnabled = true
                song
            }
            app.container = isolated
            ActivityScenario.launch(MainActivity::class.java).use {
                runBlocking {
                    withTimeout(30000) {
                        while (db.syncDao().rows("status").isEmpty()) delay(200)
                    }
                    // 독립된 작성 경로로 상대 기기의 변경과 알림을 보낸다. 수동 sync 호출은 하지 않는다.
                    val prior = store.pull("plans", 0).single()
                    val at = System.currentTimeMillis() + 1
                    store.upsert("plans", prior.remoteId, prior.fields + mapOf("section" to "B", "bpm" to 91,
                        "revision" to at, "updatedAt" to at))
                    store.upsert("devices", key, mapOf("signal" to key, "at" to at, "updatedAt" to at,
                        "payload" to """{"name":"QA peer","signal":"$key"}"""))
                    withTimeout(30000) {
                        while (isolated.study.get(id).bpm != 91 || isolated.cloud.running.value) delay(200)
                    }
                }
                find(hasText("이어보기 · Sonatina")).assertExists()
                find(hasText("91 BPM", substring = true)).assertExists()
                find(hasContentDescription("설정") and hasClickAction()).performClick()
                click("계정 및 동기화")
                find(hasText("지금 동기화")).assertExists()
                find(hasText("자동 동기화")).assertExists()
                val automatic = find(hasContentDescription("자동 동기화 전환"))
                automatic.assertIsOn().performClick()
                ui.waitUntil(5000) { !isolated.syncPreferences.autoSyncEnabled }
                runBlocking {
                    val files = isolated.sheetFileStorage
                    val path = files.savePages(id, listOf("original".toByteArray())).single()
                    db.sheetPageDao().insert(SheetPageEntity(sheetMusicId = id, pageOrder = 1, filePath = path))
                    repeat(2) { isolated.cloud.history.capture(id, 1, path, PHOTO_CONFLICT, true) }
                    files.toFile(path).writeText("current")
                }
                click("지금 동기화")
                find(hasText("동기화 완료 (올림", substring = true))
                click("변경 확인")
                click("사진 2건 현재 유지")
                find(hasText("2건 유지") and hasAnyAncestor(isDialog()) and hasClickAction()).performClick()
                find(hasText("사진 2건의 현재 악보와 필기를 유지했어요."))
                click("지금 동기화")
                runBlocking {
                    withTimeout(30000) {
                        while (db.syncDao().pending("pageVersions").isNotEmpty() || isolated.cloud.running.value) delay(200)
                    }
                    val remote = store.pull("pageVersions", 0)
                    check(remote.size == 2 && remote.none {
                        org.json.JSONObject(it.fields["payload"] as String).getBoolean("conflict")
                    })
                    val page = db.sheetPageDao().getForSheetOnce(id).single()
                    check(isolated.sheetFileStorage.toFile(page.filePath).readText() == "current")
                }
                automatic.assertIsOff().performClick()
                ui.waitUntil(5000) { isolated.syncPreferences.autoSyncEnabled }
                ui.onNodeWithText("전체 다시 동기화").assertDoesNotExist()
                click("고급 설정")
                find(hasText("전체 다시 동기화")).assertExists()
                click("고급 설정 접기")
                click("연결 기기")
                find(hasText("QA peer")).assertExists()
                if (mode == "PHONE") find(hasContentDescription("뒤로가기")).performClick()
                click("데이터 관리")
                click("지금 백업")
                find(hasText("백업이 완료되었습니다."))
                check(isolated.backupManager.lastBackupTimeMillis() != null)
                click("클라우드 백업")
                click("클라우드에 백업")
                find(hasText("백업") and hasAnyAncestor(isDialog()) and hasClickAction()).performClick()
                find(hasText("클라우드 백업을 저장했어요.")).assertExists()
                click("매주")
                runBlocking {
                    withTimeout(30000) {
                        while (db.syncDao().rows("backups").size < 2) delay(200)
                    }
                }
                click("끄기")
                check(isolated.syncPreferences.backupInterval == 0)
                click("저장 공간")
                click("30일")
                check(isolated.syncPreferences.retention == 30)
                find(hasText("클라우드 보관 파일", substring = true)).assertExists()
            }
        } finally {
            isolated.syncPreferences.autoSyncEnabled = false
            isolated.syncPreferences.backupInterval = 0
            isolated.scheduleBackup()
            SyncScheduler.disablePeriodic(app)
            isolated.appScope.cancel()
            app.container = original
            auth.signOut()
            fb.delete()
            db.close()
            app.deleteDatabase(dbName)
            File(app.cacheDir, "$dbName.lck").delete()
            root.deleteRecursively()
            for (name in listOf("pianoflow_settings", "pianoflow_sync", "practice_tools", "app_updates")) app.deleteSharedPreferences("$key-$name")
        }
    }
}
