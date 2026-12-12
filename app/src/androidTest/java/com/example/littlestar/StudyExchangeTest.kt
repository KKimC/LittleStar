package com.example.littlestar

import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Color
import androidx.ink.brush.Brush
import androidx.ink.brush.InputToolType
import androidx.ink.brush.StockBrushes
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.littlestar.data.local.PianoFlowDatabase
import com.example.littlestar.data.local.SeedData
import com.example.littlestar.data.local.entity.SheetDirectoryEntity
import com.example.littlestar.data.local.entity.SheetMusicEntity
import com.example.littlestar.data.local.entity.RecordingEntity
import com.example.littlestar.data.repository.*
import com.example.littlestar.data.storage.*
import com.example.littlestar.data.sync.*
import com.example.littlestar.domain.model.*
import com.example.littlestar.domain.usecase.*
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.storage.FirebaseStorage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File

/** 전용 AVD 두 대의 앱 DB와 분리된 테스트 DB. 단계 1과 3은 휴대폰, 2와 4는 태블릿이다. */
@RunWith(AndroidJUnit4::class)
class StudyExchangeTest {
    @Test fun exchange() {
        val args = InstrumentationRegistry.getArguments()
        val step = args.getString("studyStep")?.toIntOrNull()
        assumeTrue(step in 1..4)
        val key = requireNotNull(args.getString("studyPair")).also { require(it.matches(Regex("[a-z0-9]+"))) }
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(app.cacheDir, "exchange-$key")
        val ctx = object : ContextWrapper(app) { override fun getFilesDir() = root }
        val db = Room.databaseBuilder(app, PianoFlowDatabase::class.java, "study-test-$key.db").build()
        val bridge = args.getString("studyTransport") == "browser"
        val project = "demo-littlestar"
        val local = if (bridge) null else FirebaseApp.initializeApp(app, FirebaseOptions.Builder()
            .setApplicationId("1:123456789:android:0000000000000000")
            .setProjectId(project).setApiKey("fake-local").setStorageBucket("$project.appspot.com").build(), "study-$key")
        val auth = local?.let {
            FirebaseFirestore.getInstance(it).useEmulator("127.0.0.1", 18080)
            FirebaseStorage.getInstance(it).useEmulator("127.0.0.1", 19199)
            FirebaseAuth.getInstance(it).apply { useEmulator("127.0.0.1", 19099) }
        }
        val files = SheetFileStorage(ctx)
        val sheets = RoomSheetRepository(db.sheetDirectoryDao(), db.sheetMusicDao(), db.sheetPageDao())
        val study = StudyRepository(db, sheets, RoomPracticeRepository(db.practiceSessionDao()), PracticeGoal()) {}
        val recordings = RecordingFileStorage(ctx)
        val store = if (bridge) BrowserTestStore(key) else FirebaseSyncStore(app, requireNotNull(local))
        val sync = SyncEngine(db, files, recordings, store)
        // 음성 대신 합성한 1초짜리 무음 WAV를 전송해 녹음 메타데이터와 원본 바이트를 검증한다.
        val sample = java.nio.ByteBuffer.allocate(8044).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt(8036).put("WAVEfmt ".toByteArray()).putInt(16)
            putShort(1).putShort(1).putInt(8000).putInt(8000).putShort(1).putShort(8)
            put("data".toByteArray()).putInt(8000).put(ByteArray(8000) { 0x80.toByte() })
        }.array()
        fun image(color: Int): ByteArray {
            val b = Bitmap.createBitmap(200, 300, Bitmap.Config.ARGB_8888)
            b.eraseColor(color)
            return ByteArrayOutputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it); it.toByteArray() }
        }
        try {
            runBlocking {
                if (auth != null) {
                    val email = "$key@example.test"
                    if (step == 1) auth.createUserWithEmailAndPassword(email, "emulator-only").await()
                    else auth.signInWithEmailAndPassword(email, "emulator-only").await()
                    if (step == 1 || step == 2) SeedData.seed(db)
                    check(db.sheetMusicDao().getAllOnce().count { it.czernyNumber != null } == 30)
                } else if (step == 1 || step == 2) {
                    // 운영 검사는 새 테스트 DB에 단 한 곡만 생성한다. 두 AVD의 로컬 ID도 다르게 한다.
                    val folder = db.sheetDirectoryDao().insert(SheetDirectoryEntity(
                        id = step.toLong(), name = "QA-$key", sortOrder = 1))
                    db.sheetMusicDao().insert(SheetMusicEntity(
                        id = step * 10L, title = "QA-3", composer = null, directoryId = folder,
                        czernyNumber = 3, lessonNote = null, createdAt = 1L, updatedAt = 1L))
                }
                val song = requireNotNull(db.sheetMusicDao().getByNumber(3))
                val id = song.id
                val ink = files.toFile("sheets/sheet-$id/page-002-ink.dat")
                val replace = ReplaceSheetPagesUseCase(sheets, files)
                if (step == 1) {
                    replace(id, listOf(image(Color.BLACK), image(Color.RED), image(Color.BLUE)))
                    study.change(id) { it.copy(bpm = 75, targetBpm = 110, hand = "왼손", repetitions = 5) }
                    study.changeGoal { it.copy(type = GoalType.BOTH, minutes = 45) }
                    study.saveLesson(1000L, 21000L, "연결", listOf(LessonItem(id, song.title, Stage.CHECK, "legato", "3~8마디")))
                    val pen = Brush.createWithColorIntArgb(StockBrushes.pressurePen(), Color.RED, 5f, 0.1f)
                    val samples = MutableStrokeInputBatch()
                        .add(InputToolType.STYLUS, 20f, 55f, 0L)
                        .add(InputToolType.STYLUS, 80f, 35f, 35L)
                    InkStorage(ctx).saveStrokes(id, 2, listOf(InkMark(Stroke(pen, samples), 0f, 0f, 200f, 300f)))
                }
                if (step == 3) {
                    val before = sheets.observePages(id).first()
                    check(replace.replaceOne(before[1], image(Color.GREEN)))
                    check(!replace.replaceOne(before[1], image(Color.WHITE)))
                    val after = sheets.observePages(id).first()
                    check(before[0] == after[0] && before[2] == after[2] && before[1].id == after[1].id)
                }
                val result = sync.sync(full = step == 3)
                check(result.success) { result.error.orEmpty() }
                val state = study.state.first()
                check(state.goal.minutes == 45 && state.goal.type == GoalType.BOTH)
                check(state.current.single().plan.stage == Stage.CHECK)
                check(state.lessons.single().items.single().assignment == "3~8마디")
                val pages = sheets.observePages(id).first()
                check(pages.size == 3)
                listOf(Color.BLACK, if (step!! > 2) Color.GREEN else Color.RED, Color.BLUE).forEachIndexed { i, color ->
                    val data = files.toFile(pages[i].filePath).readBytes()
                    check(data.contentEquals(image(color))) { "page ${i+1} step $step" }
                }
                if (step == 2) {
                    val repo = RoomPracticeRepository(db.practiceSessionDao())
                    val row = PracticeSession(0, id, 2000, 0, 62000, 60, "repeat", PracticeSessionStatus.COMPLETED)
                    study.logSession(row.copy(id = repo.insertSession(row)), 85)
                    val name = recordings.newRelativePath(id)
                    recordings.prepareFile(name).writeBytes(sample)
                    db.recordingDao().insert(RecordingEntity(sheetMusicId = id, fileName = name, durationSeconds = 1,
                        createdAt = 4000L, isRepresentative = true))
                    check(sync.sync().success)
                }
                if (step!! >= 3) {
                    check(state.sessions.single().bpm == 85)
                    check(state.sessions.single().hand == "왼손")
                    check(state.current.single().plan.bpm == 85)
                    val audio = state.recordings.single()
                    check(audio.sheetMusicId == id && audio.isRepresentative)
                    check(recordings.toFile(audio.fileName).readBytes().contentEquals(sample))
                }
                check(ink.exists())
                val mark = InkStorage(ctx).loadStrokes(id, 2).single()
                check(mark.width == 200f && mark.height == 300f && mark.stroke.inputs.size == 2)
                val again = sync.sync()
                check(again.success && again.pushed == 0 && again.pulled == 0) { again.toString() }
            }
        } finally {
            db.close()
            local?.delete()
            if (bridge && (step == 3 || step == 4)) {
                val name = "study-test-$key.db"
                val lock = File(app.cacheDir, "$name.lck")
                check(app.deleteDatabase(name))
                // Room이 남기는 잠금 파일과 이번 실행에서 생성한 캐시만 정리한다.
                check(!lock.exists() || lock.delete())
                check(!root.exists() || root.deleteRecursively())
            }
        }
    }
}
