package com.example.littlestar

import com.example.littlestar.core.util.formatHoursMinutes
import com.example.littlestar.core.util.formatPracticeTime
import com.example.littlestar.core.util.naturalCompare
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryDisplayTest {
    @Test fun shortPracticeIsVisibleInHistoryAndCalendar() {
        assertEquals("8초", formatPracticeTime(8))
        assertEquals("59초", formatHoursMinutes(59))
        assertEquals("1분", formatPracticeTime(60))
        assertEquals("1시간 15분", formatPracticeTime(4500))
    }

    @Test fun numericalSheetOrderIsConsistentAcrossModes() {
        val expected = listOf("하농 1번", "하농 2번", "하농 10번", "하농 22번")
        assertEquals(expected, expected.reversed().sortedWith(::naturalCompare))
        assertEquals(0, naturalCompare("연습 02", "연습 2"))
    }
}
