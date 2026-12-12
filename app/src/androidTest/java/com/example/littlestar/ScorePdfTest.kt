package com.example.littlestar

import android.content.ContextWrapper
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.littlestar.data.local.PianoFlowDatabase
import com.example.littlestar.data.storage.*
import com.example.littlestar.data.sync.IncomingPdf
import com.example.littlestar.data.sync.ScoreSource
import com.example.littlestar.domain.model.SCORE_INBOX
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ScorePdfTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun document(vararg colors: Int): ByteArray {
        val doc = PdfDocument()
        try {
            colors.forEachIndexed { i, color ->
                val page = doc.startPage(PdfDocument.PageInfo.Builder(200, 290, i + 1).create())
                page.canvas.drawColor(color)
                doc.finishPage(page)
            }
            return ByteArrayOutputStream().use { doc.writeTo(it); it.toByteArray() }
        } finally {
            doc.close()
        }
    }

    @Test fun rejectsBadFilesAndDisallowsMultiplePagesForSingleReplacement() = runBlocking {
        val reader = ScorePdf(context)
        suspend fun rejected(data: ByteArray, limit: Int) {
            check(runCatching { reader.read("bad.pdf", limit) { data.inputStream() } }.isFailure)
        }
        rejected("not a pdf".toByteArray(), 20)
        rejected(document(Color.BLUE, Color.RED), 1)
        rejected(document(*IntArray(21) { Color.BLUE }), 20)
        val one = reader.read("after error.pdf", 1) { document(Color.RED).inputStream() }
        check(one.title == "after error" && one.pages.size == 1)
    }

    @Test fun inboxImportsEachCompleteScoreOnceAndLeavesPriorVersionsIntact() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, PianoFlowDatabase::class.java).build()
        val root = File(context.cacheDir, "pdf-test-${UUID.randomUUID()}")
        val files = SheetFileStorage(object : ContextWrapper(context) { override fun getFilesDir() = root })
        val pdf = ScorePdf(context)
        var syncs = 0
        fun inbox() = ScoreInbox(db, files, pdf) { syncs++ }
        val score = document(Color.RED, Color.BLUE)
        val version = document(Color.GREEN)
        val invalid = byteArrayOf(0)
        val scoreName = "LittleStar - 연습곡.pdf"
        val list = listOf(
            IncomingPdf("ignore", "private.pdf", "", 1L),
            IncomingPdf("too-large", scoreName, "", 45L * 1024 * 1024),
            IncomingPdf("broken", scoreName, "", 1L),
            IncomingPdf("first", scoreName, "", score.size.toLong()),
            IncomingPdf("duplicate", scoreName, "", score.size.toLong()),
            IncomingPdf("version", scoreName, "", version.size.toLong())
        )
        val opened = mutableListOf<String>()
        val source = object : ScoreSource {
            override suspend fun list(folder: String) = list
            override fun download(file: IncomingPdf) = when (file.id.also { opened += it }) {
                "first", "duplicate" -> score
                "version" -> version
                else -> invalid
            }.inputStream()
        }
        try {
            val result = inbox().receive(source, "test") { true }
            check(result.added == 2 && result.failed == 2 && syncs == 2)
            check("ignore" !in opened && "too-large" !in opened)
            val songs = db.sheetMusicDao().getAllOnce().sortedBy { it.id }
            check(songs.size == 2 && songs.all { it.title == "연습곡" })
            check(db.sheetDirectoryDao().getAllOnce().single().name == SCORE_INBOX)
            val pages = db.sheetPageDao().getForSheetOnce(songs.first().id)
            check(pages.map { it.pageOrder } == listOf(1, 2))
            val colors = pages.map { page ->
                val bitmap = requireNotNull(SheetImages.load(files.toFile(page.filePath), 200))
                bitmap.getPixel(1, 1).also { bitmap.recycle() }
            }
            check(Color.red(colors[0]) > 240 && Color.blue(colors[1]) > 240)
            check(db.sheetPageDao().getForSheetOnce(songs.last().id).size == 1)
            check(songs.all { db.syncDao().row("pending", it.id.toString()) != null })
            check(inbox().receive(source, "test") { true }.added == 0)
            check(db.sheetMusicDao().count() == 2 && syncs == 2)
            opened.clear()
            inbox().receive(source, "test") { false }
            check(opened.isEmpty())

            val dir = db.sheetDirectoryDao().getAllOnce().single().id
            val empty = db.sheetMusicDao().insert(com.example.littlestar.data.local.entity.SheetMusicEntity(
                title = "간추린 체르니 10번 곡", composer = null, directoryId = dir, czernyNumber = 10,
                lessonNote = "기존 숙제", createdAt = 1L, updatedAt = 1L))
            val named = pdf.read("LittleStar - 간추린 체르니 100 10번 - 겹음.pdf") {
                document(Color.WHITE, Color.BLACK).inputStream()
            }
            check(inbox().emptySlot(named.title) == empty)
            check(inbox().fillSlot(named, empty) == empty)
            check(inbox().emptySlot(named.title) == null)
            check(inbox().fillSlot(named.copy(digest = "newer"), empty) == null)
            check(db.sheetMusicDao().getById(empty)?.lessonNote == "기존 숙제")
            check(db.sheetPageDao().getForSheetOnce(empty).size == 2 && db.sheetMusicDao().count() == 3)
        } finally {
            db.close()
            root.deleteRecursively()
        }
    }
}
