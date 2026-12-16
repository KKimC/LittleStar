package com.example.littlestar

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.littlestar.data.local.PianoFlowDatabase
import com.example.littlestar.data.local.SeedData
import com.example.littlestar.data.local.entity.SheetMusicEntity
import com.example.littlestar.data.repository.RoomPracticeRepository
import com.example.littlestar.data.repository.RoomSheetRepository
import com.example.littlestar.data.repository.StudyRepository
import com.example.littlestar.domain.model.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.CoroutineStart
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

/** 실제 각 기기의 Room에서 레슨과 숙제의 수명 주기를 검사한다. 일반 앱의 DB는 열지 않는다. */
@RunWith(AndroidJUnit4::class)
class StudyWorkflowTest {
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext, PianoFlowDatabase::class.java
    ).build()
    private val sheets = RoomSheetRepository(db.sheetDirectoryDao(), db.sheetMusicDao(), db.sheetPageDao())
    private val study = StudyRepository(db, sheets, RoomPracticeRepository(db.practiceSessionDao()), PracticeGoal()) {}

    @After fun close() = db.close()

    @Test fun stoppingThenLeavingScreenCommitsThePractice() = runBlocking {
        SeedData.seed(db)
        val screen = kotlinx.coroutines.Job()
        val owner = kotlinx.coroutines.CoroutineScope(coroutineContext + screen)
        val clock = com.example.littlestar.feature.practice.PracticeClock(1L,
            RoomPracticeRepository(db.practiceSessionDao()), owner, study, { null }) { _, _ -> }
        clock.start()
        // 종료 버튼을 누른 직후 화면을 닫으면 버튼의 코루틴은 취소된다.
        val leaving = launch(start = CoroutineStart.UNDISPATCHED) { clock.stop("완료") }
        screen.cancel()
        leaving.cancelAndJoin()
        screen.join()
        val saved = study.state.first().sessions.single()
        check(saved.status == PracticeSessionStatus.COMPLETED && saved.dailyMemo == "완료")
    }

    @Test fun timedTasksExcludeRestAndKeepActualCountOptional() = runBlocking {
        SeedData.seed(db)
        val song = 1L
        study.change(song) { it.copy(repetitions = 7, targetBpm = 110) }
        val clock = com.example.littlestar.feature.practice.PracticeClock(song, RoomPracticeRepository(db.practiceSessionDao()),
            this, study, { null }) { _, _ -> }
        clock.start()
        clock.stop()
        check(study.state.first().sessions.single().repetitions == null)
        val task = Exercise(song, EntryType.TASK, "9~16마디", goal = 3, targetBpm = 92, hand = "왼손")
        study.notebook.save(task)
        study.notebook.select(song, task)
        clock.start()
        clock.toggleRest()
        kotlinx.coroutines.delay(1200)
        clock.toggleRest()
        clock.record.value = Outcome(2, 1, "어려움", bpm = 85)
        clock.stop()
        val state = study.state.first()
        val log = state.exercises.single { it.task == task.id }
        check(log.actual == 85 && log.targetBpm == 92 && log.outcome.count == 3)
        check(log.seconds == 0 && log.outcome.restSeconds >= 1)
        check(state.sessions.single { it.section == task.title }.hand == "왼손")
        val removed = state.sessions.single { it.section == task.title }
        study.deleteSession(removed.id)
        check(study.state.first().exercises.none { it.task == task.id })
        val routine = Exercise(0, EntryType.HANON, "60,3,5", done = true, id = "hanon")
        study.notebook.save(routine)
        check(study.state.first().current.single().plan.number == 60)
        check(routine.hanonToday(routine.at.localDay().plusDays(4)) == listOf(3))
        check(routine.copy(done = false).hanonToday(state.today).size == 3)
    }

    @Test fun accountSpecificFilesPreferencesAndRoom() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val key = java.util.UUID.randomUUID().toString()
        val temp = java.io.File(app.cacheDir, key).apply { mkdirs() }
        val prefs = mutableSetOf<String>()
        val base = object : android.content.ContextWrapper(app) {
            override fun getFilesDir() = temp
            override fun getExternalFilesDir(type: String?) = temp
            override fun getDatabasePath(name: String) = temp.resolve(name)
            override fun getSharedPreferences(name: String, mode: Int): android.content.SharedPreferences {
                val local = "$key-$name"
                prefs += local
                return app.getSharedPreferences(local, mode)
            }
        }
        fun select(uid: String?) = com.example.littlestar.data.storage.LibraryContext.select(base, uid)
        try {
            check(select(null) === base)
            val a = select("a")
            val b = select("b")
            val guest = select(null)
            for ((index, context) in listOf(a, b, guest).withIndex()) {
                val db = Room.databaseBuilder(context, PianoFlowDatabase::class.java,
                    context.getDatabasePath("pianoflow.db").absolutePath).build()
                try {
                    check(db.syncDao().owner() == null)
                    db.syncDao().setState(com.example.littlestar.data.local.entity.SyncStateEntity("owner.$index", 1))
                } finally { db.close() }
                context.filesDir.resolve("song").writeText(index.toString())
                context.getSharedPreferences("practice_tools", 0).edit().putInt("test", index).apply()
            }
            for ((index, context) in listOf(select("a"), select("b"), select(null)).withIndex()) {
                check(context.filesDir.resolve("song").readText() == index.toString())
                check(context.getSharedPreferences("practice_tools", 0).getInt("test", -1) == index)
                val db = Room.databaseBuilder(context, PianoFlowDatabase::class.java,
                    context.getDatabasePath("pianoflow.db").absolutePath).build()
                try { check(db.syncDao().owner() == "owner.$index") } finally { db.close() }
            }
        } finally {
            prefs.forEach { app.deleteSharedPreferences(it) }
            temp.deleteRecursively()
        }
    }

    @Test fun onlyThirtyEtudesButKeepPriorWork() = runBlocking {
        SeedData.seed(db)
        val dao = db.sheetMusicDao()
        check(dao.getAllOnce().mapNotNull { it.czernyNumber }.sorted() == (1..30).toList())
        check(dao.getAllOnce().count { it.composer == "하농" } == 60)
        // 이전 버전에서 작성한 메모가 있는 31번과 사용하지 않은 32~40번
        for (n in 31..40) {
            dao.insert(SheetMusicEntity(title = "간추린 체르니 ${n}번 곡", composer = "카를 체르니",
                directoryId = 1, czernyNumber = n, lessonNote = if (n == 31) "손목" else null,
                createdAt = 1, updatedAt = 1))
        }
        val state = study.state.first()
        check(state.songs.count { it.plan.course == Course.CZERNY } == 30)
        check(state.nextNumber(state.byId.getValue(30L)) == null)
        val saved = state.songs.single { it.plan.archived }
        check(saved.sheet.lessonNote == "손목")
        check(state.songs.none { it.sheet.czernyNumber in 32..40 })
        study.change(saved.id) { it.copy(archived = false) }
        check(study.state.first().byId.getValue(saved.id).plan.visible)
        check(dao.getByNumber(31)?.lessonNote == "손목")
    }

    @Test fun migrateOldPracticeListWithoutChangingOrderOrTime() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val config = androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
            .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(12) {
                override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE practice_plan(stage TEXT, position INTEGER, minutes INTEGER)")
                    Stage.entries.forEachIndexed { index, stage ->
                        db.execSQL("INSERT INTO practice_plan VALUES(?, ?, ?)", arrayOf(stage.name, 100 - index, index))
                    }
                }
                override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, old: Int, new: Int) = Unit
            }).build()
        androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(config).use { helper ->
            val database = helper.writableDatabase
            com.example.littlestar.data.local.MIGRATION_12_13.migrate(database)
            database.query("SELECT stage, position, minutes, inRoutine FROM practice_plan ORDER BY minutes").use { rows ->
                Stage.entries.forEachIndexed { index, stage ->
                    check(rows.moveToNext() && rows.getString(0) == stage.name)
                    check(rows.getInt(1) == 100 - index && rows.getInt(2) == index)
                    check((rows.getInt(3) == 1) == stage.active)
                }
            }
        }
    }

    @Test fun swapFromUnorderedListIsAtomic() = runBlocking {
        SeedData.seed(db)
        for (id in 1L..3L) study.change(id) { it.copy(stage = Stage.WORK, inRoutine = true, minutes = 10) }
        study.change(4L) { it.copy(stage = Stage.PREVIEW, assignment = "오른손", minutes = 5) }
        check(!study.editRoutine(2L, 3L))
        check(!study.editRoutine(2L, -1L))
        check(study.state.first().current.map { it.id } == listOf(1L, 2L, 3L))
        check(study.editRoutine(2L, 4L))
        check(!study.editRoutine(2L, 5L))
        val state = study.state.first()
        check(state.current.map { it.id } == listOf(1L, 4L, 3L))
        check(state.current[1].plan.let { it.stage == Stage.PREVIEW && it.minutes == 10 && it.assignment == "오른손" })
        check(study.get(2L).let { !it.inRoutine && it.stage == Stage.WORK })
        check(study.editRoutine(4L, 4L, 0))
        check(study.state.first().current[1].plan.minutes == 0)
    }

    @Test fun newAssignmentAndReviewPreserveEarlierLessons() = runBlocking {
        SeedData.seed(db)
        val first = LessonItem(1, "체르니 1", Stage.AGAIN, "손목", "천천히")
        val next = LessonItem(2, "체르니 2", Stage.PREVIEW, "", "오른손")
        study.saveLesson(100, null, "지난주", listOf(first, next))
        check(study.state.first().current.isEmpty())
        check(study.editRoutine(null, 1L, 10))
        check(study.editRoutine(null, 2L, 10))
        study.move(2L, -1)
        check(study.state.first().current.map { it.id } == listOf(2L, 1L))
        study.saveLesson(200, 22222, "이번 주", listOf(first.copy(stage = Stage.PASS, feedback = "좋아요"),
            next.copy(stage = Stage.CHECK)))
        check(study.state.first().current.map { it.id } == listOf(2L, 1L))
        check(study.editRoutine(1L, null))
        study.change(2) { it.copy(trashedAt = 300) }
        check(study.state.first().current.isEmpty())
        study.change(2) { it.copy(trashedAt = null) }
        val state = study.state.first()
        check(state.current.single().plan.stage == Stage.CHECK)
        check(state.lessons.map { it.note } == listOf("이번 주", "지난주"))
        check(state.lessons.last().items == listOf(first, next))
        study.change(1) { it.copy(stage = Stage.REVIEW, archived = true) }
        check(study.state.first().current.single().id == 2L)
        study.change(1) { it.copy(archived = false) }
        check(study.state.first().current.single().id == 2L)
        check(study.editRoutine(null, 1L))
        check(study.state.first().current.size == 2)
        db.sheetMusicDao().deleteById(1)
        check(study.state.first().lessons.last().items.first() == first)
    }
}
