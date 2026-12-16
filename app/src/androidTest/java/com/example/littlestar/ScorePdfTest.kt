package com.example.littlestar

import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.littlestar.data.local.PianoFlowDatabase
import com.example.littlestar.data.storage.*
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

    @Test fun externalShareAndOpenOnlyOfferPdf() {
        for (action in listOf(Intent.ACTION_SEND, Intent.ACTION_VIEW)) {
            fun accepts(mime: String): Boolean {
                val intent = Intent(action).setPackage(context.packageName)
                if (action == Intent.ACTION_VIEW) intent.setDataAndType(Uri.parse("content://example/score"), mime)
                else intent.type = mime
                return intent.resolveActivity(context.packageManager) != null
            }
            check(accepts("application/pdf"))
            check(!accepts("application/zip"))
            check(!accepts("application/x-zip-compressed"))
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

    @Test fun manualImportFillsOnlyTheConfirmedEmptySlotOnce() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, PianoFlowDatabase::class.java).build()
        val root = File(context.cacheDir, "pdf-test-${UUID.randomUUID()}")
        val files = SheetFileStorage(object : ContextWrapper(context) { override fun getFilesDir() = root })
        val pdf = ScorePdf(context)
        var syncs = 0
        fun inbox() = ScoreInbox(db, files) { syncs++ }
        try {
            val dir = db.sheetDirectoryDao().insert(com.example.littlestar.data.local.entity.SheetDirectoryEntity(
                name = "간추린 체르니 100", sortOrder = 1))
            val empty = db.sheetMusicDao().insert(com.example.littlestar.data.local.entity.SheetMusicEntity(
                title = "간추린 체르니 10번 곡", composer = null, directoryId = dir, czernyNumber = 10,
                lessonNote = "기존 숙제", createdAt = 1L, updatedAt = 1L))
            val named = pdf.read("LittleStar - 간추린 체르니 100 10번 - 겹음.pdf") {
                document(Color.RED, Color.BLUE).inputStream()
            }
            check(inbox().emptySlot(named.title) == empty)
            check(inbox().fillSlot(named, empty + 1) == null)
            check(inbox().fillSlot(named, empty) == empty)
            check(inbox().emptySlot(named.title) == null)
            check(inbox().fillSlot(named.copy(digest = "newer"), empty) == null)
            check(db.sheetMusicDao().getById(empty)?.lessonNote == "기존 숙제")
            val pages = db.sheetPageDao().getForSheetOnce(empty)
            check(pages.map { it.pageOrder } == listOf(1, 2))
            val colors = pages.map { page ->
                val bitmap = requireNotNull(SheetImages.load(files.toFile(page.filePath), 200))
                bitmap.getPixel(1, 1).also { bitmap.recycle() }
            }
            check(Color.red(colors[0]) > 240 && Color.blue(colors[1]) > 240)
            check(db.syncDao().row("pending", empty.toString()) != null)
            check(db.sheetMusicDao().count() == 1 && syncs == 1)
        } finally {
            db.close()
            root.deleteRecursively()
        }
    }
}
