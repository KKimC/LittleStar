package com.example.littlestar

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.littlestar.domain.model.AppMode
import com.example.littlestar.domain.model.AppTheme
import com.example.littlestar.domain.model.Stage
import com.example.littlestar.feature.study.LessonDraftStore
import com.example.littlestar.domain.model.PracticeSession
import com.example.littlestar.domain.model.PracticeSessionStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File

/** 전용 AVD에서 세로와 가로로 각각 실행한다. 실제 악보 저장 경로와 화면을 사용한다. */
@RunWith(AndroidJUnit4::class)
class SheetGesturesTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val args = InstrumentationRegistry.getArguments()

    // 각 모서리의 작은 색 표시로 확대 후 실제로 어느 끝까지 이동했는지 확인한다.
    private fun score(page: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(1000, 1400, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 2f }
        for ((i, color) in listOf(Color.RED, Color.BLUE, Color.GREEN, Color.MAGENTA).withIndex()) {
            pen.color = color
            val x = if (i % 2 == 0) 12f else 964f
            val y = if (i < 2) 12f else 1364f
            canvas.drawRect(x, y, x + 24f, y + 24f, pen)
        }
        pen.color = Color.BLACK
        pen.textSize = 42f
        canvas.drawText("Etude    /    $page", 60f, 76f, pen)
        pen.textSize = 20f
        for (row in 0..7) {
            val y = 150f + 160 * row
            canvas.drawText((32 * (page - 1) + 4 * row + 1).toString(), 60f, y - 22f, pen)
            for (line in 0..4) canvas.drawLine(60f, y + line * 14, 940f, y + line * 14, pen)
            for (bar in 0..4) canvas.drawLine(60f + bar * 220, y, 60f + bar * 220, y + 56f, pen)
            for (note in 0..15) {
                val x = 90f + note * 55
                val pitch = (page + row + note) % 9
                val cy = y + 56f - pitch * 7
                canvas.drawOval(x - 9f, cy - 6f, x + 9f, cy + 6f, pen)
                val stem = if (pitch < 4) 8f else -8f
                canvas.drawLine(x + stem, cy, x + stem, cy - stem * 6, pen)
            }
        }
        return ByteArrayOutputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            bitmap.recycle()
            it.toByteArray()
        }
    }

    private fun find(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        ui.waitUntil(12_000) { ui.onAllNodes(matcher).fetchSemanticsNodes().size == 1 }
        return ui.onNode(matcher)
    }

    private fun page(index: Int) = find(hasContentDescription("악보 ${index}쪽")).assertIsDisplayed()

    private fun capture(name: String): Bitmap {
        ui.waitForIdle()
        val bitmap = ui.onRoot().captureToImage().asAndroidBitmap()
        if (args.getString("captureScore") == "true") {
            File(ui.activity.cacheDir, "score-$name.png").outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        return bitmap
    }

    private fun withScore(
        mode: AppMode,
        images: List<ByteArray>? = null,
        song: String? = null,
        existingFolder: String? = null,
        verify: (String) -> Unit,
    ) {
        assumeTrue(args.getString("scoreGestures") == "true")
        val app = (ui.activity.application as PianoFlowApplication).container
        val settings = app.settingsRepository
        val oldViewer = settings.viewerMode()
        settings.setViewerMode("AUTO")
        val oldMode = settings.currentAppMode()
        val oldDirectory = runBlocking { settings.selectedDirectory.first() }
        check(!app.syncAuth.isSignedIn())
        val folder = "Etude-${System.currentTimeMillis()}"
        val title = song ?: folder
        val dir = runBlocking {
            if (existingFolder != null) app.sheetRepository.observeDirectories().first().single { it.name == existingFolder }.id
            else app.getSheetsUseCase.addDirectory(folder)
        }
        var added: Long? = null
        try {
            added = runBlocking {
                settings.setAppMode(mode)
                app.getSheetsUseCase.selectDirectory(dir)
                app.saveScannedSheetUseCase(title, null, dir, images ?: (1..7).map(::score))
            }
            verify(title)
        } finally {
            runBlocking {
                settings.setViewerMode(oldViewer)
                oldMode?.let { settings.setAppMode(it) }
                oldDirectory?.let { settings.selectDirectory(it) }
                if (existingFolder != null) added?.let { app.deleteSheetUseCase(it) }
                else app.deleteDirectoryUseCase(dir)
            }
        }
    }

    @Test fun lakeClockWithRest() {
        val wide = ui.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val app = (ui.activity.application as PianoFlowApplication).container
        fun tap(label: String) {
            val button = find(hasText(label) and hasClickAction())
            if (!button.isDisplayed()) button.performScrollTo()
            button.performClick()
        }
        withScore(if (wide) AppMode.TABLET else AppMode.PHONE, listOf(score(1)), "슬로 연습") { title ->
            val id = runBlocking {
                val song = app.study.state.first().songs.single { it.title == title }.id
                check(app.study.editRoutine(null, song, 10))
                song
            }
            tap("오늘의 연습 시작")
            if (wide) page(1).performTouchInput { click(center) }
            find(hasText("휴식")).performScrollTo()
            Thread.sleep(2200)
            tap("휴식")
            Thread.sleep(2800)
            tap("연습 재개")
            ui.waitUntil(74_000) { ui.onAllNodes(hasContentDescription("오늘의 별 기록됨")).fetchSemanticsNodes().isNotEmpty() }
            val star = find(hasContentDescription("오늘의 별 기록됨"))
            if (!star.isDisplayed()) star.performScrollTo()
            star.assertIsDisplayed()
            capture("lake-clock")
            tap("종료")
            val saved = runBlocking { app.study.state.first { it.perSong[id]?.size == 1 }.perSong.getValue(id).single() }
            val day = com.example.littlestar.domain.lake.lakeDays(listOf(saved)).single()
            check(day.star && day.net in 60_000L..80_000L)
            check(requireNotNull(saved.endedAt) - saved.startedAt - day.net >= 2600L)
            check(requireNotNull(saved.lakeTrace).contains(','))
            ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
            find(hasText("별 1개", substring = true)).assertExists()
        }
    }

    @Test fun lakeJourney() {
        val wide = ui.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val app = (ui.activity.application as PianoFlowApplication).container
        val zone = com.example.littlestar.domain.lake.lakeZone
        val today = java.time.LocalDate.now(zone)
        val month = java.time.YearMonth.from(today)
        val atlas = com.example.littlestar.data.storage.readAtlas(ui.activity.assets)
        val days = minOf(12, today.dayOfMonth)
        fun tap(text: String) {
            val node = find(hasText(text) and hasClickAction())
            if (!node.isDisplayed()) node.performScrollTo()
            node.performClick()
        }
        withScore(if (wide) AppMode.TABLET else AppMode.PHONE, listOf(score(1), score(2)), "Sonatina in G Major") { title ->
            val traces = runBlocking {
                val song = app.study.state.first().songs.single { it.title == title }.id
                check(app.study.editRoutine(null, song, 10))
                val sessions = (1..days).map { d ->
                    val at = month.atDay(d).atStartOfDay(zone).plusHours(1).toInstant().toEpochMilli()
                    val session = PracticeSession(0, song, at, 0, at + 300_000, 300,
                        "${d}일에 연습한 왼손 반주", PracticeSessionStatus.COMPLETED, 84, "5~8마디", "왼손", 3,
                        "${java.util.UUID.randomUUID()}|0:300000")
                    app.practiceRepository.insertSession(session)
                    session
                }
                // 사람의 녹음을 기기에 남기지 않기 위해 테스트용 4초 음원만 생성한다.
                val bytes = java.nio.ByteBuffer.allocate(64044).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                bytes.put("RIFF".toByteArray()).putInt(64036).put("WAVEfmt ".toByteArray()).putInt(16)
                    .putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
                    .put("data".toByteArray()).putInt(64000)
                repeat(32000) { bytes.putShort((kotlin.math.sin(it * .345575) * 1000).toInt().toShort()) }
                val path = app.recordingFileStorage.newRelativePath(song)
                app.recordingFileStorage.prepareFile(path).writeBytes(bytes.array())
                app.recordingRepository.insertRecording(com.example.littlestar.domain.model.Recording(
                    0, song, path, 4, sessions.first().startedAt + 1000, true))
                val old = month.minusYears(5).atDay(1).atStartOfDay(zone).plusHours(2).toInstant().toEpochMilli()
                app.practiceRepository.insertSession(sessions.first().copy(startedAt = old, endedAt = old + 300000,
                    dailyMemo = "다섯 해 전 메모", lakeTrace = "${java.util.UUID.randomUUID()}|0:300000"))
                val earlier = path.removeSuffix(".m4a") + "-early.m4a"
                app.recordingFileStorage.prepareFile(earlier).writeBytes(bytes.array())
                app.recordingRepository.insertRecording(com.example.littlestar.domain.model.Recording(
                    0, song, earlier, 4, old + 1000, false))
                sessions
            }
            find(hasText("${month.monthValue}월  ·  별 ${days}개", substring = true)).assertExists()
            val button = find(hasText("오늘의 연습 시작"))
            if (ui.activity.resources.configuration.fontScale < 1.5f) button.assertIsDisplayed()
            else {
                button.performScrollTo().assertIsDisplayed()
                find(hasText(atlas.templates[month.monthValue - 1].name)).performScrollTo()
            }
            capture("lake-home")
            find(hasText(atlas.templates[month.monthValue - 1].name)).performClick()
            val sky = atlas.project(month, com.example.littlestar.domain.lake.lakeDays(traces))
            val canvas = find(hasTestTag("lake-stars"))
            canvas.performTouchInput {
                val p = sky.positions.first().fit(width.toFloat(), height.toFloat())
                click(Offset(p.x, p.y))
            }
            ui.waitUntil(5000) {
                ui.onAllNodes(hasText("날짜 선택") or hasText("1일에 연습한 왼손 반주")).fetchSemanticsNodes().isNotEmpty()
            }
            if (ui.onAllNodes(hasText("날짜 선택")).fetchSemanticsNodes().isNotEmpty()) {
                find(hasText("월 1일 ", substring = true) and hasAnyAncestor(isDialog())).performClick()
            }
            find(hasText("1일에 연습한 왼손 반주")).assertExists()
            tap("녹음 듣기")
            find(hasText("재생 중지")).assertIsDisplayed()
            capture("lake-play")
            tap("재생 중지")
            find(hasText("녹음 듣기")).assertIsDisplayed()
            ui.waitForIdle()
            tap("기록 삭제")
            find(hasText("이달의 별 ${days}개 → ${days - 1}개", substring = true)).assertExists()
            tap("취소")
            tap("연간 보기")
            capture("lake-year")
            tap("${today.year - 5}년")
            tap("${today.monthValue}월")
            find(hasText("다섯 해 전 메모")).assertExists()
            val historic = find(hasTestTag("lake-stars"))
            historic.performTouchInput {
                val p = sky.positions.first().fit(width.toFloat(), height.toFloat())
                click(Offset(p.x, p.y))
            }
            find(hasText("다섯 해 전 메모")).assertExists()
            tap("녹음 듣기")
            find(hasText("재생 중지")).assertIsDisplayed()
            capture("lake-older")
            tap("재생 중지")
            tap("곡의 기록 보기")
            find(hasText("첫 녹음과 최근 녹음 듣기")).assertExists()
            check(ui.onAllNodes(hasText("녹음 듣기")).fetchSemanticsNodes().size == 2)
            tap("컬렉션")
            tap("업적 보기")
            find(hasText("첫 물빛", substring = true)).assertExists()
            tap("리포트")
            tap("월간 보기")
            tap("연습 요약 미리보기")
            find(hasText("복사") and hasAnyAncestor(isDialog())).assertIsNotEnabled()
            check(ui.onAllNodes(hasText(title, substring = true) and hasAnyAncestor(isDialog())).fetchSemanticsNodes().isEmpty())
            tap("취소")
        }
    }

    // 로컬 QA 전용. PDF는 두 쪽짜리로 준비하고 테스트 기기 캐시에만 둔다.
    @Test fun localPdfPractice() {
        val modeName = args.getString("pdfMode")
        assumeTrue(modeName in listOf("PHONE", "TABLET"))
        val mode = AppMode.valueOf(requireNotNull(modeName))
        val app = (ui.activity.application as PianoFlowApplication).container
        check(!app.syncAuth.isSignedIn())
        for (i in 1..2) {
            val prefix = args.getString("pdfFixture")?.also { require(it.matches(Regex("[a-z0-9]+"))) }
            val file = File(ui.activity.cacheDir, "qa-score-${prefix?.let { "$it-" }.orEmpty()}$i.pdf")
            val data = runBlocking { app.scorePdf.read(file.name) { file.inputStream() } }
            check(data.pages.size == 2)
            withScore(mode, data.pages) { title ->
                val phone = mode == AppMode.PHONE
                val source = if (phone) hasText("최근 등록 · $title  (2쪽)")
                    else hasText(title) and hasText("2쪽") and hasClickAction()
                find(source).performScrollTo().performClick()
                find(hasText(if (phone) "전체 화면 악보 보기" else "연습 시작")).performScrollTo().performClick()
                page(1)
                if (ui.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) page(2)
                ui.onRoot().performTouchInput { click(center) }
                if (phone) find(hasText("시작") and hasClickAction()).performClick()
                find(hasText("보기 방식")).performClick()
                find(hasText("세로 연속")).performClick()
                find(hasText("세로 연속")).assertIsDisplayed()
                page(1).performTouchInput { click(center) }
                capture("pdf-$i-start")
                repeat(8) { ui.onRoot().performTouchInput { swipe(center.copy(y = height * .8f),
                    center.copy(y = height * .18f), 330) } }
                page(2)
                capture("pdf-$i-end")
                ui.onRoot().performTouchInput { click(center) }
                find(hasText("종료")).performClick()
                ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
                find(hasText(if (phone) "전체 화면 악보 보기" else "연습 시작")).assertExists()
                ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
                ui.waitForIdle()
            }
        }
    }

    @Test fun centerOfViewportDuringPractice() {
        val landscape = ui.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val mode = if (landscape) AppMode.TABLET else AppMode.PHONE
        withScore(mode, (1..3).map(::score), "Sonatine in G major") { title ->
            find(hasText("최근 등록 · $title  (3쪽)")).performScrollTo().performClick()
            find(hasText("저장 폴더 · Etude-", substring = true)).assertExists()
            find(hasText(if (landscape) "연습 시작" else "전체 화면 악보 보기")).performScrollTo().performClick()
            page(1)
            if (landscape) page(2)
            fun middle() = ui.onRoot().performTouchInput { click(center) }
            if (!landscape) {
                middle()
                find(hasText("시작") and hasClickAction()).performClick()
                middle()
                ui.waitForIdle()
            }
            capture("center-before")
            middle()
            capture("center-after")
            find(hasText("종료") and hasClickAction()).assertIsDisplayed()
            page(1)
            middle()
            ui.waitForIdle()
            ui.onNodeWithText("종료").assertDoesNotExist()
            repeat(if (landscape) 1 else 2) {
                ui.onRoot().performTouchInput { click(center.copy(x = width * .94f)) }
                ui.waitForIdle()
            }
            page(3)
            middle()
            find(hasText("종료") and hasClickAction()).assertIsDisplayed()
            page(3)
            find(hasText("종료") and hasClickAction()).performClick()
            ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
            find(hasText(if (landscape) "연습 시작" else "전체 화면 악보 보기")).assertExists()
            ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
            find(hasContentDescription("설정") and hasClickAction()).performClick()
            find(hasText("앱 정보") and hasClickAction()).performScrollTo().performClick()
            find(hasText("진단 기록 보기")).performScrollTo().performClick()
            find(hasText("마지막 악보 저장 폴더 · 기타 폴더", substring = true)).assertExists()
            val log = (ui.activity.application as PianoFlowApplication).container.diagnostics.snapshot().text()
            check("TAP_MENU" in log && "SHEET_ADD OK" in log && "PRACTICE_START OK" in log)
            check((if (landscape) "SPREAD landscape" else "SINGLE portrait") in log)
            check(title !in log && "Etude-" !in log)
            find(hasText("진단 파일 저장")).assertIsDisplayed()
            if (args.getString("saveDiagnostics") == "true") {
                find(hasText("진단 파일 저장")).performClick()
                // 시스템 파일 선택기가 앞에 있는 동안에는 앱의 Compose 루트가 없다.
                ui.waitUntil(30_000) {
                    ui.onAllNodesWithText("저장했어요. 진단이 필요할 때만 파일을 공유하세요.")
                        .fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
                }
            } else find(hasText("닫기") and hasAnyAncestor(isDialog())).performClick()
        }
    }

    @Test fun moveExistingSonatinaToPrint() {
        val landscape = ui.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val app = (ui.activity.application as PianoFlowApplication).container
        val mode = if (landscape) AppMode.TABLET else AppMode.PHONE
        withScore(mode, listOf(score(1)), "Sonatina in G Major", existingFolder = "간추린 체르니 100") { title ->
            val latest = "최근 등록 · $title  (1쪽)"
            find(hasText(latest)).performScrollTo().performClick()
            find(hasText("저장 폴더 · 간추린 체르니 100")).assertExists()
            val id = runBlocking {
                app.sheetRepository.observeAllSheets().first().single { it.title == title }.id
            }
            val session = runBlocking {
                app.practiceRepository.insertSession(
                    PracticeSession(0, id, 2000, 0, 62000, 60, "test", PracticeSessionStatus.COMPLETED)
                )
            }
            find(hasText("폴더 이동") and hasClickAction()).performScrollTo().performClick()
            find(hasText("프린트 악보") and hasAnyAncestor(isDialog())).performClick()
            find(hasText("저장 폴더 · 프린트 악보")).assertIsDisplayed()
            capture("print-moved")
            find(hasContentDescription("뒤로가기")).performClick()
            find(hasText(latest)).performScrollTo()
            find(hasText("간추린 체르니 100") and hasClickAction()).performScrollTo().performClick()
            find(hasText("간추린 체르니 1번 곡") and hasClickAction()).performScrollTo()
            ui.onNodeWithText(latest).assertDoesNotExist()
            ui.onNodeWithText(title).assertDoesNotExist()
            find(hasText("프린트 악보") and hasClickAction()).performScrollTo().performClick()
            if (landscape) find(hasText("이어서 연습하기") and hasText(title)).assertExists()
            find(hasText(latest)).performScrollTo().performClick()
            find(hasText("저장 폴더 · 프린트 악보")).assertIsDisplayed()
            runBlocking {
                val detail = requireNotNull(app.getSheetDetailUseCase(id).first())
                check(detail.pages.size == 1 && detail.practiceSessions.single().id == session)
                check(app.sheetRepository.observeAllSheets().first().single { it.title == title }.id == id)
            }
        }
    }

    @Test fun manualRoutine() {
        val app = (ui.activity.application as PianoFlowApplication).container
        val landscape = ui.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val mode = if (landscape) AppMode.TABLET else AppMode.PHONE
        fun tap(label: String) {
            val node = find(hasText(label) and hasClickAction())
            if (!node.isDisplayed()) node.performScrollTo()
            node.performClick()
        }
        fun playing() = runBlocking {
            app.practiceRepository.observeAllSessions().first().filter { it.status == PracticeSessionStatus.RUNNING }
                .map { it.sheetMusicId }
        }
        withScore(mode, listOf(score(1)), "QA-A1") { title ->
            val study = app.study
            val (a, b, c, other) = runBlocking {
                val data = study.state.first()
                check(data.current.isEmpty() && data.exercises.none { it.id == "routine-start" })
                val first = data.songs.single { it.title == title }
                val ids = listOf(first.id) + listOf("QA-B1", "QA-C1", "QA-B2").map {
                    app.saveScannedSheetUseCase(it, null, first.sheet.directoryId, listOf(score(2)))
                }
                ids.take(3).forEach { check(study.editRoutine(null, it, 10)) }
                study.change(ids[1]) { it.copy(feedback = "B1 피드백") }
                study.change(ids[3]) { it.copy(feedback = "B2 피드백", minutes = 5) }
                ids
            }
            try {
                tap("목록 편집")
                find(hasContentDescription("QA-B1 곡 교체 및 시간 변경")).performScrollTo().performClick()
                find(hasText("교체할 곡 검색") and hasSetTextAction()).performTextInput("QA-B2")
                find(hasText("QA-B2") and hasClickAction() and !hasSetTextAction() and hasAnyAncestor(isDialog())).performClick()
                find(hasText("10") and hasSetTextAction()).assertExists()
                tap("교체하기")
                find(hasText("B2 피드백")).performScrollTo()
                tap("편집 완료")
                runBlocking {
                    val state = study.state.first()
                    check(state.current.map { it.id } == listOf(a, other, c))
                    check(state.current.all { it.plan.minutes == 10 })
                    check(state.byId.getValue(b).plan.feedback == "B1 피드백")
                }
                find(hasText("연습 목록")).performScrollTo()
                capture("routine-list")
                tap("오늘의 연습 시작")
                if (landscape) page(1).performTouchInput { click(center) }
                find(hasText("다음 · QA-B2")).assertIsDisplayed()
                ui.waitUntil(5000) { playing() == listOf(a) }
                tap("다음 곡")
                ui.waitUntil(5000) { playing() == listOf(other) }
                if (landscape) page(1).performTouchInput { click(center) }
                find(hasText("다음 · QA-C1")).assertIsDisplayed()
                tap("종료")
                ui.waitUntil(5000) { playing().isEmpty() }
                ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
                find(hasText("연습 목록")).assertExists()
                // 실제 시계를 기다려 마지막 몇 초와 안내 이후에도 시간이 누적되는지 검사한다.
                runBlocking {
                    val state = study.state.first()
                    for (id in listOf(a, other, c)) {
                        val seconds = (if (id == a) 600 else 596) - (state.secondsToday[id] ?: 0).toInt()
                        val now = System.currentTimeMillis()
                        app.practiceRepository.insertSession(PracticeSession(0, id, now - seconds * 1000L, 0,
                            now, seconds, null, PracticeSessionStatus.COMPLETED))
                    }
                }
                find(hasText("1/3곡 완료", substring = true)).assertExists()
                tap("오늘의 연습 시작")
                find(hasText("남은 시간 00:04", substring = true)).assertExists()
                tap("이어서 연습")
                ui.waitUntil(5000) { playing() == listOf(other) }
                find(hasText("10분 목표 달성", substring = true)).assertIsDisplayed()
                Thread.sleep(1200)
                check(playing() == listOf(other))
                capture("routine-notice")
                tap("계속 연습")
                check(playing() == listOf(other))
                if (landscape) page(1).performTouchInput { click(center) }
                tap("다음 곡")
                ui.waitUntil(5000) { playing() == listOf(c) }
                find(hasText("2/2 · 10분 목표 달성")).assertIsDisplayed()
                tap("연습 마치기")
                find(hasText("다시 연습하기")).assertExists()
                runBlocking {
                    val completed = study.state.first()
                    check(completed.roundSeconds.getValue(other) > 600)
                    check(completed.completedCount == 3)
                    check(study.editRoutine(c, c, 15))
                }
                find(hasText("2/3곡 완료", substring = true)).assertExists()
                tap("오늘의 연습 시작")
                tap("처음부터 연습")
                ui.waitUntil(5000) { playing() == listOf(a) }
                if (landscape) page(1).performTouchInput { click(center) }
                find(hasText("1/3 · ", substring = true)).assertIsDisplayed()
                find(hasText("다음 · QA-B2")).assertIsDisplayed()
                val restarted = runBlocking { study.state.first() }
                check(restarted.remaining.size == 3 && restarted.secondsToday.getValue(a) >= 600)
                tap("종료")
                ui.waitUntil(5000) { playing().isEmpty() }
            } finally {
                runBlocking {
                    study.state.first().exercises.find { it.id == "routine-start" }?.let { study.notebook.save(it, true) }
                }
            }
        }
    }

    @Test fun nightSkyTabsAndInk() {
        val landscape = ui.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val mode = if (landscape) AppMode.TABLET else AppMode.PHONE
        val settings = (ui.activity.application as PianoFlowApplication).container.settingsRepository
        val before = settings.theme.value
        withScore(mode, listOf(score(1), score(2)), "Sonatina in G Major", "프린트 악보") { title ->
            try {
                settings.setTheme(AppTheme.DARK)
                find(hasText("LittleStar")).assertIsDisplayed()
                for ((label, key) in listOf("악보" to "library", "레슨" to "lesson", "녹음" to "audio",
                    "통계" to "stats", "홈" to "home")) {
                    val tab = hasText(label) and isSelectable()
                    find(tab).performClick()
                    find(tab and isSelected()).assertIsDisplayed()
                    val screen = capture("night-$key")
                    // 실제로 렌더링된 좌측 여백이 흰색이나 녹색으로 돌아가는지 검사한다.
                    val pixel = screen.getPixel(2, screen.height / 2)
                    check(Color.blue(pixel) > Color.green(pixel) && Color.red(pixel) < 60) { label }
                }
                find(hasText("최근 등록 · $title  (2쪽)")).performScrollTo().performClick()
                find(hasText(if (landscape) "연습 시작" else "전체 화면 악보 보기")).performScrollTo().performClick()
                page(1).performTouchInput { click(center) }
                if (!landscape) find(hasText("시작") and hasClickAction()).performClick()
                find(hasText("보기 방식")).performClick()
                find(hasText("한 쪽씩")).performClick()
                val ink = hasContentDescription("필기 켜기/끄기")
                find(ink).performClick()
                find(hasContentDescription("필기 색상 진회색")).assertIsSelected()
                val red = hasContentDescription("필기 색상 빨강")
                find(red).performClick()
                find(red).assertIsSelected()
                page(1).performTouchInput {
                    swipe(center - Offset(36f, 24f), center + Offset(36f, 24f), 420)
                }
                val app = (ui.activity.application as PianoFlowApplication).container
                val song = runBlocking { app.sheetRepository.observeAllSheets().first().single { it.title == title } }
                ui.waitUntil(5000) {
                    runBlocking { app.inkStorage.loadStrokes(song.id, 1).isNotEmpty() }
                }
                val paper = capture("night-ink")
                var white = 0
                for (x in 0 until paper.width step 8) for (y in 0 until paper.height step 8) {
                    if (paper.getPixel(x, y) == Color.WHITE) white++
                }
                check(white > 100)
                find(ink).performClick()
                find(hasText("종료") and hasClickAction()).performClick()
            } finally {
                settings.setTheme(before)
            }
        }
    }

    @Test fun settingsNavigation() {
        val mode = args.getString("settingsMode")
        assumeTrue(mode == "PHONE" || mode == "TABLET")
        val app = (ui.activity.application as PianoFlowApplication).container
        check(!app.syncAuth.isSignedIn())
        val settings = app.settingsRepository
        val initial = settings.currentAppMode()
        val split = mode == "TABLET" && ui.activity.resources.configuration.screenWidthDp >= 600
        fun tap(label: String) {
            find(hasText(label) and hasClickAction()).performScrollTo().performTouchInput { click() }
        }
        fun list() {
            if (!split) ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
            find(hasText("계정 및 동기화") and hasClickAction())
        }
        try {
            runBlocking { settings.setAppMode(AppMode.valueOf(requireNotNull(mode))) }
            find(hasContentDescription("설정") and hasClickAction()).performClick()
            find(hasText("데이터 관리") and hasClickAction())
            capture("settings-menu")
            if (!split) ui.onNodeWithText("고급 설정").assertDoesNotExist()
            tap("계정 및 동기화")
            find(hasText("고급 설정")).assertExists()
            ui.onNodeWithText("전송 대기").assertDoesNotExist()
            ui.onNodeWithText("자동 동기화").assertDoesNotExist()
            ui.onNodeWithText("지금 백업").assertDoesNotExist()
            capture("settings-account")
            tap("고급 설정")
            tap("악보·기록 무결성 검사")
            find(hasText("확인 필요", substring = true))
            tap("전송 대기")
            find(hasText("Google 로그인 후 기기에 저장한 변경을 보낼 수 있어요."))
            list()
            tap("연습 설정")
            find(hasText("일일 연습 목표"))
            list()
            tap("별빛 호수")
            find(hasText("움직임 줄이기"))
            list()
            tap("앱 정보")
            find(hasText("진단 기록 보기"))
            list()
            tap("데이터 관리")
            find(hasText("지금 백업"))
            ui.onNodeWithText("클라우드 백업").assertDoesNotExist()
            tap("백업 복원")
            find(hasText("취소") and hasAnyAncestor(isDialog())).performClick()
            tap("저장 공간")
            find(hasText("이 기기의 악보", substring = true))
            capture("settings-data")
            tap("악보 휴지통 열기")
            find(hasText("휴지통") and isSelected())
            find(hasContentDescription("뒤로가기")).performClick()
            find(hasText("지금 백업"))
        } finally {
            if (initial != null) runBlocking { settings.setAppMode(initial) }
        }
    }

    @Test fun homeShortcutsAndTheme() {
        val app = (ui.activity.application as PianoFlowApplication).container
        val settings = app.settingsRepository
        val initialTheme = settings.theme.value
        val drafts = LessonDraftStore(app.practicePrefs)
        val landscape = ui.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val home = if (landscape) AppMode.TABLET else AppMode.PHONE
        fun tap(label: String) {
            val item = find(hasText(label) and hasClickAction())
            if (!item.isDisplayed()) item.performScrollTo()
            item.performClick()
        }
        fun back() = find(hasContentDescription("뒤로가기")).performClick()
        withScore(home, listOf(score(1), score(2)), "Sonatina in G Major", existingFolder = "프린트 악보") { title ->
            check(drafts.read() == null)
            val id = runBlocking {
                check(app.study.state.first().current.isEmpty())
                app.sheetRepository.observeAllSheets().first().single { it.title == title }.id
            }
            try {
                settings.setTheme(AppTheme.LIGHT)
                runBlocking { app.study.change(id) { it.copy(stage = Stage.WORK, inRoutine = true, assignment = "왼손 반주를 작게") } }
                find(hasText("왼손 반주를 작게", substring = true)).assertExists()
                find(hasText("오늘의 연습 시작")).assertIsDisplayed()
                capture("home-light")
                find(hasContentDescription("설정")).performClick()
                tap("화면 설정")
                tap("시스템 설정")
                ui.waitUntil(5000) { settings.theme.value == AppTheme.SYSTEM }
                tap("밤하늘")
                ui.waitUntil(5000) { settings.theme.value == AppTheme.DARK }
                capture("night-settings")
                back()
                if (!landscape) back()
                find(hasText("오늘의 연습 시작")).assertIsDisplayed()
                capture("home-dark")
                if (landscape) {
                    tap("오늘의 연습 시작")
                    page(1)
                    ui.onRoot().performTouchInput { click(center) }
                    find(hasText("종료") and hasClickAction()).assertIsDisplayed().performClick()
                } else {
                    tap("악보 추가")
                    find(hasText("저장 위치 · 프린트 악보")).assertExists()
                    back()
                    tap("레슨 작성")
                    ui.waitUntil(5000) { drafts.read()?.lines?.singleOrNull()?.sheetId == id }
                    find(hasText("다음 숙제") and hasSetTextAction()).performScrollTo()
                    capture("home-lesson")
                    tap("예습")
                    ui.waitUntil(5000) { drafts.read()?.lines?.singleOrNull()?.stage == Stage.PREVIEW }
                    tap("레슨 종료 · 숙제 확인")
                    find(hasText("숙제  왼손 반주를 작게") and hasAnyAncestor(isDialog())).assertExists()
                    tap("악보 2쪽 · 확인 및 교체")
                    find(hasText("저장 폴더 · 프린트 악보")).assertExists()
                    back()
                    tap("더보기")
                    tap("보류")
                    ui.waitUntil(5000) { drafts.read()?.lines?.singleOrNull()?.stage == Stage.HOLD }
                    tap("취소")
                    tap("작성 취소")
                    find(hasText("레슨 시작")).assertExists()
                    back()
                    // 임시 저장한 레슨은 홈의 바로가기에서도 새 초안으로 바뀌지 않아야 한다.
                    val day = java.time.LocalDate.now()
                    drafts.write(com.example.littlestar.feature.study.LessonDraft(
                        System.currentTimeMillis(), day, null, note = "이어서 쓰기"))
                    tap("레슨 작성")
                    find(hasText("이어서 쓰기") and hasSetTextAction()).assertExists()
                    tap("취소")
                    tap("작성 취소")
                }
            } finally {
                drafts.write(null)
                settings.setTheme(initialTheme)
            }
        }
    }

    @Test fun newScoreAfterBrowsingCzerny() {
        val landscape = ui.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val mode = if (landscape) AppMode.TABLET else AppMode.PHONE
        withScore(mode, listOf(score(1)), "Test study", existingFolder = "간추린 체르니 100") {
            find(hasText("악보") and hasClickAction()).performClick()
            find(hasText("악보 촬영")).performClick()
            find(hasText("저장 위치 · 프린트 악보")).performScrollTo().assertIsDisplayed()
            find(hasText("간추린 체르니 100") and hasClickAction()).performScrollTo().performClick()
            find(hasText("저장 위치 · 간추린 체르니 100")).assertExists()
            find(hasContentDescription("뒤로가기")).performClick()
            find(hasText("종이 악보 추가")).performClick()
            find(hasText("저장 위치 · 프린트 악보")).assertExists()
            find(hasText("간추린 체르니 100") and hasAnyAncestor(isDialog())).performClick()
            find(hasText("저장 위치 · 간추린 체르니 100")).assertExists()
            find(hasText("취소") and hasAnyAncestor(isDialog())).performClick()
        }
    }

    @Test fun recentBelongsToSelectedDirectory() {
        val landscape = ui.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val mode = if (landscape) AppMode.TABLET else AppMode.PHONE
        withScore(mode, listOf(score(1)), "Sonatine in G major", existingFolder = "프린트 악보") { title ->
            val latest = "최근 등록 · $title  (1쪽)"
            find(hasText(latest)).performScrollTo()
            find(hasText("간추린 체르니 100") and hasClickAction()).performScrollTo().performClick()
            find(hasText("간추린 체르니 1번 곡") and hasClickAction()).performScrollTo()
            capture("folder")
            ui.onNodeWithText(latest).assertDoesNotExist()
            ui.onNodeWithText(title).assertDoesNotExist()
            find(hasText("프린트 악보") and hasClickAction()).performScrollTo().performClick()
            find(hasText(latest)).performScrollTo().performClick()
            find(hasText("저장 폴더 · 프린트 악보")).assertIsDisplayed()
        }
    }

    /** 전용 AVD에서만 실행한다. 실제 Android 입력과 Window 프레임을 측정한다. */
    @Test fun benchmarkViewer() {
        val variant = args.getString("viewerBenchmark")
        assumeTrue(variant in listOf("baseline", "normal", "detail"))
        withScore(AppMode.TABLET) { title ->
            val instrument = InstrumentationRegistry.getInstrumentation()
            val activity = ui.activity
            val container = (activity.application as PianoFlowApplication).container
            find(hasText("최근 등록 · $title  (7쪽)")).performScrollTo().performClick()
            if (variant == "detail") container.diagnostics.detail(true)
            val clock = { android.os.SystemClock.elapsedRealtime() }
            val times = mutableListOf<Long>()
            repeat(6) { attempt ->
                val start = find(hasText("연습 시작")).performScrollTo()
                ui.waitForIdle()
                container.settingsRepository.setViewerMode("SCROLL")
                val before = clock()
                start.performClick()
                page(1)
                if (attempt > 0) times.add(clock() - before)
                if (attempt < 5) {
                    ui.onRoot().performTouchInput { click(center) }
                    find(hasText("종료") and hasClickAction()).performClick()
                    ui.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }
                }
            }
            val thread = android.os.HandlerThread("frame-probe").apply { start() }
            val frames = java.util.Collections.synchronizedList(mutableListOf<Long>())
            val dropped = java.util.concurrent.atomic.AtomicInteger()
            val listener = android.view.Window.OnFrameMetricsAvailableListener { _, metrics, missed ->
                frames.add(metrics.getMetric(android.view.FrameMetrics.TOTAL_DURATION))
                dropped.addAndGet(missed)
            }
            val window = activity.window
            val w = window.decorView.width
            val h = window.decorView.height
            ui.runOnUiThread { window.addOnFrameMetricsAvailableListener(listener, android.os.Handler(thread.looper)) }
            try {
                repeat(6) { index ->
                    val y = if (index < 3) h * 4 / 5 else h / 5
                    val input = "input swipe ${w / 2} $y ${w / 2} ${h - y} 700"
                    android.os.ParcelFileDescriptor.AutoCloseInputStream(
                        instrument.uiAutomation.executeShellCommand(input)
                    ).use { it.readBytes() }
                    ui.waitForIdle()
                    if (index == 2) check((2..7).any {
                        ui.onNodeWithContentDescription("악보 ${it}쪽").isDisplayed()
                    })
                }
            } finally {
                ui.runOnUiThread { window.removeOnFrameMetricsAvailableListener(listener) }
                thread.quitSafely()
                thread.join(2000)
            }
            val ms = frames.sorted().map { it / 1000000.0 }
            check(ms.size >= 10)
            val line = "variant=$variant openMs=$times frames=${ms.size} missing=$dropped " +
                "p50=${ms[ms.size / 2]} p95=${ms[ms.size * 95 / 100]}"
            File(activity.cacheDir, "viewer-perf-$variant.txt").writeText(line)
            if (variant == "detail") {
                val text = container.diagnostics.snapshot().text()
                for (event in listOf("SCROLL_START", "SCROLL_SAMPLE", "SCROLL_END", "DRAG", "heapMiB=")) {
                    check(event in text) { "Missing $event" }
                }
                container.diagnostics.detail(false)
            }
            ui.onRoot().performTouchInput { click(center) }
            find(hasText("종료") and hasClickAction()).performClick()
        }
    }

    @Test fun detailedLoggingAndClear() {
        assumeTrue(args.getString("scoreGestures") == "true")
        val app = (ui.activity.application as PianoFlowApplication).container
        check(!app.syncAuth.isSignedIn())
        fun settings() {
            find(hasContentDescription("설정") and hasClickAction()).performClick()
            find(hasText("앱 정보") and hasClickAction()).performScrollTo().performClick()
        }
        fun tap(text: String) = find(hasText(text) and hasClickAction()).performScrollTo().performClick()
        withScore(AppMode.TABLET) { title ->
            settings()
            find(hasContentDescription("상세 진단 전환")).performScrollTo().performClick()
            check(app.diagnostics.detailed())
            if (ui.activity.resources.configuration.screenWidthDp < 600) {
                ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
                find(hasText("앱 정보") and hasClickAction())
            }
            ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
            find(hasText("최근 등록 · $title  (7쪽)")).performScrollTo().performClick()
            tap("연습 시작")
            page(1)
            pinch(true)
            pinch(false)
            ui.onRoot().performTouchInput { click(center) }
            find(hasText("종료")).performClick()
            ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
            find(hasText("연습 시작"))
            ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
            settings()
            val text = app.diagnostics.snapshot().text()
            listOf("TOUCH x=50%", "MULTITOUCH", "ZOOM_START", "ZOOM_END", "TAP_MENU", "SCREEN practice_viewer",
                "IMAGE_READY", "PRACTICE_SAVE OK", "heapMiB=").forEach {
                check(it in text) { "Missing $it · " + text.lines().filter { line -> "PRACTICE_" in line } }
            }
            tap("기록 지우기")
            find(hasText("지우기") and hasAnyAncestor(isDialog())).performClick()
            find(hasText("기기의 진단 기록을 지웠어요."))
            check(!app.diagnostics.detailed())
            check("TOUCH" !in app.diagnostics.snapshot().text())
            check(app.diagnosticStore.history().isEmpty())
        }
    }

    @Test fun phonePreviewAndDetails() = withScore(AppMode.PHONE) { title ->
        find(hasText("최근 등록 · $title  (7쪽)")).performScrollTo().performClick()
        find(hasContentDescription("1쪽")).performScrollTo()
        val previews = find(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange) and
            hasAnyDescendant(hasText("1쪽 교체")))
        val row = ui.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange) and
            hasAnyDescendant(hasText("쪽 교체", substring = true)))
        previews.performTouchInput { swipeLeft() }
        repeat(2) { row.performTouchInput { swipeLeft() } }
        find(hasContentDescription("7쪽")).assertIsDisplayed()
        capture("phone-last")
        repeat(3) { row.performTouchInput { swipeRight() } }
        find(hasContentDescription("1쪽")).assertIsDisplayed()
        repeat(3) { ui.onRoot().performTouchInput { swipeUp() } }
        ui.onNodeWithText("곡 삭제").assertIsDisplayed()
        repeat(5) { ui.onRoot().performTouchInput { swipe(center.copy(y = height * .23f), center.copy(y = height * .84f), 300) } }
        find(hasContentDescription("1쪽")).assertIsDisplayed()
        capture("phone-first")
    }

    @Test fun viewerModesAndPosition() = verifyReadingModes(AppMode.TABLET)

    @Test fun phoneViewerModesAndPosition() = verifyReadingModes(AppMode.PHONE)

    private fun verifyReadingModes(mode: AppMode) = withScore(mode) { title ->
        val landscape = ui.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val phone = mode == AppMode.PHONE
        val enter = if (phone) "전체 화면 악보 보기" else "연습 시작"
        val source = if (phone) hasText("최근 등록 · $title  (7쪽)")
            else hasText(title) and hasText("7쪽") and hasClickAction()
        find(source).performScrollTo().performClick()
        find(hasText(enter)).performScrollTo().performClick()
        page(1).performTouchInput { click(center) }
        if (phone) find(hasText("시작") and hasClickAction()).performClick()
        find(hasText("보기 방식")).performClick()
        find(hasText("세로 연속")).performClick()
        find(hasText("세로 연속")).assertIsDisplayed()
        page(1).performTouchInput { click(center) }
        ui.onRoot().performTouchInput { swipe(center.copy(y = height * .78f), center.copy(y = height * .22f), 520) }
        capture("continuous")
        repeat(28) {
            if (!ui.onNodeWithContentDescription("악보 7쪽").isDisplayed())
                ui.onRoot().performTouchInput { swipe(center.copy(y = height * .8f), center.copy(y = height * .15f), 300) }
        }
        capture("scroll-check")
        page(7)
        repeat(4) { ui.onRoot().performTouchInput { swipe(center.copy(y = height * .8f), center.copy(y = height * .15f), 300) } }
        capture("continuous-last")
        ui.onRoot().performTouchInput { click(center) }
        find(hasText("세로 연속")).performClick()
        find(hasText("한 쪽씩")).performClick()
        page(7)
        find(hasText("7 / 7")).assertIsDisplayed()
        find(hasContentDescription("이전 페이지")).performClick()
        page(6)
        find(hasText("한 쪽씩")).performClick()
        find(hasText("두 쪽 펼침")).performClick()
        page(6)
        if (landscape) page(5)
        capture("mode-spread")
        find(hasText("종료")).performClick()
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        find(hasText(enter)).performScrollTo().performClick()
        page(6)
        if (landscape) page(5)
    }

    private fun pinch(expand: Boolean) {
        page(1).performTouchInput {
            val start = if (expand) 0.10f else 0.32f
            val end = if (expand) 0.26f else 0.05f
            val halfSpan = Offset(width * start, 0f)
            down(0, center - halfSpan)
            down(1, center + halfSpan)
            for (step in 1..12) {
                val delta = Offset(width * (start + (end - start) * step / 12), 0f)
                updatePointerTo(0, center - delta)
                updatePointerTo(1, center + delta)
                move()
            }
            up(1)
            up(0)
        }
    }

    @Test fun bookmarksLoopPedalAndScroll() = withScore(AppMode.PHONE) { title ->
        find(hasText("최근 등록 · $title  (7쪽)")).performScrollTo().performClick()
        fun tap(label: String) {
            val node = find(hasText(label) and hasClickAction())
            if (!node.isDisplayed()) node.performScrollTo()
            node.performClick()
        }
        tap("전체 화면 악보 보기")
        page(1).performTouchInput { click(center) }
        tap("시작")
        tap("보기 방식")
        tap("한 쪽씩")
        tap("악보 도구")
        find(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("Bar 8")
        tap("현재 쪽 저장")
        find(hasText("1쪽 · Bar 8")).assertExists()
        tap("필기층")
        ui.onAllNodesWithText("선택").onLast().performClick()
        tap("넘김")
        ui.onAllNodes(hasSetTextAction() and hasAnyAncestor(isDialog()))[1].performTextReplacement("2")
        tap("반복 시작")
        fun pedal(code: Int) {
            ui.waitForIdle()
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(code)
        }
        pedal(android.view.KeyEvent.KEYCODE_PAGE_DOWN)
        page(2)
        pedal(android.view.KeyEvent.KEYCODE_PAGE_DOWN)
        page(1)
        pedal(android.view.KeyEvent.KEYCODE_PAGE_UP)
        page(2)
        tap("악보 도구")
        tap("1쪽 · Bar 8")
        page(1)
        tap("악보 도구")
        tap("넘김")
        tap("반복 해제")
        tap("악보 도구")
        tap("넘김")
        tap("자동 스크롤 시작")
        val first = page(1).fetchSemanticsNode().positionInRoot.y
        ui.waitUntil(6000) { page(1).fetchSemanticsNode().positionInRoot.y < first - 12f }
        if (args.getString("captureScore") == "true") capture("scrolling")
        ui.onRoot().performTouchInput { click(center) }
        tap("악보 도구")
        tap("쪽 편집")
        tap("자동 여백 제거")
        tap("90° 회전")
        find(hasContentDescription("편집 미리보기")).assertExists()
        tap("이 쪽에 적용")
        page(1)
        val container = (ui.activity.application as PianoFlowApplication).container
        ui.waitUntil(6000) {
            runBlocking {
                val song = container.study.state.first().songs.single { it.title == title }
                container.cloud.rows.first().any { it.song == song.id && it.kind == "pageVersions" }
            }
        }
        tap("종료")
    }

    @Test fun taskFromPhoneToTimer() = withScore(AppMode.PHONE) { title ->
        val app = (ui.activity.application as PianoFlowApplication).container
        find(hasText("최근 등록 · $title  (7쪽)")).performScrollTo().performClick()
        fun tap(text: String) {
            val node = find(hasText(text) and hasClickAction())
            if (!node.isDisplayed()) node.performScrollTo()
            node.performClick()
        }
        find(hasText("구간 추가") and hasClickAction()).performScrollTo().assertIsDisplayed().performClick()
        val fields = ui.onAllNodes(hasSetTextAction() and hasAnyAncestor(isDialog()))
        ui.waitUntil(5000) { fields.fetchSemanticsNodes().size == 4 }
        fields[0].performTextInput("Bars 9-16")
        tap("오른손")
        fields[1].performTextReplacement("3")
        tap("저장")
        tap("구간 선택")
        find(hasText("선택한 구간", substring = true)).assertExists()
        tap("시작")
        tap("성공 0 +")
        tap("실패 0 +")
        if (args.getString("captureScore") == "true") capture("practice")
        tap("휴식")
        tap("연습 재개")
        tap("실제 기록")
        tap("어려움")
        tap("확인")
        tap("종료")
        ui.waitUntil(6000) {
            val state = runBlocking { app.study.state.first() }
            val song = state.songs.single { it.title == title }
            state.exercises.any { it.song == song.id && it.outcome.count == 2 && it.outcome.difficult &&
                it.title == "Bars 9-16" && it.hand == "오른손" && it.goal == 3 }
        }
        if (args.getString("captureScore") == "true") capture("record")
        tap("3쪽 열기")
        page(3)
    }

    @Test fun zoomPanThenTurn() = withScore(AppMode.TABLET) { title ->
        val landscape = ui.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val step = if (landscape) 2 else 1
        find(hasText(title) and hasText("7쪽") and hasClickAction()).performScrollTo().performClick()
        find(hasText("연습 시작")).performScrollTo().performClick()
        page(1)
        if (landscape) page(2)
        val fit = capture("fit")
        // 원래 배율에서 위아래로 밀어도 페이지가 바뀌거나 도구가 열리지 않아야 한다.
        for (x in listOf(0.8f, 0.5f)) {
            page(1).performTouchInput {
                swipe(Offset(width * x, height * 0.75f), Offset(width * x, height * 0.25f), 400)
            }
            page(1)
            ui.onNodeWithText("종료").assertDoesNotExist()
        }
        // 펼침에서는 오른쪽 페이지의 바깥쪽을 눌러야 다음 장으로 넘어간다.
        page(step).performTouchInput { click(Offset(width * 0.8f, center.y)) }
        page(1 + step).performTouchInput { click(Offset(width * 0.2f, center.y)) }
        page(1)
        pinch(true)
        fun markerCount(bitmap: Bitmap, color: Int): Int {
            val w = if (landscape) bitmap.width / 2 else bitmap.width
            val pixels = IntArray(w * bitmap.height)
            bitmap.getPixels(pixels, 0, w, 0, 0, w, bitmap.height)
            return pixels.count { it == color }
        }
        val initial = markerCount(fit, Color.RED)
        check(initial > 0 && markerCount(capture("zoom"), Color.RED) == 0)
        fun corner(name: String, color: Int, dx: Float, dy: Float) {
            repeat(4) {
                page(1).performTouchInput {
                    val offset = Offset(width * dx * 0.32f, height * dy * 0.32f)
                    swipe(center - offset, center + offset, 330)
                }
            }
            check(markerCount(capture(name), color) > initial * 2) { "확대한 악보의 $name 모서리가 보이지 않습니다." }
        }
        corner("bottom-right", Color.MAGENTA, -1f, -1f)
        corner("bottom-left", Color.GREEN, 1f, 0f)
        corner("top-left", Color.RED, 0f, 1f)
        corner("top-right", Color.BLUE, -1f, 0f)
        page(1).performTouchInput { click(center) }
        find(hasText("종료")).assertIsDisplayed()
        page(1).performTouchInput { click(center) }
        pinch(false)
        check(markerCount(capture("reset"), Color.RED) == initial)
        page(1).performTouchInput { swipeRight() }
        page(1)
        for (i in 1 until 7 step step) {
            ui.onRoot().performTouchInput { swipeLeft() }
            page(i + step)
        }
        ui.onRoot().performTouchInput { swipeLeft() }
        page(7)
        capture("last")
        for (i in 7 downTo 2 step step) {
            ui.onRoot().performTouchInput { swipeRight() }
            page(i - step)
        }
        page(1)
        capture("returned")
    }
}
