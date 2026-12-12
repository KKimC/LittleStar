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
    }.combine(clock) { state, day -> state.copy(today = day) }.flowOn(Dispatchers.Default)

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

    suspend fun logSession(session: PracticeSession, bpm: Int?) {
        db.withTransaction {
            db.queue(session.sheetMusicId, "연습 기록")
            val p = get(session.sheetMusicId)
            practice.updateSession(session.copy(bpm = bpm, section = p.section.ifBlank { null },
                hand = p.hand, repetitions = p.repetitions.takeIf { it > 0 }))
            if (bpm != null && p.bpm != bpm) write(session.sheetMusicId, p.copy(bpm = bpm))
        }
        changed()
    }
}
