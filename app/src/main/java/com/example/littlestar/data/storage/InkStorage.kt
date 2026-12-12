package com.example.littlestar.data.storage

import android.content.Context
import androidx.ink.brush.Brush
import androidx.ink.brush.BrushFamily
import androidx.ink.brush.ExperimentalInkCustomBrushApi
import androidx.ink.storage.decode
import androidx.ink.storage.encode
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInputBatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/** 화면 여백을 제외한 원본 악보 영역. 서로 다른 기기에서도 같은 음표 위에 그릴 수 있다. */
data class InkMark(val stroke: Stroke, val left: Float, val top: Float, val width: Float, val height: Float,
                   val layer: Int = 0)

/**
 * 악보 페이지 위 필기 획(Stroke)을 페이지별로 저장/로드한다.
 *
 * 저장 경로: filesDir/sheets/sheet-{id}/page-{NNN}-ink.dat
 * 각 획의 입력 배치(StrokeInputBatch)와 브러시 패밀리(BrushFamily)를
 * ink-storage(스트림 직렬화)로 저장하고, 색상/굵기/epsilon은 원시 값으로 함께 저장한다.
 */
@OptIn(ExperimentalInkCustomBrushApi::class)
class InkStorage(private val context: Context) {

    // 빠르게 여러 획을 쓸 때 이전 저장 작업이 최신 파일을 덮지 않도록 순서를 보장한다.
    private val lock = Mutex()
    private suspend fun <T> lockedIo(action: () -> T): T =
        lock.withLock { withContext(Dispatchers.IO) { action() } }

    private val filesDir: File get() = context.filesDir

    fun inkRelativePath(sheetId: Long, pageOrder: Int): String =
        "sheets/sheet-$sheetId/page-%03d-ink.dat".format(pageOrder)

    suspend fun saveStrokes(sheetId: Long, pageOrder: Int, strokes: List<InkMark>) =
        lockedIo {
            val file = File(filesDir, inkRelativePath(sheetId, pageOrder))
            file.parentFile?.mkdirs()
            if (strokes.isEmpty()) {
                file.delete()
                return@lockedIo
            }
            val temp = File(file.path + ".tmp")
            DataOutputStream(temp.outputStream()).use { out ->
                val layered = strokes.any { it.layer != 0 }
                out.writeInt(if (layered) -3 else -2)
                out.writeInt(strokes.size)
                for (mark in strokes) {
                    if (layered) out.writeInt(mark.layer)
                    val stroke = mark.stroke
                    out.writeFloat(mark.left)
                    out.writeFloat(mark.top)
                    out.writeFloat(mark.width)
                    out.writeFloat(mark.height)
                    val inputsBytes = ByteArrayOutputStream().use { baos ->
                        stroke.inputs.encode(baos)
                        baos.toByteArray()
                    }
                    val brushBytes = ByteArrayOutputStream().use { baos ->
                        stroke.brush.family.encode(baos)
                        baos.toByteArray()
                    }
                    out.writeInt(inputsBytes.size)
                    out.write(inputsBytes)
                    out.writeInt(brushBytes.size)
                    out.write(brushBytes)
                    out.writeLong(stroke.brush.colorLong)
                    out.writeFloat(stroke.brush.size)
                    out.writeFloat(stroke.brush.epsilon)
                }
            }
            if (!temp.renameTo(file)) temp.delete()
        }

    suspend fun loadStrokes(sheetId: Long, pageOrder: Int): List<InkMark> =
        lockedIo {
            val file = File(filesDir, inkRelativePath(sheetId, pageOrder))
            if (!file.exists()) return@lockedIo emptyList()
            runCatching {
                DataInputStream(file.inputStream()).use { input ->
                    val version = input.readInt()
                    val count = if (version == -2 || version == -3) input.readInt() else version
                    require(count in 0..100000)
                    fun block(): ByteArray {
                        val length = input.readInt()
                        require(length in 0..minOf(input.available(), 16 * 1024 * 1024))
                        return ByteArray(length).also(input::readFully)
                    }
                    buildList {
                        repeat(count) {
                            fun coordinate() = if (version == -2 || version == -3) input.readFloat() else 0f
                            val layer = if (version == -3) input.readInt().coerceIn(0, 2) else 0
                            val left = coordinate()
                            val top = coordinate()
                            val width = coordinate()
                            val height = coordinate()
                            val inputsBytes = block()
                            val brushBytes = block()
                            val colorLong = input.readLong()
                            val size = input.readFloat()
                            val epsilon = input.readFloat()

                            val inputs = StrokeInputBatch.decode(ByteArrayInputStream(inputsBytes))
                            val family = BrushFamily.decode(ByteArrayInputStream(brushBytes))
                            val brush = Brush.createWithColorLong(family, colorLong, size, epsilon)
                            add(InkMark(Stroke(brush, inputs), left, top, width, height, layer))
                        }
                    }
                }
            }.getOrElse { emptyList() }
        }
}
