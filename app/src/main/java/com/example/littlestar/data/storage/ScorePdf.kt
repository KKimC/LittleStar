package com.example.littlestar.data.storage

import com.example.littlestar.core.util.AppDiagnostics
import com.example.littlestar.core.util.AppDiagnostics.Operation
import android.app.Service
import android.content.*
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.*
import android.provider.OpenableColumns
import androidx.core.graphics.createBitmap
import androidx.core.os.BundleCompat
import androidx.core.os.bundleOf
import com.example.littlestar.domain.model.PdfScore
import com.example.littlestar.domain.model.scoreName
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.*
import java.security.MessageDigest
import java.util.concurrent.Executors

private const val MB = 1024 * 1024
private const val MAX_IMAGES = 24 * MB

// 외부 PDF는 앱의 파일이나 계정에 접근할 수 없는 프로세스에서 한 쪽씩 변환한다.
// Binder로 큰 이미지를 전달하지 않고 임시 파일 두 개의 디스크립터만 넘긴다.
class ScoreRenderService : Service() {
    private val executor = Executors.newSingleThreadExecutor()

    override fun onBind(intent: Intent): IBinder = Messenger(Handler(mainLooper) { msg ->
        val data = msg.data
        val done = msg.replyTo
        executor.execute {
            val status = try {
                render(data)
                0
            } catch (_: Limit) { 2 } catch (_: Exception) { 1 }
            runCatching { done.send(Message.obtain(null, status)) }
        }
        true
    }).binder

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private class Limit : Exception()

    private fun render(data: Bundle) {
        fun fd(key: String) = requireNotNull(BundleCompat.getParcelable(data, key, ParcelFileDescriptor::class.java))
        fd("input").use { input ->
            DataOutputStream(ParcelFileDescriptor.AutoCloseOutputStream(fd("output")).buffered()).use { out ->
                PdfRenderer(input).use { pdf ->
                    if (pdf.pageCount !in 1..data.getInt("limit")) throw Limit()
                    out.writeInt(pdf.pageCount)
                    var total = 0
                    repeat(pdf.pageCount) { i ->
                        pdf.openPage(i).use { page ->
                            val long = maxOf(page.width, page.height)
                            require(long > 0 && minOf(page.width, page.height) >= long / 6.0)
                            val scale = 2560.0 / long
                            val bitmap = createBitmap((page.width * scale).toInt(),
                                (page.height * scale).toInt(), Bitmap.Config.ARGB_8888)
                            try {
                                bitmap.eraseColor(Color.WHITE)
                                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                val bytes = ByteArrayOutputStream()
                                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, bytes))
                                total += bytes.size()
                                if (total > MAX_IMAGES) throw Limit()
                                out.writeInt(bytes.size())
                                bytes.writeTo(out)
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    }
                }
            }
        }
    }
}

class ScorePdf(private val context: Context, private val diagnostics: AppDiagnostics = AppDiagnostics()) {
    private val lock = Mutex()

    suspend fun read(uri: Uri, limit: Int): PdfScore = withContext(Dispatchers.IO) {
        require(uri.scheme == ContentResolver.SCHEME_CONTENT) { "파일 선택기에서 PDF를 열어 주세요." }
        val resolver = context.contentResolver
        val name = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull() ?: ""
        read(name, limit) { requireNotNull(resolver.openInputStream(uri)) }
    }

    internal suspend fun read(name: String, limit: Int = 20, source: () -> InputStream): PdfScore =
        diagnostics.measure(Operation.PDF_READ) { readLocked(name, limit, source) }

    private suspend fun readLocked(name: String, limit: Int, source: () -> InputStream): PdfScore =
        withContext(Dispatchers.IO) {
            lock.withLock {
                require(limit in 1..20)
                val input = File.createTempFile("score-", ".pdf", context.cacheDir)
                try {
                    val digest = MessageDigest.getInstance("SHA-256")
                    source().use { stream ->
                        input.outputStream().use { out ->
                            val bytes = ByteArray(32768)
                            var size = 0
                            while (true) {
                                ensureActive()
                                val count = stream.read(bytes)
                                if (count < 0) break
                                size += count
                                require(size <= 40 * MB) { "PDF는 한 파일에 40MB까지 가져올 수 있어요." }
                                digest.update(bytes, 0, count)
                                out.write(bytes, 0, count)
                            }
                        }
                    }
                    val hash = digest.digest().joinToString("") { "%02x".format(it) }
                    val output = File.createTempFile("score-", ".pages", context.cacheDir)
                    try {
                        convert(input, output, limit)
                        DataInputStream(output.inputStream().buffered()).use { stream ->
                            val count = stream.readInt().also { require(it in 1..limit) }
                            var remaining = MAX_IMAGES
                            val pages = List(count) {
                                val size = stream.readInt().also { require(it in 1..remaining) }
                                remaining -= size
                                ByteArray(size).also { stream.readFully(it) }
                            }
                            PdfScore(scoreName(name), pages, hash)
                        }
                    } finally { output.delete() }
                } finally { input.delete() }
            }
        }

    private suspend fun convert(input: File, output: File, limit: Int) {
        val service = CompletableDeferred<IBinder>()
        val result = CompletableDeferred<Int>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) { service.complete(binder) }
            override fun onServiceDisconnected(name: ComponentName) { result.complete(1) }
        }
        check(context.bindService(Intent(context, ScoreRenderService::class.java), connection, Context.BIND_AUTO_CREATE))
        try {
            val status = withTimeoutOrNull(75_000) {
                val channel = Messenger(service.await())
                ParcelFileDescriptor.open(input, ParcelFileDescriptor.MODE_READ_ONLY).use { src ->
                    ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_WRITE_ONLY).use { dst ->
                        val callback = Handler(Looper.getMainLooper()) {
                            result.complete(it.what)
                            true
                        }
                        channel.send(Message.obtain().apply {
                            replyTo = Messenger(callback)
                            data = bundleOf("input" to src, "output" to dst, "limit" to limit)
                        })
                    }
                }
                result.await()
            }
            when (status) {
                0 -> return
                2 -> error("PDF를 나눠 주세요. 최대 ${limit}쪽, 변환한 이미지 합계 24MB까지 가능해요.")
                else -> error("PDF를 열 수 없어요. 암호, 손상 여부와 페이지 크기를 확인하세요.")
            }
        } finally {
            context.unbindService(connection)
        }
    }
}
