package com.example.littlestar.data.storage

import android.util.JsonReader
import android.util.JsonToken
import com.example.littlestar.data.sync.sha
import com.example.littlestar.domain.model.PdfScore
import com.example.littlestar.domain.model.Stage
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.InputStream
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipFile

internal const val LESSON_LIMIT = 48L * 1024 * 1024

internal data class LessonChange(
    val number: Int?, val title: String?, val create: Boolean, val stage: Stage,
    val feedback: String?, val homework: String?, val filename: String?,
    val replace: List<Int>, val score: PdfScore? = null,
)

internal data class LessonPackage(
    val id: String, val day: LocalDate, val date: Long, val next: LocalDate?,
    val note: String, val changes: List<LessonChange>, val week: List<String>,
)

internal class LessonProblem(message: String) : Exception(message)

internal fun verifyLesson(condition: Boolean, message: String) {
    if (!condition) throw LessonProblem(message)
}

private fun JsonReader.text(limit: Int): String {
    require(peek() == JsonToken.STRING)
    return nextString().trim().also { require(it.length <= limit && '\u0000' !in it) }
}

private fun JsonReader.number(): Int {
    require(peek() == JsonToken.NUMBER)
    return nextString().toInt()
}

private inline fun JsonReader.fields(read: (String) -> Unit) {
    val keys = mutableSetOf<String>()
    beginObject()
    while (hasNext()) {
        val key = nextName()
        require(keys.add(key))
        read(key)
    }
    endObject()
}

private inline fun <T> JsonReader.list(limit: Int, read: () -> T): List<T> {
    val result = mutableListOf<T>()
    beginArray()
    while (hasNext()) {
        require(result.size < limit)
        result.add(read())
    }
    endArray()
    require(result.isNotEmpty())
    return result
}

// 허용된 필드만 한 번씩 읽는다. 제목은 파일 경로나 원격 문서 ID로 쓰지 않는다.
private fun JsonReader.change(): LessonChange {
    var number: Int? = null
    var title: String? = null
    var create = false
    var stage: Stage? = null
    var feedback: String? = null
    var homework: String? = null
    var pdf: String? = null
    var pages = emptyList<Int>()
    fields { key ->
        when (key) {
            "czerny" -> number = number().also { verifyLesson(it in 1..30, "체르니 교재 번호는 1~30번이에요.") }
            "title" -> title = text(100).also { require(it.isNotBlank() && it.none(Char::isISOControl)) }
            "new" -> create = nextBoolean()
            "stage" -> {
                val value = text(20)
                stage = Stage.entries.single { it != Stage.NEW && it.label == value }
            }
            "feedback" -> feedback = text(1500)
            "homework" -> homework = text(1500)
            "pdf" -> pdf = text(80)
            "pages" -> pages = list(20) { number().also { require(it > 0) } }
            else -> throw LessonProblem("레슨 곡 정보에 알 수 없는 항목이 있어요.")
        }
    }
    require((title == null) != (number == null) && (!create || title != null))
    require(pages.isEmpty() || (pdf != null && !create && pages == pages.distinct().sorted()))
    return LessonChange(number, title, create, requireNotNull(stage), feedback, homework, pdf, pages)
}

private fun JsonReader.manifest(): LessonPackage {
    var id = ""
    var version = 0
    var day: LocalDate? = null
    var time: LocalTime? = null
    var next: LocalDate? = null
    var note = ""
    var songs = emptyList<LessonChange>()
    var week = emptyList<String>()
    fields { key ->
        when (key) {
            "version" -> version = number()
            "id" -> id = text(36).lowercase()
            "date" -> day = LocalDate.parse(text(10))
            "time" -> time = LocalTime.parse(text(5))
            "next" -> if (peek() == JsonToken.NULL) nextNull() else next = LocalDate.parse(text(10))
            "note" -> note = text(3000)
            "songs" -> songs = list(10) { change() }
            "week" -> week = list(7) { text(300).also { require(it.isNotBlank() && it.lines().size == 1) } }
            else -> throw LessonProblem("레슨 정보에 알 수 없는 항목이 있어요.")
        }
    }
    require(peek() == JsonToken.END_DOCUMENT && version == 1 && UUID.fromString(id).toString() == id)
    require(songs.isNotEmpty() && (week.isEmpty() || week.size == 7))
    val date = requireNotNull(day)
    val today = LocalDate.now()
    verifyLesson(date <= today && next?.let { it > date } != false, "레슨일과 다음 레슨 날짜를 확인해 주세요.")
    val clock = time ?: if (date == today) LocalTime.now() else LocalTime.MIDNIGHT
    val millis = date.atTime(clock).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    verifyLesson(millis <= System.currentTimeMillis(), "레슨 시간이 아직 지나지 않았어요.")
    return LessonPackage(id, date, millis, next, note, songs, week)
}

// 압축 파일 내부의 이름을 디스크 경로로 사용하지 않는다. 압축 전후 용량과 CRC를 모두 확인한다.
internal class LessonReader(private val cache: File, private val pdf: ScorePdf) {
    private suspend fun copy(input: InputStream, target: File, limit: Long): Long {
        val crc = CRC32()
        input.use { src ->
            target.outputStream().use { out ->
                val buffer = ByteArray(32768)
                var bytes = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = src.read(buffer)
                    if (n < 0) break
                    bytes += n
                    verifyLesson(bytes <= limit, "용량 제한을 넘었어요. 레슨 파일을 줄여 주세요.")
                    crc.update(buffer, 0, n)
                    out.write(buffer, 0, n)
                }
            }
        }
        return crc.value
    }

    suspend fun read(source: () -> InputStream, digest: String? = null): LessonPackage {
        val temp = File(cache, "lesson-" + UUID.randomUUID())
        check(temp.mkdir())
        try {
            val archive = File(temp, "input.zip")
            copy(source(), archive, LESSON_LIMIT)
            if (!digest.isNullOrBlank()) require(archive.sha().equals(digest, ignoreCase = true))
            return ZipFile(archive).use { zip ->
                require(zip.size() in 1..11)
                val parts = mutableMapOf<String, File>()
                var remaining = LESSON_LIMIT
                for (entry in zip.entries()) {
                    val name = entry.name
                    val manifest = name == "lesson.json"
                    require(manifest || name.matches(Regex("[A-Za-z0-9_-]{1,70}[.]pdf")))
                    require(name !in parts && entry.size in 1..remaining)
                    val limit = if (manifest) 65536L else 40L * 1024 * 1024
                    val file = File(temp, "part-${parts.size}")
                    require(entry.size <= limit && copy(zip.getInputStream(entry), file, entry.size) == entry.crc)
                    require(file.length() == entry.size)
                    remaining -= entry.size
                    parts[name] = file
                }
                val data = JsonReader(requireNotNull(parts.remove("lesson.json")).bufferedReader()).use { it.manifest() }
                val references = data.changes.mapNotNull { it.filename }
                require(references.size == parts.size && references.toSet() == parts.keys)
                var pages = 20
                var bytes = 32 * 1024 * 1024
                data.copy(changes = data.changes.map { line ->
                    val name = line.filename ?: return@map line
                    val score = pdf.read(name, pages) { parts.getValue(name).inputStream() }
                    pages -= score.pages.size
                    bytes -= score.pages.sumOf { it.size }
                    verifyLesson(bytes >= 0, "악보가 너무 커요. PDF 크기를 줄여 주세요.")
                    line.copy(score = score)
                })
            }
        } finally {
            temp.deleteRecursively()
        }
    }
}
