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
        // ZIP에도 앱 보관함 대신 이번 실행 전용 Room DB와 합성 파일만 넣는다.
        val ctx = object : ContextWrapper(app) {
            override fun getFilesDir() = root
            override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
            override fun getDatabasePath(name: String) = app.getDatabasePath("study-test-$key.db")
            override fun getExternalFilesDir(type: String?) = root
        }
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
        val device = if (step == 1 || step == 3) "phone" else "tablet"
        val deviceId = java.util.UUID.nameUUIDFromBytes((key + device).toByteArray()).toString()
        val trace = com.example.littlestar.core.util.AppDiagnostics().apply { detail(true) }
        val sync = SyncEngine(db, files, recordings, store, DeviceProfile(deviceId, device), trace)
        val cloud = sync.cloud
        val backup = BackupManager(ctx, source = db)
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
                val replace = ReplaceSheetPagesUseCase(sheets, files, cloud.history)
                if (step == 1) {
                    if (bridge) replace(id, listOf(image(Color.BLACK), image(Color.RED), image(Color.BLUE)))
                    if (!bridge) {
                        val previous = requireNotNull(db.sheetMusicDao().getByNumber(2)).id
                        check(study.editRoutine(null, previous, 10))
                        check(study.editRoutine(previous, id))
                        study.notebook.save(Exercise(0, EntryType.ROUTINE_START, "처음부터 연습", id = "routine-start"))
                    } else check(study.editRoutine(null, id, 10))
                    study.change(id) { it.copy(bpm = 75, targetBpm = 110, hand = "왼손", repetitions = 5) }
                    study.notebook.save(Exercise(id, EntryType.TASK, "9~16마디", hand = "왼손", page = 2, goal = 5, targetBpm = 95))
                    study.notebook.save(Exercise(id, EntryType.QUESTION, "왼손 운지"))
                    study.notebook.save(Exercise(id, EntryType.BOOKMARK, "9마디", page = 2))
                    if (store is FirebaseSyncStore) {
                        // 빠른 기기 직후 느린 기기에서 쓴 문서도 다음 커서에 들어와야 한다.
                        store.upsert("probe", "ahead", mapOf("updatedAt" to 9999999999999L))
                        val ahead = store.pull("probe", 0).single()
                        store.upsert("probe", "behind", mapOf("updatedAt" to 1L))
                        check(store.pull("probe", ahead.updatedAt).single().remoteId == "behind")
                    }
                    study.changeGoal { it.copy(type = GoalType.BOTH, minutes = 45) }
                    if (bridge) {
                        study.saveLesson(1000L, 21000L, "연결", listOf(LessonItem(id, song.title, Stage.CHECK, "legato", "3~8마디")))
                    } else {
                        val inbox = LessonInbox(ctx, db, study, files, ScorePdf(app), cloud, { true }) {}
                        val data = lessonZip("""{"version":1,"id":"${java.util.UUID.randomUUID()}",
                            "date":"2025-01-03","next":"2025-01-12","note":"연결",
                            "songs":[{"czerny":3,"stage":"검사 준비","feedback":"legato","homework":"3~8마디","pdf":"three.pdf"}],
                            "week":["하농","왼손","오른손","양손","느리게","연결","점검"]}""",
                            "three.pdf" to lessonScore(Color.BLACK, Color.RED, Color.BLUE))
                        inbox.apply(inbox.preview({ data.inputStream() }))
                    }
                    val pen = Brush.createWithColorIntArgb(StockBrushes.pressurePen(), Color.RED, 5f, 0.1f)
                    val samples = MutableStrokeInputBatch()
                        .add(InputToolType.STYLUS, 20f, 55f, 0L)
                        .add(InputToolType.STYLUS, 80f, 35f, 35L)
                    InkStorage(ctx).saveStrokes(id, 2, listOf(InkMark(Stroke(pen, samples), 0f, 0f, 200f, 300f, layer = 2)))
                }
                val pieceTitle = "Sonatina in G Major"
                if (!bridge && step == 1) {
                    // 구버전에서 체르니에 잘못 저장된 일반 악보를 재현한다.
                    SaveScannedSheetUseCase(sheets, files)(pieceTitle, null, song.directoryId, listOf(image(Color.BLUE)))
                }
                if (!bridge && step == 3) {
                    // 태블릿의 폴더 이동을 받기 전에 휴대폰에서 같은 곡의 메모를 편집한다.
                    val piece = db.sheetMusicDao().getAllOnce().single { it.title == pieceTitle }
                    sheets.updateLessonNote(piece.id, "손목 힘 빼기")
                }
                if (step == 1) cloud.position(id, 1)
                if (step == 3) {
                    study.change(id) { it.copy(assignment = "5~9마디", section = "A") }
                    val before = sheets.observePages(id).first()
                    check(replace.replaceOne(before[1], image(Color.GREEN)))
                    check(!replace.replaceOne(before[1], image(Color.WHITE)))
                    val after = sheets.observePages(id).first()
                    check(before[0] == after[0] && before[2] == after[2] && before[1].id == after[1].id)
                }
                val result = sync.sync(full = step == 3)
                check(result.success) { result.error.orEmpty() }
                if (!bridge) {
                    val piece = db.sheetMusicDao().getAllOnce().single { it.title == pieceTitle }
                    val printId = db.sheetDirectoryDao().getAllOnce().single { it.name == "프린트 악보" }.id
                    check(piece.czernyNumber == null && piece.directoryId == if (step!! <= 2) song.directoryId else printId)
                    val page = sheets.observePages(piece.id).first().single()
                    check(files.toFile(page.filePath).readBytes().contentEquals(image(Color.BLUE)))
                    if (step == 3 || step == 4) check(piece.lessonNote == "손목 힘 빼기")
                    if (step == 2) {
                        sheets.moveSheet(piece.id, printId)
                        check(sync.sync().success)
                        check(sheets.getSheet(piece.id)?.directoryId == printId)
                    }
                }
                val report = trace.snapshot().text()
                check("왼손 운지" !in report && "legato" !in report && key !in report)
                if (!bridge && (step == 1 || step == 2)) {
                    val ref = requireNotNull(db.syncDao().linkForLocal("sheet_music", id))
                    check(ref.remoteId !in report)
                    val digest = java.security.MessageDigest.getInstance("SHA-256")
                        .digest("LittleStar/sheet/${ref.remoteId}".toByteArray())
                    val match = (java.nio.ByteBuffer.wrap(digest).long ushr 24).toString(16)
                    val event = if (step == 1) "SHEET_UP" else "SHEET_DOWN"
                    check("$event match=$match " in report)
                }
                val state = study.state.first()
                check(db.syncDao().rows("pending").isEmpty())
                check(db.syncDao().rows("devices").size == if (step == 1) 1 else 2)
                val resume = db.syncDao().rows("practicePosition").single()
                check(resume.song == id && org.json.JSONObject(resume.payload).getInt("index") == if (step!! <= 2) 1 else 2)
                val task = state.exercises.forSong(id, EntryType.TASK).single()
                check(task.page == 2 && task.targetBpm == 95 && task.hand == "왼손")
                check(state.exercises.forSong(id, EntryType.QUESTION).single().title == "왼손 운지")
                check(state.exercises.forSong(id, EntryType.BOOKMARK).single().page == 2)
                check("왼손 운지" !in state.coachReport())
                check("왼손 운지" in state.coachReport(true))
                check("9~16마디" in state.coachReport() && "95 BPM" in state.coachReport())
                check(cloud.inspect().contains("확인 필요 0쪽"))
                check(state.goal.minutes == 45 && state.goal.type == GoalType.BOTH)
                val active = state.current.single()
                check(active.id == id && active.plan.stage == Stage.CHECK)
                check(active.plan.minutes == 10 && active.plan.position == 10)
                if (!bridge) check(state.songs.single { it.sheet.czernyNumber == 2 }.plan.let {
                    it.stage == Stage.WORK && !it.inRoutine
                })
                check(state.lessons.single().items.single().assignment == "3~8마디")
                if (!bridge) {
                    check(state.exercises.single { it.type == EntryType.ROUTINE_START }.id == "routine-start")
                    val lesson = state.lessons.single()
                    check(lesson.week.size == 7 && lesson.week[0] == "하농" && lesson.week[6] == "점검")
                    check(lesson.nextDay == java.time.LocalDate.parse("2025-01-12").toEpochDay())
                }
                fun matches(data: ByteArray, color: Int): Boolean {
                    if (bridge || color == Color.GREEN) return data.contentEquals(image(color))
                    val bitmap = android.graphics.BitmapFactory.decodeByteArray(data, 0, data.size)
                    val pixel = bitmap.getPixel(1, 1)
                    bitmap.recycle()
                    return listOf(0, 8, 16).all { shift ->
                        kotlin.math.abs((pixel shr shift and 255) - (color shr shift and 255)) < 5
                    }
                }
                val pages = sheets.observePages(id).first()
                check(pages.size == 3)
                listOf(Color.BLACK, if (step!! > 2) Color.GREEN else Color.RED, Color.BLUE).forEachIndexed { i, color ->
                    val data = files.toFile(pages[i].filePath).readBytes()
                    check(matches(data, color)) { "page ${i+1} step $step" }
                }
                if (step == 2) {
                    if (store is FirebaseSyncStore) {
                        val signal = kotlinx.coroutines.CompletableDeferred<Boolean>()
                        val stop = store.listen(deviceId, { signal.complete(true) }, { signal.complete(false) })
                        try {
                            check(kotlinx.coroutines.withTimeout(12_000) { signal.await() })
                        } finally { stop() }
                    }
                    check(db.syncDao().rows("notice").any { it.payload.contains("레슨") })
                    cloud.position(id, 2)
                    study.change(id) { it.copy(section = "B") }
                    val repo = RoomPracticeRepository(db.practiceSessionDao())
                    val row = PracticeSession(0, id, 2000, 0, 74000, 60, "repeat", PracticeSessionStatus.COMPLETED,
                        lakeTrace = "748a68e0-f717-45cf-b47f-d635f382bf97|0:40000,52000:72000")
                    study.notebook.save(Exercise(0, EntryType.LAKE, "첫 겨울", id = "name-1970-01"))
                    check(study.claimLake("star-1970-01-01"))
                    check(!study.claimLake("star-1970-01-01"))
                    study.logSession(row.copy(id = repo.insertSession(row)), 80, task,
                        Outcome(success = 2, failed = 1, restSeconds = 12, difficulty = "어려움", bpm = 85))
                    val name = recordings.newRelativePath(id)
                    recordings.prepareFile(name).writeBytes(sample)
                    db.recordingDao().insert(RecordingEntity(sheetMusicId = id, fileName = name, durationSeconds = 1,
                        createdAt = 4000L, isRepresentative = true))
                    check(sync.sync().success)
                }
                if (step!! >= 3) {
                    check(state.current.single().plan.assignment == "5~9마디")
                    check(state.current.single().plan.section == "A")
                    check(db.syncDao().rows("conflicts").single().payload.contains("section"))
                    check(state.sessions.single().lakeTrace?.endsWith("0:40000,52000:72000") == true)
                    check(com.example.littlestar.domain.lake.lakeDays(state.sessions).single().net == 60_000L)
                    check(state.exercises.single { it.id == "name-1970-01" }.title == "첫 겨울")
                    check(!study.claimLake("star-1970-01-01"))
                    check(state.sessions.single().bpm == 85)
                    check(state.sessions.single().hand == "왼손" && state.sessions.single().repetitions == 3)
                    val practice = state.exercises.forSong(id, EntryType.RESULT).single()
                    check(practice.goal == 5 && practice.outcome.restSeconds == 12 && practice.task == task.id)
                    check(state.exercises.hardest() == "9~16마디")
                    check(state.current.single().plan.bpm == 85)
                    val audio = state.recordings.single()
                    check(audio.sheetMusicId == id && audio.isRepresentative)
                    check(recordings.toFile(audio.fileName).readBytes().contentEquals(sample))
                }
                check(ink.exists())
                val mark = InkStorage(ctx).loadStrokes(id, 2).single()
                check(mark.layer == 2 && mark.width == 200f && mark.height == 300f && mark.stroke.inputs.size == 2)
                if (step == 3) {
                    cloud.backup(backup)
                    check(db.syncDao().rows("backups").size == 1)
                }
                if (step == 4) {
                    val version = db.syncDao().rows("pageVersions").single()
                    val compared = cloud.compare(version)
                    check(compared.first!!.contentEquals(image(Color.GREEN)))
                    check(matches(compared.second, Color.RED))
                    cloud.restoreVersion(version)
                    val restored = sheets.observePages(id).first()[1]
                    check(files.toFile(restored.filePath).readBytes().contentEquals(compared.second))
                    check(InkStorage(ctx).loadStrokes(id, 2).single().stroke.inputs.size == 2)
                    cloud.choose(db.syncDao().rows("conflicts").single(), true)
                    check(study.get(id).section == "B")
                    check(sync.sync(song = id).success)
                    run {
                        val archive = db.syncDao().rows("backups").single()
                        val validation = File(root, "check.zip")
                        cloud.downloadBackup(archive, validation)
                        check(validation.length() > 0)
                        validation.delete()
                        cloud.backup(backup)
                        val newer = db.syncDao().rows("backups").first { it.id != archive.id }
                        cloud.remove(listOf(newer))
                        check(db.syncDao().rows("backups").single().id == archive.id)
                    }
                }
                val again = sync.sync()
                check(again.success && again.pushed == 0 && again.pulled == 0) { again.toString() }
                if (step == 4) {
                    var prepared = false
                    cloud.restoreBackup(db.syncDao().rows("backups").single(), backup) { prepared = true }
                    check(prepared && File(root, BackupManager.BACKUP_FILE_NAME).length() > 0)
                    val restored = Room.databaseBuilder(app, PianoFlowDatabase::class.java, "study-test-$key.db").build()
                    try {
                        val restoredSong = requireNotNull(restored.sheetMusicDao().getByNumber(3))
                        val page = restored.sheetPageDao().getForSheetOnce(restoredSong.id)[1]
                        check(files.toFile(page.filePath).readBytes().contentEquals(image(Color.GREEN)))
                        check(restored.studyDao().plan(restoredSong.id)?.plan?.section == "A")
                        if (!bridge) check(restored.studyDao().lessons().first().single().lesson.week.lines().last() == "점검")
                        check(restored.practiceSessionDao().getAllOnce().single().bpm == 85)
                        check(InkStorage(ctx).loadStrokes(restoredSong.id, 2).single().stroke.inputs.size == 2)
                    } finally { restored.close() }
                }
            }
        } finally {
            db.close()
            local?.delete()
            if (step == 3 || step == 4) {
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
