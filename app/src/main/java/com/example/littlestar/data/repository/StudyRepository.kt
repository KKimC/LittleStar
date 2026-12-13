package com.example.littlestar.data.repository

import com.example.littlestar.core.util.AppDiagnostics
import com.example.littlestar.core.util.AppDiagnostics.Operation
import androidx.room.withTransaction
import com.example.littlestar.data.sync.queue
import com.example.littlestar.data.local.PianoFlowDatabase
import com.example.littlestar.data.local.entity.*
import com.example.littlestar.domain.model.*
import com.example.littlestar.domain.repository.PracticeRepository
import com.example.littlestar.domain.repository.SheetRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.LocalDate
import java.util.UUID
import com.example.littlestar.domain.lake.*

/** 과제와 악보의 관계만 저장한다. 완료한 레슨은 독립적인 시점별 기록으로 남는다. */
class StudyRepository(
    private val db: PianoFlowDatabase,
    private val sheets: SheetRepository,
    private val practice: PracticeRepository,
    private val initialGoal: PracticeGoal,
    internal val diagnostics: AppDiagnostics = AppDiagnostics(),
    private val changed: () -> Unit,
) {
    private val dao = db.studyDao()
    val localFinish = MutableStateFlow<Long?>(null)
    val localLesson = MutableStateFlow<String?>(null)

    /** 현재 배치를 고정해 과거 날짜에 지금의 목표를 소급 적용하지 않는다. */
    suspend fun snapshotRoutine(songs: List<StudySong>, goal: PracticeGoal, at: Long) {
        val key = "routine-" + UUID.randomUUID()
        db.withTransaction {
            songs.forEachIndexed { index, song ->
                if (db.sheetMusicDao().getById(song.id) != null) {
                    notebook.write(Exercise(song.id, EntryType.LAKE, goal.type.name, task = key, at = at,
                        page = index + 1, goal = song.plan.minutes, seconds = goal.minutes * 60))
                    db.queue(song.id, "연습 시작 목표")
                }
            }
        }
        changed()
    }

    suspend fun checkpoint(row: PracticeSession): Long? = withContext(Dispatchers.IO) {
        val sessions = db.practiceSessionDao()
        val end = requireNotNull(row.endedAt)
        if (sessions.checkpoint(row.id, end, requireNotNull(row.durationSeconds), requireNotNull(row.lakeTrace)) == 0)
            return@withContext null
        val date = end.lakeDate()
        val prior = sessions.between(date.atStartOfDay(lakeZone).toInstant().toEpochMilli(), end + 1)
        val total = lakeDays(prior.map { it.toDomain() } + row.copy(status = PracticeSessionStatus.COMPLETED))
            .lastOrNull { it.date == date }?.net ?: 0L
        (60_000L - total).coerceAtLeast(0L)
    }

    suspend fun editMemo(id: Long, text: String) {
        db.withTransaction {
            val sessions = db.practiceSessionDao()
            val row = sessions.getById(id) ?: return@withTransaction
            val rev = (row.memoVersion?.substringBefore('-')?.toLongOrNull() ?: 0L) + 1
            sessions.update(row.copy(dailyMemo = text.trim().ifBlank { null },
                memoVersion = rev.toString().padStart(16, '0') + "-" + UUID.randomUUID()))
            db.queue(row.sheetMusicId, "연습 메모")
        }
        changed()
    }

    // 화면에 올리기 전에 확인 키를 예약한다. 원격 수신은 localFinish를 바꾸지 않는다.
    suspend fun claimLake(key: String): Boolean {
        val claimed = db.withTransaction {
            if (notebook.globalEntries().any { it.id == "seen-$key" }) return@withTransaction false
            notebook.write(Exercise(0, EntryType.LAKE, "", id = "seen-$key"))
            db.queue(0, "별빛 호수")
            true
        }
        if (claimed) changed()
        return claimed
    }
    val notebook = PracticeNotebook(db, changed)
    val goal = dao.goal().map { it?.goal ?: initialGoal }.distinctUntilChanged()
    val plans = dao.plans().map { rows -> rows.associate { it.sheetId to it.plan } }
    val lessons = dao.lessons().map { rows ->
        rows.map { (lesson, items) ->
            Lesson(lesson.id, lesson.date, lesson.nextDay, lesson.note, items.sortedBy { it.position }.map {
                LessonItem(it.sheetId, it.title, it.stage, it.feedback, it.assignment)
            }, lesson.week.lines().filter { it.isNotBlank() })
        }
    }
    private val clock = flow {
        while (true) {
            emit(LocalDate.now())
            delay(30_000)
        }
    }.distinctUntilChanged()
    private val library = combine(sheets.observeAllSheets(), sheets.observePageCounts(), plans) { rows, counts, plans ->
        val pages = counts.associate { it.sheetMusicId to it.count }
        rows.map { sheet -> StudySong(sheet, pages[sheet.id] ?: 0, plans[sheet.id] ?: sheet.defaultPlan()) }
    }
    private val records = db.recordingDao().observeAll().map { rows -> rows.map { it.toDomain() } }
    val state = combine(library, practice.observeAllSessions(), lessons, goal, records) { songs, sessions, history, goal, audio ->
        val used = sessions.map { it.sheetMusicId }.toSet() + audio.map { it.sheetMusicId }
        val visible = songs.filterNot { it.sheet.legacyCzerny() && it.pages == 0 && it.id !in used &&
            it.sheet.lessonNote.isNullOrBlank() && it.plan.updatedAt == 0L }
        StudyState(visible, sessions.filter { it.status == PracticeSessionStatus.COMPLETED }, history, goal, audio)
    }.combine(clock) { state, day -> state.copy(today = day) }
        .combine(notebook.entries) { state, entries ->
            val sessions = state.sessions.map { it.sheetMusicId to it.startedAt }.toSet()
            state.copy(exercises = entries.filter { e ->
                (e.song == 0L || e.song in state.byId) &&
                    (e.type != EntryType.RESULT || (e.song to e.at) in sessions)
            })
        }.flowOn(Dispatchers.Default)

    suspend fun get(id: Long): Plan = dao.plan(id)?.plan ?: requireNotNull(sheets.getSheet(id)).defaultPlan()

    private suspend fun write(id: Long, plan: Plan, lesson: Boolean = false) {
        val previous = get(id).stage
        if (previous != plan.stage && !lesson) {
            notebook.write(Exercise(id, EntryType.LAKE, plan.stage.name, task = "stage"))
        }
        val now = System.currentTimeMillis()
        val updated = maxOf(now, (dao.plan(id)?.plan?.updatedAt ?: 0L) + 1)
        db.queue(id, "진도와 숙제")
        dao.put(PlanRow(id, plan.copy(updatedAt = updated,
            startedAt = plan.startedAt ?: now.takeIf { plan.stage.active })))
    }

    suspend fun change(id: Long, transform: (Plan) -> Plan) = diagnostics.measure(Operation.PLAN_EDIT, id) {
        db.withTransaction { if (sheets.getSheet(id) != null) write(id, transform(get(id))) }
        changed()
    }

    private suspend fun routineSnapshot(): StudyState {
        val plans = dao.allPlans().associate { it.sheetId to it.plan }
        val songs = db.sheetMusicDao().getAllOnce().map {
            val sheet = it.toDomain()
            StudySong(sheet, 0, plans[sheet.id] ?: sheet.defaultPlan())
        }
        return StudyState(songs, exercises = notebook.globalEntries())
    }

    // 순서를 한 번에 저장한다. 예전 버전에서 위치가 모두 0이던 곡들도 교체한 자리를 유지한다.
    private suspend fun saveOrder(songs: List<StudySong>) {
        songs.forEachIndexed { index, song ->
            val plan = song.plan.copy(position = (index + 1) * 10)
            if (plan != get(song.id)) write(song.id, plan)
        }
    }

    suspend fun move(id: Long, step: Int) {
        db.withTransaction {
            val queue = routineSnapshot().current.toMutableList()
            val from = queue.indexOfFirst { it.id == id }
            if (from !in queue.indices || from + step !in queue.indices) return@withTransaction
            queue.add(from + step, queue.removeAt(from))
            saveOrder(queue)
        }
        changed()
    }

    // from이 없으면 맨 뒤에 추가, to가 없으면 제외, 같은 곡이면 시간만 수정한다.
    // 다른 기기에서 먼저 바꿨다면 새로 들어온 곡이나 이미 보관한 곡은 건드리지 않는다.
    suspend fun editRoutine(from: Long?, to: Long?, minutes: Int? = null): Boolean {
        require(from != null || to != null)
        require(minutes == null || minutes in 0..999)
        val saved = db.withTransaction {
            val state = routineSnapshot()
            val queue = state.current.toMutableList()
            val index = if (from == null) queue.size else queue.indexOfFirst { it.id == from }
            if (index < 0 || (to != from && to in state.currentIds)) return@withTransaction false
            val old = queue.getOrNull(index)
            val song = state.byId[to]
            if (to != null && song?.plan?.visible != true) return@withTransaction false
            if (old != null) {
                queue.removeAt(index)
                if (from != to) {
                    write(old.id, old.plan.copy(inRoutine = false, position = 0))
                    val hanon = state.routine
                    if (hanon != null && old.plan.course == Course.HANON && old.plan.number in state.hanon) {
                        // '매일 모두'는 해당 곡만 빼고, 순환 자리의 교체는 사용자가 확인한 뒤 고정한다.
                        val left = state.hanon - requireNotNull(old.plan.number)
                        notebook.write(hanon.copy(title = left.joinToString(",")), remove = left.isEmpty())
                        db.queue(0, "하농 루틴")
                    }
                }
            }
            if (song != null) {
                val p = song.plan
                val plan = p.copy(
                    inRoutine = from != to || p.inRoutine,
                    minutes = minutes ?: old?.plan?.minutes ?: p.minutes,
                    stage = if (from != to && p.stage == Stage.NEW) Stage.WORK else p.stage,
                )
                queue.add(index, song.copy(plan = plan))
            }
            saveOrder(queue)
            true
        }
        if (saved) changed()
        return saved
    }

    suspend fun changeGoal(transform: (PracticeGoal) -> PracticeGoal) = diagnostics.measure(Operation.GOAL_EDIT) {
        db.withTransaction {
            val old = dao.currentGoal()?.goal ?: initialGoal
            db.queue(0, "일일 목표")
            dao.putGoal(GoalRow(goal = transform(old).copy(updatedAt = maxOf(System.currentTimeMillis(), old.updatedAt + 1))))
        }
        changed()
    }

    suspend fun saveLesson(date: Long, nextDay: Long?, note: String, items: List<LessonItem>) = diagnostics.measure(Operation.LESSON_SAVE, count = items.size) {
        val key = UUID.randomUUID().toString()
        db.withTransaction { persistLesson(key, date, nextDay, note, items) }
        if (items.any { it.stage == Stage.PASS }) localLesson.value = key
        changed()
    }

    // 악보 교체와 숙제 반영이 모두 성공할 때만 바깥 트랜잭션을 확정한다.
    internal suspend fun persistLesson(
        key: String, date: Long, nextDay: Long?, note: String, items: List<LessonItem>,
        week: List<String> = emptyList(), keepFeedback: Set<Long> = emptySet(),
    ) {
        dao.addLesson(LessonRow(key, date, nextDay, note, false, week.joinToString("\n")))
        dao.addItems(items.mapIndexed { i, line ->
            val old = get(line.sheetId)
            // 이번에 언급하지 않은 기존 피드백을 새 레슨에서 들은 말로 기록하지 않는다.
            val feedback = if (line.sheetId in keepFeedback) old.feedback else line.feedback
            write(line.sheetId, old.copy(stage = line.stage, feedback = feedback, assignment = line.assignment), lesson = true)
            LessonItemRow(key, i, line.sheetId, line.title, line.stage, line.feedback, line.assignment)
        })
    }

    suspend fun deleteSession(id: Long) = diagnostics.measure(Operation.PRACTICE_DELETE) {
        db.withTransaction {
            val session = db.practiceSessionDao().getById(id) ?: return@withTransaction
            val song = session.sheetMusicId
            val sync = db.syncDao()
            for (row in sync.exercises(song)) {
                val data = org.json.JSONObject(row.payload)
                if (data.optString("type") == EntryType.RESULT.name && data.optLong("date") == session.startedAt) {
                    sync.save(row.copy(dirty = true, at = System.currentTimeMillis(),
                        payload = data.put("removed", true).toString()))
                }
            }
            db.practiceSessionDao().deleteById(id)
            db.queue(song, "연습 기록 삭제")
        }
        changed()
    }

    suspend fun logSession(session: PracticeSession, bpm: Int?, task: Exercise? = null, outcome: Outcome = Outcome()) = diagnostics.measure(Operation.PRACTICE_SAVE, session.sheetMusicId) {
        db.withTransaction {
            db.queue(session.sheetMusicId, "연습 기록")
            val p = get(session.sheetMusicId)
            val actual = outcome.bpm ?: bpm
            val section = task?.title ?: p.section
            val hand = task?.hand ?: p.hand
            practice.updateSession(session.copy(bpm = actual, section = section.ifBlank { null },
                hand = hand, repetitions = outcome.count))
            notebook.write(Exercise(session.sheetMusicId, EntryType.RESULT, section, task = task?.id,
                hand = hand, targetBpm = task?.targetBpm ?: p.targetBpm, goal = task?.goal ?: p.repetitions,
                at = session.startedAt, seconds = session.durationSeconds ?: 0, actual = actual, outcome = outcome))
            if (actual != null && p.bpm != actual) write(session.sheetMusicId, p.copy(bpm = actual))
        }
        if (session.lakeTrace != null) localFinish.value = session.id
        changed()
    }
}
