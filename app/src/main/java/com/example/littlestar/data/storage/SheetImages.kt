package com.example.littlestar.data.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

/** 큰 카메라 사진을 원본 크기로 한꺼번에 풀지 않는다. */
object SheetImages {
    private fun decode(limit: Int, read: (BitmapFactory.Options) -> Bitmap?): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        read(options)
        val size = maxOf(options.outWidth, options.outHeight)
        if (size <= 0) return null
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (size / options.inSampleSize > limit) options.inSampleSize *= 2
        return read(options)
    }

    suspend fun load(file: File, limit: Int): Bitmap? = withContext(Dispatchers.IO) {
        decode(limit) { BitmapFactory.decodeFile(file.absolutePath, it) }
    }

    suspend fun preview(data: ByteArray): Bitmap? = withContext(Dispatchers.IO) {
        decode(768) { BitmapFactory.decodeByteArray(data, 0, data.size, it) }
    }

    suspend fun read(context: Context, uri: Uri): ByteArray = withContext(Dispatchers.IO) {
        val data = requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
            val buffer = ByteArray(8192)
            val out = ByteArrayOutputStream()
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                require(out.size() + n <= 32 * 1024 * 1024) { "사진 한 장은 32MB까지 선택할 수 있습니다." }
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        }
        val orientation = runCatching {
            ExifInterface(ByteArrayInputStream(data)).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
        }.getOrDefault(1)
        val original = requireNotNull(decode(4096) { BitmapFactory.decodeByteArray(data, 0, data.size, it) }) {
            "이미지를 읽을 수 없습니다. 다른 파일을 선택하세요."
        }
        try {
            if (orientation !in 2..8 && data.size <= 3 * 1024 * 1024) return@withContext data
            val transform = Matrix().apply {
                when (orientation) {
                    3, 4 -> setRotate(180f)
                    5, 6 -> setRotate(90f)
                    7, 8 -> setRotate(-90f)
                }
                if (orientation in listOf(2, 4, 5, 7)) postScale(-1f, 1f)
            }
            val bitmap = Bitmap.createBitmap(original, 0, 0, original.width, original.height, transform, true)
            try {
                ByteArrayOutputStream().use {
                    check(bitmap.compress(Bitmap.CompressFormat.JPEG, 94, it))
                    it.toByteArray()
                }
            } finally {
                if (bitmap !== original) bitmap.recycle()
            }
        } finally {
            original.recycle()
        }
    }
}
