package com.example.littlestar

import com.example.littlestar.core.util.ViewerDiagnostics
import org.junit.Assert.*
import org.junit.Test

class ViewerDiagnosticsTest {
    @Test fun limitsHistoryAndHidesIdentifiers() {
        val log = ViewerDiagnostics()
        assertNull(log.snapshot().sheet)
        fun visit(sheet: Long, page: Int) = log.record(sheet, ViewerDiagnostics.Event.VIEW,
            ViewerDiagnostics.Layout.SINGLE, page, 60, false, true, false, false)
        for (i in 1..60) visit(123456789L, i)
        val text = log.snapshot().describe("private name", false)
        assertEquals(40, text.lines().count { it.contains(" VIEW ") })
        assertTrue(text.contains(" 21/60 "))
        assertFalse(text.contains(" 20/60 "))
        assertFalse(text.contains("123456789"))
        assertFalse(text.contains("private name"))
        visit(100L, 3)
        val other = log.snapshot().describe("프린트 악보", true)
        assertTrue(other.contains("프린트 악보"))
        assertTrue(other.contains(" 3/60 "))
        assertEquals(1, other.lines().count { it.contains(" VIEW ") })
    }
}
