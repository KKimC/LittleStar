package com.example.littlestar.data.repository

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

/** 과제와 악보의 관계만 저장한다. 완료한 레슨은 독립적인 시점별 기록으로 남는다. */
class StudyRepository(
    private val db: PianoFlowDatabase,
    private val sheets: SheetRepository,
    private val practice: PracticeRepository,
    private val initialGoal: PracticeGoal,
    private val changed: () -> Unit,
) {
    private val dao = db.studyDao()
    val notebook = PracticeNotebook(db, changed)
    val goal = dao.goal().map { it?.goal ?: initialGoal }.distinctUntilChanged()
    val plans = dao.plans().map { rows -> rows.associate { it.sheetId to it.plan } }
    val lessons = dao.lessons().map { rows ->
        rows.map { (lesson, items) ->
            Lesson(lesson.id, lesson.date, lesson.nextDay, lesson.note, items.sortedBy { it.position }.map {
                LessonItem(it.sheetId, it.title, it.stage, it.feedback, it.assignment)
            })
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

    private suspend fun write(id: Long, plan: Plan) {
        val now = System.currentTimeMillis()
        val updated = maxOf(now, (dao.plan(id)?.plan?.updatedAt ?: 0L) + 1)
        db.queue(id, "진도와 숙제")
        dao.put(PlanRow(id, plan.copy(updatedAt = updated,
            startedAt = plan.startedAt ?: now.takeIf { plan.stage.active })))
    }

    suspend fun change(id: Long, transform: (Plan) -> Plan) {
        db.withTransaction { if (sheets.getSheet(id) != null) write(id, transform(get(id))) }
        changed()
    }

    suspend fun reorder(ids: List<Long>) {
        db.withTransaction { ids.forEachIndexed { i, id -> write(id, get(id).copy(position = (i + 1) * 10)) } }
        changed()
    }

    suspend fun changeGoal(transform: (PracticeGoal) -> PracticeGoal) {
        db.withTransaction {
            val old = dao.currentGoal()?.goal ?: initialGoal
            db.queue(0, "일일 목표")
            dao.putGoal(GoalRow(goal = transform(old).copy(updatedAt = maxOf(System.currentTimeMillis(), old.updatedAt + 1))))
        }
        changed()
    }

    suspend fun saveLesson(date: Long, nextDay: Long?, note: String, items: List<LessonItem>) {
        val key = UUID.randomUUID().toString()
        db.withTransaction {
            dao.addLesson(LessonRow(key, date, nextDay, note, false))
            dao.addItems(items.mapIndexed { i, line ->
                val old = get(line.sheetId)
                write(line.sheetId, old.copy(stage = line.stage, feedback = line.feedback,
                    assignment = line.assignment))
                LessonItemRow(key, i, line.sheetId, line.title, line.stage, line.feedback, line.assignment)
            })
        }
        changed()
    }

    suspend fun deleteSession(id: Long) {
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

    suspend fun logSession(session: PracticeSession, bpm: Int?, task: Exercise? = null, outcome: Outcome = Outcome()) {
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
        changed()
    }
}
