package com.example.littlestar

import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.littlestar.data.local.PianoFlowDatabase
import com.example.littlestar.data.local.entity.SheetPageEntity
import com.example.littlestar.data.sync.PHOTO_CONFLICT
import com.example.littlestar.data.sync.ink
import com.example.littlestar.data.sync.isPhotoConflict
import com.example.littlestar.di.AppContainer
import com.example.littlestar.domain.model.AppMode
import com.example.littlestar.domain.model.SheetMusic
import java.io.File
import java.util.UUID
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BulkConflictTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val args = InstrumentationRegistry.getArguments()

    private fun find(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        ui.waitUntil(15000) { ui.onAllNodes(matcher).fetchSemanticsNodes().size == 1 }
        return ui.onNode(matcher)
    }

    private fun tap(label: String, dialog: Boolean = false) {
        val button = find(hasText(label) and hasClickAction() and isEnabled())
        if (!dialog) button.performScrollTo()
        button.performTouchInput { click() }
    }

    @Test fun cancelAndKeepEveryPhotoAcrossTheDisplayLimit() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as PianoFlowApplication
        val original = app.container
        check(!original.syncAuth.isSignedIn())
        val db = Room.inMemoryDatabaseBuilder(app, PianoFlowDatabase::class.java).build()
        val key = UUID.randomUUID().toString()
        val root = File(app.cacheDir, key).apply { mkdirs() }
        val config = object : ContextWrapper(app) {
            override fun getFilesDir() = root
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                app.getSharedPreferences("$key-$name", mode)
        }
        val isolated = AppContainer(app, db, userData = config)
        val files = isolated.sheetFileStorage
        try {
            runBlocking {
                isolated.syncPreferences.autoSyncEnabled = false
                isolated.settingsRepository.setAppMode(AppMode.valueOf(args.getString("settingsMode") ?: "PHONE"))
                val dir = isolated.sheetRepository.insertDirectory("연습")
                repeat(56) { n ->
                    val song = isolated.sheetRepository.insertSheet(
                        SheetMusic(0, "하농 ${n + 1}번", null, dir, null, null, 1L, 1L)
                    )
                    val path = files.savePages(song, listOf("music".toByteArray())).single()
                    db.sheetPageDao().insert(SheetPageEntity(sheetMusicId = song, pageOrder = 1, filePath = path))
                    if (n == 0) files.ink(song, 1).writeText("pencil")
                    repeat(if (n < 50) 2 else 1) {
                        isolated.cloud.history.capture(song, 1, path, PHOTO_CONFLICT, true)
                    }
                }
            }
            if (BuildConfig.APK_FOLDER.isNotEmpty()) {
                // 홈 안내는 외부 네트워크에 의존하지 않고 캐시한 새 버전으로 확인한다.
                config.getSharedPreferences("app_updates", 0).edit()
                    .putLong("last", System.currentTimeMillis()).putInt("code", BuildConfig.VERSION_CODE + 1)
                    .putString("name", "9.9.9").apply()
            }
            app.container = isolated
            ActivityScenario.launch(MainActivity::class.java).use {
                if (BuildConfig.APK_FOLDER.isNotEmpty()) {
                    find(hasText("새 버전 9.9.9"))
                    find(hasText("다운로드 폴더 열기") and hasClickAction())
                }
                find(hasContentDescription("설정") and hasClickAction()).performClick()
                tap("계정 및 동기화")
                find(hasText("확인할 변경 106건"))
                tap("변경 확인")
                tap("사진 106건 현재 유지")
                find(hasText("56곡 · 56쪽 · 사진 106건", substring = true))
                find(hasText("필기 포함 2건", substring = true))
                if (args.getString("captureScore") == "true") {
                    val bitmap = ui.onNode(isDialog()).captureToImage().asAndroidBitmap()
                    File(app.cacheDir, "keep-photos.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
                tap("취소", dialog = true)
                check(runBlocking { db.syncDao().rows("pageVersions").count { it.isPhotoConflict() } } == 106)
                tap("사진 106건 현재 유지")
                tap("106건 유지", dialog = true)
                find(hasText("사진 106건의 현재 악보와 필기를 유지했어요."))
                ui.waitUntil(10000) { ui.onAllNodesWithText("확인할 변경 106건").fetchSemanticsNodes().isEmpty() }
                runBlocking {
                    val versions = db.syncDao().rows("pageVersions")
                    check(versions.size == 106 && versions.none { it.isPhotoConflict() })
                    check(versions.all { isolated.cloud.history.archive(it.id).length() > 0 })
                    val pages = db.sheetPageDao().getAllOnce()
                    check(pages.size == 56 && pages.all { files.toFile(it.filePath).readText() == "music" })
                    check(files.ink(pages.first().sheetMusicId, 1).readText() == "pencil")
                }
            }
        } finally {
            isolated.appScope.cancel()
            app.container = original
            db.close()
            root.deleteRecursively()
            for (name in listOf("pianoflow_settings", "pianoflow_sync", "practice_tools", "app_updates")) app.deleteSharedPreferences("$key-$name")
        }
    }
}
