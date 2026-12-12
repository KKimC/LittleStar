package com.example.littlestar

import com.example.littlestar.core.util.AppDiagnostics
import com.example.littlestar.core.util.AppDiagnostics.Event
import com.example.littlestar.core.util.AppDiagnostics.Operation
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CancellationException
import kotlin.concurrent.thread

class AppDiagnosticsTest {
    @Test fun boundedSnapshotsKeepTheJourneyAndHideIdentifiers() {
        val log = AppDiagnostics()
        assertNull(log.snapshot().sheet)
        fun visit(sheet: Long, page: Int) = log.record(sheet, Event.VIEW,
            AppDiagnostics.Layout.SINGLE, page, 1060, false, true, false, false)
        for (i in 1..1060) visit(123456789L, i)
        val text = log.snapshot().describe("private name", false)
        assertEquals(1000, text.lines().count { it.contains(" VIEW ") })
        assertTrue(text.contains(" 61/1060 "))
        assertFalse(text.contains(" 60/1060 "))
        assertFalse(text.contains("123456789"))
        assertFalse(text.contains("private name"))
        val checkpoint = log.snapshot(100)
        visit(100L, 3)
        val other = log.snapshot().describe("프린트 악보", true)
        assertTrue(other.contains("프린트 악보"))
        assertTrue(other.contains("song=S1"))
        assertTrue(other.contains("song=S2"))
        assertFalse(checkpoint.text().contains("song=S2"))
        assertEquals(100, checkpoint.text().lines().count { it.contains(" VIEW ") })
    }

    @Test fun detailAutomaticallyExpiresEvenWithNoUi() {
        var now = 5L
        val log = AppDiagnostics({ now })
        fun touch() {
            log.touch(Event.TOUCH, 0.5f, 0.34f)
            log.gesture(Event.SCROLL_SAMPLE, 1, offset = 122)
        }
        touch()
        log.detail(true)
        now += 899999
        touch()
        assertTrue(log.detailed())
        now++
        touch()
        assertFalse(log.detailed())
        val text = log.snapshot().text()
        assertEquals(1, text.lines().count { "TOUCH x=50% y=34%" in it })
        assertEquals(1, text.lines().count { "offsetPx=122" in it })
        log.clear()
        assertFalse(log.snapshot().text().contains("TOUCH"))
    }

    @Test fun errorsAreClassifiedWithoutMessagesAndCancellationPropagates() {
        val log = AppDiagnostics()
        log.screen("private@example.com", "session-secret", 12)
        log.screen("study/{section}", "private@example.com", 42)
        val bad = java.io.IOException("private@example.com")
        val cancel = CancellationException("session-secret")
        for (error in listOf(bad, cancel)) {
            val thrown = runCatching { log.measure<Unit>(Operation.PDF_READ) { throw error } }.exceptionOrNull()
            assertSame(error, thrown)
        }
        val text = log.snapshot().text()
        assertTrue("PDF_READ FAIL" in text && " IO" in text && "PDF_READ CANCEL" in text)
        assertFalse("private@" in text || "session-secret" in text)
    }

    @Test fun concurrentWritersHaveOneSequenceAndAnUpperBound() {
        val log = AppDiagnostics()
        List(6) { thread { repeat(500) { log.event(Event.VIEW) } } }.forEach { it.join() }
        val ids = log.snapshot().text().lineSequence().filter { " VIEW" in it }
            .map { it.substringAfter("#").substringBefore(" ").toInt() }.toList()
        assertEquals((2001..3000).toList(), ids)
    }
}
