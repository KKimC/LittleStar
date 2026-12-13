package com.example.littlestar.data.storage

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.example.littlestar.data.local.PianoFlowDatabase
import com.example.littlestar.data.local.entity.*
import com.example.littlestar.data.repository.StudyRepository
import com.example.littlestar.data.sync.CloudLibrary
import com.example.littlestar.data.sync.ScoreSource
import com.example.littlestar.data.sync.IncomingPdf
import com.example.littlestar.data.sync.queue
import com.example.littlestar.domain.model.*
import kotlinx.coroutines.*
import java.io.File
import java.io.InputStream

internal data class LessonTarget(
    val sheet: SheetMusicEntity?, val title: String, val plan: Plan?, val originals: List<SheetPageEntity>,
)

internal data class LessonPreview(
    val lesson: LessonPackage, val targets: List<LessonTarget>, val summary: String,
)

internal class LessonInbox(
    private val context: Context,
    private val db: PianoFlowDatabase,
    private val study: StudyRepository,
    private val files: SheetFileStorage,
    pdf: ScorePdf,
    private val cloud: CloudLibrary,
    private val available: () -> Boolean,
    private val sync: () -> Unit,
) {
    private val reader = LessonReader(context.cacheDir, pdf)
    private val dao = db.studyDao()
    private val pages = db.sheetPageDao()

    suspend fun open(uri: Uri) = preview({
        require(uri.scheme == "content")
        requireNotNull(context.contentResolver.openInputStream(uri))
    })

    private fun checkReady() {
        verifyLesson(available(), "작성 중인 레슨을 먼저 마치고 같은 계정에서 다시 확인해 주세요.")
    }

    suspend fun preview(source: () -> InputStream, digest: String? = null): LessonPreview =
        withContext(Dispatchers.IO) {
            checkReady()
            val data = try {
                reader.read(source, digest)
            } catch (e: CancellationException) { throw e }
            catch (e: LessonProblem) { throw e }
            catch (_: Exception) { throw LessonProblem("레슨 ZIP 형식, 날짜와 PDF를 확인해 주세요.") }
            val targets = db.withTransaction { resolve(data) }
            val summary = buildString {
                appendLine("${data.day} · 다음 레슨 ${data.next ?: "미정"}")
                if (data.note.isNotEmpty()) appendLine(data.note)
                data.changes.zip(targets).forEach { (line, target) ->
                    appendLine()
                    append(if (line.create) "새 연주곡 · " else "")
                    appendLine("${target.title} · ${line.stage.label}")
                    line.feedback?.let { appendLine("피드백  ${it.ifEmpty { "삭제" }}") }
                    line.homework?.let { appendLine("숙제  ${it.ifEmpty { "삭제" }}") }
                    if (line.homework == null && line.stage == Stage.PASS && !target.plan?.assignment.isNullOrEmpty()) {
                        appendLine("기존 숙제 완료")
                    }
                    if (target.originals.isNotEmpty()) appendLine("원본 보관 후 ${line.replace.joinToString()}쪽 교체")
                    else line.score?.let { appendLine("악보 ${it.pages.size}쪽 등록") }
                }
                if (data.week.isNotEmpty()) appendLine("\n추천 연습 계획")
                data.week.forEachIndexed { i, plan -> appendLine("${i + 1}일차  $plan") }
            }
            LessonPreview(data, targets, summary.trim())
        }

    private suspend fun resolve(data: LessonPackage): List<LessonTarget> {
        checkReady()
        verifyLesson(!dao.hasLesson(data.id), "이미 반영한 레슨이에요.")
        val latest = dao.latestDate()
        verifyLesson(latest == null || data.day > latest.localDay(), "같은 날 또는 더 최근 레슨이 있어요. 진도를 유지했어요.")
        val sheets = db.sheetMusicDao().getAllOnce()
        val plans = dao.allPlans().associate { it.sheetId to it.plan }
        val ids = mutableSetOf<Long>()
        val newTitles = mutableSetOf<String>()
        return data.changes.map { change ->
            val title = change.title ?: "체르니 ${change.number}번"
            val matches = if (change.number != null) sheets.filter { it.czernyNumber == change.number }
                else sheets.filter { it.title.trim().equals(title, true) }
            if (change.create) {
                verifyLesson(matches.isEmpty() && newTitles.add(title.lowercase()), "‘$title’ 곡이 이미 있어요.")
                return@map LessonTarget(null, title, null, emptyList())
            }
            // '소나티네'로만 전달된 경우에는 진행 중인 소나티네가 한 곡일 때만 연결한다.
            val sheet = if (title == "소나티네" && matches.isEmpty()) sheets.singleOrNull {
                it.title.contains(title) && plans[it.id]?.active == true && plans[it.id]?.course == Course.PIECE
            } else matches.singleOrNull()
            if (sheet == null || plans[sheet.id]?.visible == false) {
                throw LessonProblem("‘$title’ 곡을 하나로 정할 수 없어요. 정확한 곡명이나 새 곡 여부를 알려 주세요.")
            }
            verifyLesson(ids.add(sheet.id), "같은 곡은 한 번만 넣어 주세요.")
            val current = if (change.score == null) emptyList() else pages.getForSheetOnce(sheet.id)
            val count = change.score?.pages?.size ?: 0
            val old = if (current.isEmpty()) {
                verifyLesson(change.replace.isEmpty() || change.replace == (1..count).toList(),
                    "‘$title’에 교체할 쪽이 없어요.")
                emptyList()
            } else {
                verifyLesson(change.replace.size == count, "‘$title’의 교체할 쪽을 PDF 순서대로 지정해 주세요.")
                change.replace.map { order ->
                    current.singleOrNull { it.pageOrder == order && files.toFile(it.filePath).length() > 0 }
                        ?: throw LessonProblem("‘$title’ ${order}쪽 원본을 먼저 동기화하세요.")
                }
            }
            LessonTarget(sheet, sheet.title, plans[sheet.id], old)
        }
    }

    private suspend fun newPiece(title: String): Long {
        val dirs = db.sheetDirectoryDao()
        val folder = dirs.getAllOnce().firstOrNull { it.name == "연주곡" }?.id
            ?: dirs.insert(SheetDirectoryEntity(name = "연주곡", sortOrder = (dirs.maxSortOrder() ?: 0) + 1))
                .also { db.queue(0, "연주곡 폴더") }
        val now = System.currentTimeMillis()
        return db.sheetMusicDao().insert(SheetMusicEntity(title = title, composer = null, directoryId = folder,
            czernyNumber = null, lessonNote = null, createdAt = now, updatedAt = now))
    }

    suspend fun apply(preview: LessonPreview, active: () -> Boolean = { true }) =
        study.diagnostics.measure(com.example.littlestar.core.util.AppDiagnostics.Operation.LESSON_IMPORT, count = preview.targets.size) {
            applyChanges(preview, active)
        }

    private suspend fun applyChanges(preview: LessonPreview, active: () -> Boolean) = cloud.exclusive {
        currentCoroutineContext().ensureActive()
        val data = preview.lesson
        val added = mutableListOf<String>()
        val archives = mutableListOf<File>()
        // 파일은 Room 롤백 대상이 아니다. 실패하면 새 파일만 정리하고, 기존 사진은 커밋 후 지운다.
        withContext(NonCancellable) {
            try {
                db.withTransaction {
                    verifyLesson(active() && preview.targets == resolve(data), "곡이 변경됐어요. 다시 열어 확인해 주세요.")
                    val items = data.changes.zip(preview.targets).map { (line, target) ->
                        val id = target.sheet?.id ?: newPiece(target.title)
                        line.score?.let { score ->
                            val paths = files.savePages(id, score.pages)
                            added.addAll(paths)
                            paths.forEachIndexed { i, path ->
                                val old = target.originals.getOrNull(i)
                                if (old == null) {
                                    pages.insert(SheetPageEntity(sheetMusicId = id, pageOrder = i + 1, filePath = path))
                                } else {
                                    archives += checkNotNull(cloud.history.capture(id, old.pageOrder, old.filePath, "레슨 반영 전"))
                                    pages.update(old.copy(filePath = path))
                                }
                            }
                            db.syncDao().setState(SyncStateEntity("pdf.${score.digest}", id))
                        }
                        val homework = line.homework ?: if (line.stage == Stage.PASS) "" else target.plan?.assignment.orEmpty()
                        LessonItem(id, target.title, line.stage, line.feedback.orEmpty(), homework)
                    }
                    val keepFeedback = items.indices.filter { data.changes[it].feedback == null }
                        .map { items[it].sheetId }.toSet()
                    study.persistLesson(data.id, data.date, data.next?.toEpochDay(), data.note, items, data.week, keepFeedback)
                    checkReady()
                    verifyLesson(active(), "레슨 자동 반영이 해제됐어요.")
                }
            } catch (e: Exception) {
                files.removePages(added)
                archives.forEach { it.delete() }
                throw e
            }
            if (data.changes.any { it.stage == Stage.PASS }) study.localLesson.value = data.id
            files.removePages(preview.targets.flatMap { it.originals }.map { it.filePath })
            sync()
        }
    }

    suspend fun receive(source: ScoreSource, folder: String, active: () -> Boolean): String = withContext(Dispatchers.IO) {
        var count = 0
        var error: String? = null
        val names = Regex("LittleStar-Lesson-([a-fA-F0-9-]{36})[.]zip")
        // 오래된 오류 파일이 새 수업을 계속 막지 않도록 최신 미수신 파일부터 골라 오래된 순서로 처리한다.
        val pending = mutableListOf<Pair<String, IncomingPdf>>()
        for (file in source.list(folder)) {
            if (!active()) break
            val id = names.matchEntire(file.name)?.groupValues?.get(1)?.lowercase() ?: continue
            if (!dao.hasLesson(id)) pending += id to file
            if (pending.size == 8) break
        }
        for ((id, file) in pending.asReversed()) {
            ensureActive()
            if (!active()) break
            try {
                verifyLesson(file.size in 1..LESSON_LIMIT, "레슨 ZIP 크기를 확인하세요.")
                val preview = preview({ source.download(file) }, file.sha256)
                verifyLesson(id == preview.lesson.id, "파일 이름과 레슨 ID가 달라요.")
                ensureActive()
                apply(preview, active)
                count++
            } catch (e: CancellationException) { throw e }
            catch (e: LessonProblem) { error = e.message }
            catch (_: Exception) { error = "레슨을 가져오지 못했어요. 연결과 파일을 확인하세요." }
        }
        listOfNotNull("새 레슨 ${count}개", error).joinToString(" · ")
    }
}
