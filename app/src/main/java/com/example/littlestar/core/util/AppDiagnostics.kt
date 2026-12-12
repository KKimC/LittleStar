package com.example.littlestar.core.util

import java.time.Instant
import java.util.UUID
import java.util.concurrent.CancellationException
import kotlin.math.roundToInt

/** 보관함마다 하나씩 생성한다. 기록 API에는 제목, 경로, 오류 메시지 등 자유 문자열을 받지 않는다. */
class AppDiagnostics internal constructor(
    private val elapsed: () -> Long = { System.nanoTime() / 1_000_000 },
    private val changed: (urgent: Boolean) -> Unit = {},
) {
    enum class Event {
        LAUNCH, FOREGROUND, BACKGROUND, PHONE, TABLET, DETAIL_ON, DETAIL_OFF,
        VIEW, TAP_PREVIOUS, TAP_MENU, TAP_NEXT, TURN_BLOCKED, IMAGE_ERROR, IMAGE_READY,
        SCROLL_START, SCROLL_SAMPLE, SCROLL_END, ZOOM_START, ZOOM_END, TOUCH, MULTITOUCH, DRAG,
        FOLDER_SELECT, PRACTICE_PAUSE, PRACTICE_RESUME, INK, RECORD, METRONOME,
        SYNC_PULL, SYNC_PUSH, SYNC_SIGNED_OUT, SYNC_UNCONFIGURED, DRIVE_PERMISSION, DRIVE_IMPORT, PAGE_CONFLICT,
    }
    enum class Layout { SINGLE, SPREAD, SCROLL, PAPER }
    enum class Operation {
        FOLDER_ADD, FOLDER_RENAME, FOLDER_DELETE, SHEET_ADD, SHEET_MOVE, SHEET_DELETE,
        PAGES_ADD, PAGES_REPLACE, PAGE_REPLACE, NOTE_SAVE, SCAN_SAVE, PDF_READ, PHOTO_READ,
        PRACTICE_START, PRACTICE_SAVE, PRACTICE_DELETE, LESSON_SAVE, PLAN_EDIT, GOAL_EDIT,
        DRIVE_CHECK, LESSON_IMPORT, SYNC, SYNC_FULL, SYNC_SONG, BACKUP, RESTORE,
        RECORD_SAVE, RECORD_DELETE, EXERCISE_SAVE, EXERCISE_DELETE,
    }
    internal data class Entry(val at: Long, val seq: Long, val text: String)
    private val events = ArrayDeque<Entry>(1000)
    // 내보내기에서 두 기기의 기록을 구별한다. 하드웨어 ID나 Firebase 계정 값은 사용하지 않는다.
    private val run = UUID.randomUUID().toString().take(8)
    private val aliases = mutableMapOf<Long, Int>()
    private val folders = mutableMapOf<Long, Int>()
    private var current: Long? = null
    private var sequence = 0L
    private var aliasSequence = 0
    @Volatile private var until = 0L

    fun now() = elapsed()
    fun detailRemaining() = (until - now()).coerceAtLeast(0L)
    fun detailed() = detailRemaining() > 0L

    @Synchronized fun detail(enable: Boolean) {
        until = if (enable) now() + 15 * 60_000 else 0
        event(if (enable) Event.DETAIL_ON else Event.DETAIL_OFF)
    }

    private fun add(text: String, urgent: Boolean = false) {
        if (events.size == 1000) events.removeFirst()
        events.addLast(Entry(System.currentTimeMillis(), ++sequence, text))
        changed(urgent)
    }

    private fun alias(map: MutableMap<Long, Int>, key: Long): Int = map.getOrPut(key) {
        if (map.size == 1000) map.remove(map.keys.first())
        ++aliasSequence
    }

    private fun refs(song: Long?, folder: Long?) =
        (if (song == null) "" else " song=S${alias(aliases, song)}") +
            (if (folder == null) "" else " folder=F${alias(folders, folder)}")

    @Synchronized fun event(event: Event, song: Long? = null, folder: Long? = null, count: Int? = null) {
        add(event.name + refs(song, folder) + (count?.let { " count=$it" } ?: ""),
            event == Event.BACKGROUND || event == Event.PAGE_CONFLICT)
    }

    @Synchronized fun screen(route: String?, section: String?, transitionMs: Long) {
        // 노선 템플릿만 허용한다. 실제 URL이나 인자는 절대 기록하지 않는다.
        val name = when (val root = route?.substringBefore('/')) {
            "dashboard", "settings", "scanner", "scanner_append", "scanner_replace", "page",
            "sheet_detail", "practice_viewer", "phone_home", "phone_history", "phone_song" -> root
            "study" -> when (section) {
                "HOME", "MUSIC", "LESSON", "AUDIO", "STATS" -> "study/$section"
                else -> "study"
            }
            else -> "other"
        }
        add("SCREEN $name firstFrameMs=$transitionMs" + heap())
    }

    private fun heap(): String {
        if (!detailed()) return ""
        val rt = Runtime.getRuntime()
        return " heapMiB=${(rt.totalMemory() - rt.freeMemory()) / 1048576}"
    }

    @Synchronized fun begin(op: Operation, song: Long? = null, folder: Long? = null, count: Int? = null): Span {
        val id = sequence + 1
        add("$op BEGIN op=$id" + refs(song, folder) + (count?.let { " count=$it" } ?: ""))
        return Span(op, id, now())
    }

    inner class Span internal constructor(private val op: Operation, private val id: Long, private val start: Long) {
        fun finish(success: Boolean = true, failure: Throwable? = null, song: Long? = null,
                   pushed: Int? = null, pulled: Int? = null, pending: Int? = null) = synchronized(this@AppDiagnostics) {
            val status = when {
                failure is CancellationException -> "CANCEL"
                !success || failure != null -> "FAIL"
                else -> "OK"
            }
            val counts = if (pushed != null) " pushed=$pushed pulled=$pulled pending=$pending" else ""
            add("$op $status op=$id ms=${now() - start}" + refs(song, null) + counts +
                (failure?.let { " ${reason(it)}" } ?: ""), status == "FAIL")
        }
    }

    inline fun <T> measure(op: Operation, song: Long? = null, folder: Long? = null,
                           count: Int? = null, block: () -> T): T {
        val span = begin(op, song, folder, count)
        return try {
            val result = block()
            span.finish(success = result != null && result != false,
                song = if (op == Operation.SHEET_ADD || op == Operation.SCAN_SAVE) result as? Long else null)
            result
        } catch (e: Exception) {
            span.finish(failure = e)
            throw e
        }
    }

    @Synchronized fun record(sheet: Long, event: Event, layout: Layout, page: Int, total: Int,
                             landscape: Boolean, running: Boolean, controls: Boolean, ink: Boolean) {
        current = sheet
        val orientation = if (landscape) "landscape" else "portrait"
        add("$event $layout $orientation $page/$total running=$running menu=$controls ink=$ink" + refs(sheet, null))
    }

    // 원격 식별자를 직접 쓰지 않고 상세 모드에서만 두 기기의 동일한 악보를 비교한다.
    @Synchronized fun transfer(upload: Boolean, sheet: Long, folder: Long, fingerprint: Long) {
        if (!detailed()) return
        val direction = if (upload) "SHEET_UP" else "SHEET_DOWN"
        add("$direction match=${fingerprint.toString(16)}" + refs(sheet, folder))
    }

    @Synchronized fun image(sheet: Long, page: Int, success: Boolean, ms: Long) {
        val event = if (success) Event.IMAGE_READY else Event.IMAGE_ERROR
        add("$event page=$page ms=$ms" + refs(sheet, null) + heap(), !success)
    }

    @Synchronized fun gesture(event: Event, page: Int, zoom: Float? = null, offset: Int? = null) {
        if (event == Event.SCROLL_SAMPLE && !detailed()) return
        add("$event page=$page" + (zoom?.let { " zoom=${(it * 100).roundToInt()}%" } ?: "") +
            (if (offset != null && detailed()) " offsetPx=$offset" else ""))
    }

    @Synchronized fun touch(event: Event, x: Float, y: Float) {
        if (!detailed()) return
        fun percent(v: Float) = (v.coerceIn(0f, 1f) * 100).roundToInt()
        add("$event x=${percent(x)}% y=${percent(y)}%")
    }

    @Synchronized fun clear() {
        events.clear()
        current = null
        aliases.clear()
        folders.clear()
        until = 0
    }

    @Synchronized fun snapshot(limit: Int = 1000): Snapshot {
        val start = (events.size - limit.coerceIn(0, 1000)).coerceAtLeast(0)
        return Snapshot(current, run, events.subList(start, events.size).toList())
    }

    class Snapshot internal constructor(val sheet: Long?, private val run: String, private val lines: List<Entry>) {
        fun text() = buildString {
            appendLine("run=$run events=${lines.size}")
            lines.forEach { appendLine("${Instant.ofEpochMilli(it.at)} #${it.seq} ${it.text}") }
        }

        fun describe(folder: String?, matchesSelection: Boolean?): String = buildString {
            if (sheet != null) {
                val category = when (folder) {
                    "간추린 체르니 100", "프린트 악보", "하농", "연주곡", "Dots 악보함" -> folder
                    null -> "확인 불가"
                    else -> "기타 폴더"
                }
                appendLine("마지막 악보 저장 폴더 · $category")
                matchesSelection?.let { appendLine("현재 선택 폴더와 일치 · $it") }
            }
            append(text())
        }
    }

    companion object {
        internal fun reason(error: Throwable): String = when (error) {
            is java.net.SocketTimeoutException -> "TIMEOUT"
            is java.net.UnknownHostException -> "NETWORK"
            is java.io.FileNotFoundException -> "FILE_NOT_FOUND"
            is java.io.IOException -> "IO"
            is SecurityException -> "PERMISSION"
            is IllegalArgumentException -> "ARGUMENT"
            is IllegalStateException -> "STATE"
            is CancellationException -> "CANCELLED"
            is OutOfMemoryError -> "MEMORY"
            is NullPointerException -> "NULL"
            else -> "OTHER"
        }
    }
}
