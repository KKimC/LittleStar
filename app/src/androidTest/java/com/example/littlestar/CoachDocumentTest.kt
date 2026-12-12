package com.example.littlestar

import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.littlestar.domain.model.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** QA 전용 AVD의 다운로드 폴더에 빈 문서를 새로 만든다. 클라우드 공급자는 선택하지 않는다. */
@RunWith(AndroidJUnit4::class)
class CoachDocumentTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = (ui.activity.application as PianoFlowApplication).container

    private fun find(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        ui.waitUntil(10000) { ui.onAllNodes(matcher).fetchSemanticsNodes().size == 1 }
        return ui.onNode(matcher)
    }

    private fun tap(text: String) {
        val node = find(hasText(text) and hasClickAction())
        if (!node.isDisplayed()) node.performScrollTo()
        node.performClick()
    }

    private fun settings() {
        find(hasContentDescription("설정") and hasClickAction()).performClick()
        find(hasText("ChatGPT Dots 연습 코치")).performScrollTo()
    }

    @Test fun createReopenDisconnect() {
        val args = InstrumentationRegistry.getArguments()
        val phase = args.getString("coachPhase")
        assumeTrue(phase in setOf("create", "reopen", "disconnect"))
        val mode = AppMode.valueOf(requireNotNull(args.getString("coachMode")))
        check(!app.syncAuth.isSignedIn())
        val title = "Coach QA $mode"
        val resolver = ui.activity.contentResolver
        val repo = app.study
        val coach = app.coach
        val settings = app.settingsRepository
        val sheets = app.sheetRepository
        runBlocking { settings.setAppMode(mode) }
        when (phase) {
            "create" -> {
                check(coach.status.value.file == null && resolver.persistedUriPermissions.isEmpty())
                runBlocking {
                    if (repo.state.first().songs.any { it.title == title }) return@runBlocking
                    val dir = sheets.insertDirectory(title)
                    val id = sheets.insertSheet(SheetMusic(0, title, null, dir, null, "Hidden sheet note", 1L, 1L))
                    repo.change(id) { it.copy(stage = Stage.WORK, targetBpm = 84, assignment = "Hidden assignment") }
                    repo.notebook.save(Exercise(id, EntryType.QUESTION, "Hidden question"))
                }
                settings()
                tap("연습 요약 미리보기")
                val snapshot = runBlocking { coach.preview(false).first() }
                check(title in snapshot) { "QA song missing from report" }
                try {
                    find(hasText(title, substring = true) and hasAnyAncestor(isDialog())).assertExists()
                } catch (e: Exception) {
                    throw AssertionError(ui.onNode(isDialog()).printToString().take(3000), e)
                }
                ui.onAllNodes(hasText("Hidden", substring = true)).assertCountEquals(0)
                val option = find(isToggleable() and hasAnyAncestor(isDialog()))
                option.performClick()
                find(hasText("Hidden question", substring = true)).assertExists()
                option.performClick()
                find(hasText("숙제와 질문 제외", substring = true)).assertExists()
                tap("연습 요약 복사")
                val clipboard = ui.activity.getSystemService(android.content.ClipboardManager::class.java)
                val copied = clipboard.primaryClip?.getItemAt(0)?.text.toString()
                check(title in copied && "Hidden" !in copied)
                tap("자동 갱신 파일 만들기")
                val automation = instrumentation.uiAutomation
                ui.waitUntil(15000) {
                    val root = automation.rootInActiveWindow ?: return@waitUntil false
                    if (root.packageName?.toString()?.endsWith(".documentsui") != true) return@waitUntil false
                    if (root.findAccessibilityNodeInfosByText("Downloads").isEmpty()) return@waitUntil false
                    val button = root.findAccessibilityNodeInfosByText("Save").firstOrNull {
                        it.isClickable && it.isEnabled
                    } ?: return@waitUntil false
                    button.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }
                ui.waitUntil(12000) { coach.status.value.file != null || coach.status.value.message != null }
                check(coach.status.value.file == COACH_FILENAME) { coach.status.value.message.orEmpty() }
                check(resolver.persistedUriPermissions.single().isWritePermission)
                val file = resolver.persistedUriPermissions.single().uri
                val report = resolver.openInputStream(file)!!.bufferedReader().use { it.readText() }
                check(title in report && "84 BPM" in report && "Hidden" !in report)
                tap("지금 파일 갱신")
                ui.waitUntil(5000) { !coach.status.value.busy }
            }
            "reopen" -> {
                val saved = coach.status.value
                check(saved.file == COACH_FILENAME && !saved.homework)
                check(resolver.persistedUriPermissions.single().isWritePermission)
                runBlocking {
                    val song = repo.state.first().songs.single { it.title == title }
                    repo.change(song.id) { it.copy(targetBpm = 97) }
                }
                ui.waitUntil(15000) { coach.status.value.written > saved.written }
                check(coach.status.value.message == null)
            }
            "disconnect" -> {
                settings()
                tap("자동 갱신 해제")
                tap("갱신 중단")
                ui.waitUntil(6000) { coach.status.value.file == null }
                check(resolver.persistedUriPermissions.isEmpty())
                val delete = app.deleteDirectoryUseCase
                runBlocking {
                    val song = repo.state.first().songs.single { it.title == title }
                    val directory = sheets.observeDirectories().first().single { it.id == song.sheet.directoryId }
                    check(directory.name == title && sheets.getSheets(directory.id).size == 1)
                    delete(directory.id)
                }
            }
        }
    }
}
