package com.example.littlestar

import android.content.ContentValues
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Color
import android.provider.MediaStore
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.littlestar.data.local.PianoFlowDatabase
import com.example.littlestar.data.local.SeedData
import com.example.littlestar.data.storage.*
import com.example.littlestar.data.sync.*
import com.example.littlestar.di.AppContainer
import com.example.littlestar.domain.model.*
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LessonInboxTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as PianoFlowApplication
    private val key = UUID.randomUUID().toString()
    private val day = LocalDate.now()
    private val sample = """{"version":1,"date":"$day","id":"$key","next":null,
        "songs":[{"czerny":10,"stage":"통과"},{"czerny":11,"stage":"예습","homework":"셋잇단음표","pdf":"11.pdf","pages":[1,2]},
        {"title":"소나티네","stage":"재연습","feedback":"왼손을 작게"}],
        "week":["하농과 초견","한 손씩","양손","느리게","박자","연결","레슨 준비"]}"""

    private fun isolated(run: (AppContainer, PianoFlowDatabase) -> Unit) {
        val original = app.container
        check(!original.syncAuth.isSignedIn())
        val db = Room.inMemoryDatabaseBuilder(app, PianoFlowDatabase::class.java).build()
        val root = File(app.cacheDir, key).apply { mkdirs() }
        val context = object : ContextWrapper(app) {
            override fun getFilesDir() = root
            override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
            override fun getSharedPreferences(name: String, mode: Int) = app.getSharedPreferences("$key-$name", mode)
        }
        val test = AppContainer(app, db, userData = context)
        try {
            runBlocking {
                SeedData.seed(db)
                val folder = db.sheetDirectoryDao().getAllOnce().single { it.name == "연주곡" }
                val song = test.sheetRepository.insertSheet(SheetMusic(0, "소나티네 1악장", null, folder.id, null, null, 1, 1))
                test.study.change(song) { it.copy(inRoutine = true, stage = Stage.WORK, assignment = "첫 네 마디") }
                test.study.change(10) { it.copy(inRoutine = true, stage = Stage.WORK, assignment = "지난 숙제", feedback = "전 레슨 피드백", bpm = 82) }
            }
            app.container = test
            run(test, db)
        } finally {
            app.container = original
            test.appScope.cancel()
            db.close()
            root.deleteRecursively()
            for (name in listOf("pianoflow_settings", "pianoflow_sync", "practice_tools", "dots_pdf")) {
                app.deleteSharedPreferences("$key-$name")
            }
        }
    }

    @Test fun autoImportOnceWithoutReplacingPracticeList() = isolated { test, _ ->
        runBlocking {
            val inbox = test.lessonInbox
            val bytes = lessonZip(sample, "11.pdf" to lessonScore(Color.YELLOW, Color.WHITE))
            var downloads = 0
            val source = object : ScoreSource {
                override suspend fun list(folder: String) = listOf(
                    IncomingPdf("bad", "unknown.zip", "", 1),
                    IncomingPdf("file", "LittleStar-Lesson-$key.zip", "", bytes.size.toLong()))
                override fun download(file: IncomingPdf) = bytes.inputStream().also { downloads++ }
            }
            check(!test.dots.status.value.lessons)
            inbox.receive(source, "folder") { false }
            check(downloads == 0)
            check(inbox.receive(source, "folder") { true } == "새 레슨 1개")
            inbox.receive(source, "folder") { true }
            check(downloads == 1)
            val state = test.study.state.first()
            check(state.lessons.single().nextDay == null && state.lessons.single().week.size == 7)
            val old = state.byId.getValue(10).plan
            check(old.stage == Stage.PASS && old.bpm == 82 && old.assignment.isEmpty())
            check(old.feedback == "전 레슨 피드백" && state.lessons.single().items.first().feedback.isEmpty())
            check(state.byId.getValue(11).plan.stage == Stage.PREVIEW)
            check(10L in state.currentIds && 11L !in state.currentIds)
            val piece = state.current.single { it.title == "소나티네 1악장" }
            check(piece.plan.stage == Stage.AGAIN && piece.plan.assignment == "첫 네 마디")
            check(piece.plan.feedback == "왼손을 작게")
            check(runCatching { inbox.preview({ bytes.inputStream() }) }.isFailure)
            check(runCatching { inbox.preview({ lessonZip(sample.replace(key, UUID.randomUUID().toString()),
                "11.pdf" to lessonScore(Color.WHITE, Color.GRAY)).inputStream() }) }.isFailure)
        }
    }

    @Test fun pageReplacementIsAtomicAndKeepsInk() = isolated { test, db ->
        runBlocking {
            val inbox = test.lessonInbox
            val files = test.sheetFileStorage
            val pen = files.ink(11, 2)
            val old = test.scorePdf.read("old.pdf") { lessonScore(Color.GREEN, Color.RED).inputStream() }
            test.replaceSheetPagesUseCase(11, old.pages)
            pen.writeText("ink")
            val before = db.sheetPageDao().getForSheetOnce(11)
            val data = lessonZip(sample.replace("[1,2]", "[2]"), "11.pdf" to lessonScore(Color.WHITE))
            val preview = inbox.preview({ data.inputStream() })
            check("2쪽 교체" in preview.summary)
            var checks = 0
            check(runCatching { inbox.apply(preview) { ++checks == 1 } }.isFailure && checks == 2)
            check(db.studyDao().pending().isEmpty() && test.study.get(10).stage == Stage.WORK)
            check(db.syncDao().rows("pageVersions").isEmpty())
            check(files.toFile(files.relativeDir(11)).listFiles()!!.count { it.extension == "jpg" } == 2)
            check(db.sheetPageDao().getForSheetOnce(11) == before)
            test.study.change(10) { it.copy(bpm = 80) }
            check(runCatching { inbox.apply(preview) }.isFailure)
            inbox.apply(inbox.preview({ data.inputStream() }))
            val after = db.sheetPageDao().getForSheetOnce(11)
            check(before[0] == after[0] && before[1].id == after[1].id && before[1].filePath != after[1].filePath)
            check(!files.toFile(before[1].filePath).exists() && pen.readText() == "ink")
            val archive = db.syncDao().rows("pageVersions").single()
            check(test.cloud.compare(archive).second.contentEquals(old.pages[1]))
        }
    }

    @Test fun rejectsAmbiguousUnsafeAndStaleData() = isolated { test, db ->
        runBlocking {
            val inbox = test.lessonInbox
            val valid = """{"version":1,"date":"$day","id":"$key","songs":[{"czerny":10,"stage":"통과"}]}"""
            suspend fun reject(zip: ByteArray) {
                check(runCatching { inbox.preview({ zip.inputStream() }) }.isFailure)
                check(!db.studyDao().hasLesson(key) && test.study.get(10).stage == Stage.WORK)
            }
            reject(lessonZip(valid, "../a.pdf" to byteArrayOf(1)))
            reject(lessonZip(valid, "unlisted.pdf" to byteArrayOf(2)))
            reject(lessonZip(valid.replace("10,", "31,")))
            reject(lessonZip(valid.replace("10,", "10,\"czerny\":12,")))
            reject(lessonZip(valid.replace(day.toString(), day.plusDays(1).toString())))
            reject(lessonZip(valid.replace("\"czerny\":10", "\"title\":\"모르는 곡\"")))
            reject(lessonZip(sample, "11.pdf" to "broken".toByteArray()))
            reject(lessonZip(sample, "11.pdf" to lessonScore(Color.WHITE)))
            val second = test.sheetRepository.insertSheet(SheetMusic(0, "소나티네 2악장", null, 4, null, null, 1, 1))
            test.study.change(second) { it.copy(stage = Stage.WORK) }
            reject(lessonZip(sample, "11.pdf" to lessonScore(Color.WHITE, Color.BLUE)))
            test.practicePrefs.edit().putString("lesson_draft", "draft").apply()
            reject(lessonZip(valid))
            test.practicePrefs.edit().remove("lesson_draft").apply()
            val piece = valid.replace("\"czerny\":10", "\"title\":\"새 연주곡\",\"new\":true").replace("통과","연습 중")
            inbox.apply(inbox.preview({ lessonZip(piece).inputStream() }))
            val added = test.study.state.first().lessonSongs.single { it.title == "새 연주곡" }
            check(added.pages == 0 && !added.plan.inRoutine)
        }
    }

    private fun find(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        ui.waitUntil(16000) { ui.onAllNodes(matcher).fetchSemanticsNodes().size == 1 }
        return ui.onNode(matcher)
    }

    @Test fun shareConfirmThenPractice() {
        val mode = InstrumentationRegistry.getArguments().getString("lessonMode")
        Assume.assumeTrue(mode == "PHONE" || mode == "TABLET")
        isolated { test, db ->
            runBlocking { test.settingsRepository.setAppMode(AppMode.valueOf(requireNotNull(mode))) }
            val uri = requireNotNull(app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, "LittleStar-Lesson-$key.zip")
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
                }))
            try {
                app.contentResolver.openOutputStream(uri)!!.use {
                    it.write(lessonZip(sample, "11.pdf" to lessonScore(Color.WHITE, Color.YELLOW)))
                }
                val intent = Intent(app, MainActivity::class.java).setAction(Intent.ACTION_SEND)
                    .setType("application/zip").putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                ActivityScenario.launch<MainActivity>(intent).use {
                    find(hasText("레슨 반영 전 확인")).assertExists()
                    find(hasContentDescription("간추린 체르니 11번 곡 · 1쪽")).assertExists()
                    find(hasText("다음 쪽")).performScrollTo().performClick()
                    find(hasContentDescription("간추린 체르니 11번 곡 · 2쪽")).assertExists()
                    check(runBlocking { !db.studyDao().hasLesson(key) })
                    find(hasText("레슨과 악보 반영")).performClick()
                    find(hasText("레슨 3곡을 반영했어요.", substring = true)).assertExists()
                    find(hasText("확인") and hasClickAction()).performClick()
                    find(hasText("홈") and hasClickAction()).performClick()
                    find(hasText("하농과 초견")).performScrollTo().assertIsDisplayed()
                    find(hasText("목록 편집")).performScrollTo().performClick()
                    find(hasContentDescription("간추린 체르니 10번 곡 곡 교체 및 시간 변경")).performScrollTo().performClick()
                    find(hasText("교체할 곡 검색") and hasSetTextAction()).performTextInput("체르니 11번")
                    find(hasText("간추린 체르니 11번 곡") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
                    find(hasText("교체하기")).performClick()
                    find(hasText("편집 완료")).performScrollTo().performClick()
                    find(hasContentDescription("간추린 체르니 11번 곡 연습 시작")).performScrollTo().performClick()
                    if (mode == "PHONE") {
                        find(hasContentDescription("1쪽")).performScrollTo().assertIsDisplayed()
                        find(hasContentDescription("2쪽")).assertExists()
                        find(hasText("종료") and hasClickAction()).performScrollTo().performClick()
                        find(hasText("전체 화면 악보 보기")).performScrollTo().performClick()
                    }
                    find(hasContentDescription("악보 1쪽")).assertIsDisplayed().performTouchInput { click(center) }
                    if (ui.onNode(hasText("시작") and hasClickAction()).isDisplayed()) {
                        find(hasText("시작") and hasClickAction()).performClick()
                    }
                    find(hasText("보기 방식")).performClick()
                    find(hasText("세로 연속")).performClick()
                    find(hasContentDescription("악보 1쪽")).performTouchInput { click(center) }
                    repeat(6) {
                        ui.onRoot().performTouchInput { swipe(center.copy(y = height * .8f),
                            center.copy(y = height * .18f), 330) }
                    }
                    find(hasContentDescription("악보 2쪽")).assertIsDisplayed()
                }
            } finally {
                app.contentResolver.delete(uri, null, null)
            }
        }
    }
}
