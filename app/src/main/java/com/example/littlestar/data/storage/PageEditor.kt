package com.example.littlestar.data.storage

import androidx.core.graphics.scale
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PageEdit(val rotation: Int = 0, val trim: Boolean = false, val inset: Int = 0)

object PageEditor {
    // 축소 미리보기에서 흰 가장자리를 찾고 음표와 필기 주위에 여유를 남긴다.
    private fun bounds(image: Bitmap, edit: PageEdit): Rect {
        val w = image.width
        val h = image.height
        val rect = Rect(0, 0, w, h)
        if (edit.trim) {
            val width = minOf(600, w)
            val height = maxOf(1, h * width / w)
            val small = image.scale(width, height)
            val pixels = IntArray(width * height)
            small.getPixels(pixels, 0, width, 0, 0, width, height)
            if (small !== image) small.recycle()
            val ink = Rect()
            pixels.forEachIndexed { i, color ->
                if (Color.alpha(color) > 100 && minOf(Color.red(color), Color.green(color), Color.blue(color)) < 165) {
                    val x = i % width
                    val y = i / width
                    ink.union(x, y, x + 1, y + 1)
                }
            }
            if (!ink.isEmpty) {
                ink.inset(-8, -8)
                check(rect.intersect(ink.left * w / width, ink.top * h / height,
                    ink.right * w / width, ink.bottom * h / height))
            }
        }
        val inset = edit.inset.coerceIn(0, 15)
        rect.inset(rect.width() * inset / 100, rect.height() * inset / 100)
        return rect
    }

    suspend fun render(file: File, edit: PageEdit, preview: Boolean): Bitmap = withContext(Dispatchers.Default) {
        val bitmap = requireNotNull(SheetImages.load(file, if (preview) 900 else 4096))
        val crop = bounds(bitmap, edit)
        val result = Bitmap.createBitmap(bitmap, crop.left, crop.top, crop.width(), crop.height(),
            Matrix().apply { setRotate(edit.rotation.toFloat()) }, true)
        if (result !== bitmap) bitmap.recycle()
        result
    }

    suspend fun encode(file: File, edit: PageEdit): ByteArray = withContext(Dispatchers.Default) {
        val bitmap = render(file, edit, false)
        try {
            ByteArrayOutputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 97, it))
                it.toByteArray()
            }
        } finally { bitmap.recycle() }
    }
}
