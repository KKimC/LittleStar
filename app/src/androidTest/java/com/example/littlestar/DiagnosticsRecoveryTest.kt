package com.example.littlestar

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.littlestar.core.util.AppDiagnostics.Event
import com.example.littlestar.data.storage.DiagnosticStore
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DiagnosticsRecoveryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun crashDelegatesAndStorageIsSeparated() {
        val temp = File(context.cacheDir, UUID.randomUUID().toString()).apply { mkdirs() }
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val original = Thread.getDefaultUncaughtExceptionHandler()
        val delegated = AtomicBoolean(false)
        try {
            val first = DiagnosticStore(temp.resolve("first"), scope)
            first.log.event(Event.LAUNCH)
            first.log.detail(true)
            first.log.touch(Event.TOUCH, .5f, .6f)
            first.flush()
            // 테스트 스레드만 대신 종료 처리한다. 실제 앱의 원래 핸들러는 반드시 복구한다.
            val error = IllegalStateException("private@example.com secret.pdf")
            val thread = Thread { throw error }
            try {
                Thread.setDefaultUncaughtExceptionHandler { t, e ->
                    if (t == thread && e === error) delegated.set(true) else original?.uncaughtException(t, e)
                }
                first.installCrashHandler()
                thread.start()
                thread.join(5000)
                check(delegated.get())
            } finally {
                Thread.setDefaultUncaughtExceptionHandler(original)
            }
            val next = DiagnosticStore(temp.resolve("first"), scope)
            val other = DiagnosticStore(temp.resolve("second"), scope)
            check(other.history().isEmpty())
            check(!next.log.detailed())
            val report = next.history()
            check("CRASH STATE" in report && "TOUCH x=50% y=60%" in report)
            check("private@" !in report && "secret.pdf" !in report)
            next.clear()
            check(DiagnosticStore(temp.resolve("first"), scope).history().isEmpty())
        } finally {
            scope.cancel()
            temp.deleteRecursively()
        }
    }

    /** 별도의 instrumentation 프로세스 두 번으로 실제 재시작 후 복구를 확인한다. */
    @Test fun previousProcess() {
        val phase = InstrumentationRegistry.getArguments().getString("diagnosticPhase")
        assumeTrue(phase in listOf("write", "read"))
        val app = (context.applicationContext as PianoFlowApplication).container
        check(!app.syncAuth.isSignedIn())
        val store = app.diagnosticStore
        if (phase == "write") {
            store.log.detail(true)
            store.log.touch(Event.MULTITOUCH, .37f, .83f)
            store.flush()
        } else {
            check(!store.log.detailed())
            check("MULTITOUCH x=37% y=83%" in store.history())
        }
    }
}
