package com.example.littlestar

import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal fun lessonZip(json: String, vararg attachments: Pair<String, ByteArray>): ByteArray =
    ByteArrayOutputStream().use { out ->
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in listOf("lesson.json" to json.toByteArray()) + attachments) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        out.toByteArray()
    }

internal fun lessonScore(vararg colors: Int): ByteArray {
    val doc = PdfDocument()
    try {
        val pen = Paint().apply { strokeWidth = 1f }
        colors.forEachIndexed { i, color ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(400, 580, i + 1).create())
            page.canvas.drawColor(color)
            repeat(5) { system ->
                val y = system * 108f + 48
                repeat(5) { page.canvas.drawLine(30f, y + it * 8f, 370f, y + it * 8f, pen) }
                repeat(6) {
                    val x = 52f + it * 55
                    val note = y + 28f - (it + i) % 6 * 4f
                    page.canvas.drawOval(x - 6, note - 4, x + 6, note + 4, pen)
                    page.canvas.drawLine(x + 5, note, x + 5, note - 25, pen)
                }
            }
            doc.finishPage(page)
        }
        return ByteArrayOutputStream().also(doc::writeTo).toByteArray()
    } finally { doc.close() }
}
