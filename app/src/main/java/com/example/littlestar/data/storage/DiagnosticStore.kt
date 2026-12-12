package com.example.littlestar.data.storage

import android.os.SystemClock
import android.util.AtomicFile
import com.example.littlestar.core.util.AppDiagnostics
import java.io.File
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 계정별 noBackupFilesDir에 실행 중 마지막 100건과 마지막 비정상 종료를 각각 한 파일로 둔다.
 * 메모리 기록 잠금과 디스크 잠금을 분리해 저장을 기다리는 동안에도 터치를 처리한다.
 */
internal class DiagnosticStore(root: File, private val scope: CoroutineScope) {
    private val recent = AtomicFile(root.resolve("ls-recent.txt"))
    private val fatal = AtomicFile(root.resolve("ls-fatal.txt"))
    private val dirty = Channel<Unit>(Channel.CONFLATED)
    val log = AppDiagnostics(SystemClock::elapsedRealtime) { urgent ->
        if (urgent) scope.launch { flush() } else dirty.trySend(Unit)
    }
    private var previous: String? = null
    @Volatile var storageIssue = false
        private set

    init {
        scope.launch {
            for (signal in dirty) {
                delay(5000)
                dirty.tryReceive()
                flush()
            }
        }
    }

    private fun read(file: AtomicFile): String = try {
        if (file.baseFile.length() > 96 * 1024) {
            storageIssue = true
            ""
        } else file.readFully().decodeToString()
    } catch (_: java.io.FileNotFoundException) {
        ""
    } catch (_: Exception) {
        storageIssue = true
        ""
    }

    private fun write(file: AtomicFile, text: String) {
        try {
            val output = file.startWrite()
            try {
                output.write(text.toByteArray())
                file.finishWrite(output)
            } catch (failure: Exception) {
                file.failWrite(output)
                throw failure
            }
        } catch (_: Exception) {
            storageIssue = true
        }
    }

    private fun previousRun() = previous ?: read(recent).also { previous = it }

    @Synchronized fun flush() {
        previousRun()
        write(recent, log.snapshot(100).text())
    }

    @Synchronized fun history(): String = buildString {
        val last = previousRun()
        if (last.isNotEmpty()) appendLine("\n이전 실행 · 마지막 저장 시점\n$last")
        val crash = read(fatal)
        if (crash.isNotEmpty()) appendLine("\n마지막 앱 오류\n$crash")
        if (storageIssue) appendLine("일부 기록을 기기에 저장하거나 읽지 못했어요.")
    }

    @Synchronized fun clear() {
        log.clear()
        previous = ""
        storageIssue = false
        recent.delete()
        fatal.delete()
        storageIssue = recent.baseFile.exists() || fatal.baseFile.exists()
    }

    // 시스템의 원래 종료 절차는 반드시 이어서 실행한다. 예외 메시지와 외부 프레임은 보관하지 않는다.
    fun installCrashHandler() {
        val system = Thread.getDefaultUncaughtExceptionHandler() ?: return
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                runCatching { saveCrash(error) }
            } finally {
                system.uncaughtException(thread, error)
            }
        }
    }

    @Synchronized internal fun saveCrash(error: Throwable) {
        val report = buildString {
            appendLine("${Instant.now()} CRASH ${AppDiagnostics.reason(error)}")
            error.stackTrace.asSequence()
                .filter { it.className.startsWith("com.example.littlestar.") }
                .take(6)
                .forEach { appendLine("${it.className.take(150)}.${it.methodName.take(80)} #${it.lineNumber}") }
            append(log.snapshot(60).text())
        }
        write(fatal, report)
    }
}
