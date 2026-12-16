package com.example.littlestar

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.littlestar.domain.model.AppMode
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

/** 전용 AVD에서만 실행한다. 테스트용 곡을 만든 뒤 두 모드의 실제 화면을 오간다. */
@RunWith(AndroidJUnit4::class)
class ModeJourneyTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun find(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        ui.waitUntil(10_000) { ui.onAllNodes(matcher).fetchSemanticsNodes().size == 1 }
        return ui.onNode(matcher)
    }

    private fun tap(text: String) =
        find(hasText(text) and hasClickAction()).apply {
            if (!isDisplayed()) performScrollTo()
            performClick()
        }

    private fun icon(description: String) =
        find(hasContentDescription(description) and hasClickAction()).performClick()

    private fun redArea(): Int {
        val bitmap = ui.onRoot().captureToImage().asAndroidBitmap()
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return pixels.count { it == android.graphics.Color.RED }
    }

    @Test fun draftAcrossProcessDeath() {
        val step = InstrumentationRegistry.getArguments().getString("draftPhase")
        assumeTrue(step == "write" || step == "recover")
        val app = (ui.activity.application as PianoFlowApplication).container
        val drafts = com.example.littlestar.feature.study.LessonDraftStore(app.practicePrefs)
        check(!app.syncAuth.isSignedIn())
        if (step == "write") check(drafts.read() == null)
        runBlocking { app.settingsRepository.setAppMode(AppMode.PHONE) }
        tap("레슨")
        if (step == "write") {
            tap("레슨 시작")
            find(hasText("오늘의 레슨 메모") and hasSetTextAction()).performTextInput("Etude 9")
            ui.waitUntil(5000) { drafts.read()?.note == "Etude 9" }
            check(app.practicePrefs.edit().commit())
        } else {
            find(hasText("Etude 9") and hasSetTextAction()).assertExists()
            tap("취소")
            tap("작성 취소")
            find(hasText("레슨 시작")).assertExists()
            check(drafts.read() == null)
        }
    }

    @Test fun hanonAndGrowth() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("modeJourney") == "true")
        val app = (ui.activity.application as PianoFlowApplication).container
        check(!app.syncAuth.isSignedIn())
        val original = runBlocking { app.study.state.first().routine }
        check(original == null)
        try {
            for (mode in listOf(AppMode.PHONE, AppMode.TABLET)) {
                runBlocking { app.settingsRepository.setAppMode(mode) }
                tap("하농 루틴")
                tap("하루 한 곡씩 순환")
                find(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("60,1,7")
                tap("적용")
                find(hasContentDescription("하농 60번 연습 시작")).assertExists()
                tap("하농 루틴")
                tap("루틴 해제")
                ui.waitUntil(5000) { runBlocking { app.study.state.first().routine == null } }
                tap("통계")
                val stats = find(hasScrollToIndexAction())
                stats.performScrollToNode(hasText("최근 7일"))
                find(hasText("최근 7일")).assertIsDisplayed()
                icon("뒤로가기")
            }
        } finally {
            runBlocking {
                app.study.state.first().routine?.let { app.study.notebook.save(it, true) }
            }
        }
    }

    @Test fun compareAndRestoreSheetPhotoInBothModes() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("modeJourney") == "true")
        val app = (ui.activity.application as PianoFlowApplication).container
        check(!app.syncAuth.isSignedIn())
        fun image(color: Int) = ByteArrayOutputStream().use { stream ->
            val picture = Bitmap.createBitmap(200, 300, Bitmap.Config.ARGB_8888)
            picture.eraseColor(color)
            picture.compress(Bitmap.CompressFormat.PNG, 100, stream)
            stream.toByteArray()
        }
        val before = image(android.graphics.Color.RED)
        val after = image(android.graphics.Color.BLUE)
        val title = "History-" + System.currentTimeMillis()
        val db = com.example.littlestar.data.local.PianoFlowDatabase.getInstance(ui.activity)
        val (dir, song) = runBlocking {
            app.settingsRepository.setAppMode(AppMode.PHONE)
            val dir = app.getSheetsUseCase.addDirectory(title)
            app.getSheetsUseCase.selectDirectory(dir)
            val id = app.saveScannedSheetUseCase(title, null, dir, listOf(before))
            dir to id
        }
        try {
            for ((i, mode) in listOf(AppMode.PHONE, AppMode.TABLET).withIndex()) {
                runBlocking {
                    app.settingsRepository.setAppMode(mode)
                    val page = db.sheetPageDao().getForSheetOnce(song).single()
                    check(app.replaceSheetPagesUseCase.replaceOne(
                        com.example.littlestar.domain.model.SheetPage(page.id, song, 1, page.filePath), after))
                }
                if (i == 0) find(hasText("최근 등록 · $title  (1쪽)")).performScrollTo().performClick()
                else find(hasText(title) and hasText("1쪽") and hasClickAction()).performScrollTo().performClick()
                tap("이전 악보 ${i * 2 + 1}개")
                ui.waitUntil(10000) { ui.onAllNodesWithText("비교").fetchSemanticsNodes().isNotEmpty() }
                ui.onAllNodesWithText("비교").onFirst().performScrollTo().performClick()
                try {
                    ui.waitUntil(8000) { ui.onAllNodesWithContentDescription("악보 미리보기", useUnmergedTree = true).fetchSemanticsNodes().size == 2 }
                } catch (error: Throwable) {
                    val text = ui.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes()
                    throw AssertionError("비교 화면 검사 실패 " + text.indices.joinToString { ui.onAllNodes(isRoot(), useUnmergedTree = true)[it].printToString() }.takeLast(3900), error)
                }
                find(hasText("이 버전 복원") and hasAnyAncestor(isDialog())).performClick()
                find(hasText("복원") and hasAnyAncestor(isDialog())).performClick()
                find(hasText("사진과 필기를 복원했어요.")).assertExists()
                runBlocking {
                    val restored = db.sheetPageDao().getForSheetOnce(song).single()
                    check(app.sheetFileStorage.toFile(restored.filePath).readBytes().contentEquals(before))
                }
                icon("뒤로가기")
            }
            icon("설정")
            tap("계정 및 동기화")
            tap("고급 설정")
            tap("전송 대기")
            find(hasText("Google 로그인 후 기기에 저장한 변경을 보낼 수 있어요.")).assertExists()
            tap("악보 이력")
            find(hasText("고급 설정 접기")).assertExists()
        } finally {
            runBlocking {
                app.deleteDirectoryUseCase(dir)
                for (row in db.syncDao().rows("pageVersions").filter { it.song == song }) {
                    app.sheetFileStorage.toFile("versions/${row.id}.zip").delete()
                    db.syncDao().drop(row.kind, row.id)
                }
                db.syncDao().drop("pending", song.toString())
            }
        }
    }

    @Test fun phoneToTabletAndBack() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("modeJourney") == "true")
        val container = (ui.activity.application as PianoFlowApplication).container
        val title = "Journey-${System.currentTimeMillis()}"
        val image = ByteArrayOutputStream().use {
            val bitmap = Bitmap.createBitmap(128, 192, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).drawRect(56f, 88f, 72f, 104f, Paint().apply { color = android.graphics.Color.RED })
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            it.toByteArray()
        }
        val dir = runBlocking {
            container.settingsRepository.setAppMode(AppMode.PHONE)
            val id = container.getSheetsUseCase.addDirectory("QA")
            container.getSheetsUseCase.selectDirectory(id)
            container.saveScannedSheetUseCase(title, null, id, listOf(image, image))
            id
        }
        try {
            find(hasText("최근 등록 · $title  (2쪽)")).performScrollTo().performClick()
            find(hasContentDescription("2쪽")).assertExists()
            tap("시작")
            tap("종료")
            icon("뒤로가기")
            icon("설정")
            tap("화면 설정")
            tap("태블릿")
            find(hasText("악보 보관함")).assertExists()
            find(hasText(title) and hasText("2쪽") and hasClickAction())
                .performScrollTo().performClick()
            find(hasContentDescription("1쪽")).assertExists()
            tap("연습 시작")
            val page = find(hasContentDescription("악보 1쪽"))
            page.performTouchInput { click(center) }
            tap("종료")
            find(hasText("시작")).assertExists()
            val before = redArea()
            check(before > 0)
            page.performTouchInput {
                down(0, center - Offset(40f, 0f))
                down(1, center + Offset(40f, 0f))
                for (step in 1..10) {
                    val delta = Offset(40f + step * 10f, 0f)
                    updatePointerTo(0, center - delta)
                    updatePointerTo(1, center + delta)
                    move()
                }
                up(1)
                up(0)
            }
            check(redArea() > before * 1.5) { "두 손가락으로 악보를 확대할 수 없습니다." }
            ui.activityRule.scenario.recreate()
            find(hasContentDescription("악보 1쪽")).assertExists()
            ui.onAllNodesWithText("진행 중").assertCountEquals(0)
            ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
            find(hasText("연습 시작")).assertExists()
            icon("뒤로가기")
            icon("설정")
            tap("화면 설정")
            tap("휴대폰")
            tap("연습 기록")
            ui.waitUntil(10_000) { ui.onAllNodesWithText(title).fetchSemanticsNodes().size == 2 }
        } finally {
            runBlocking { container.deleteDirectoryUseCase(dir) }
        }
    }
}
