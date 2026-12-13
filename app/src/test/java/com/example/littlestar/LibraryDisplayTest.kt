package com.example.littlestar

import com.example.littlestar.core.util.formatHoursMinutes
import com.example.littlestar.core.util.formatPracticeTime
import com.example.littlestar.core.util.naturalCompare
import com.example.littlestar.domain.model.SheetDirectory
import com.example.littlestar.domain.model.suggestNewSheetFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryDisplayTest {
    @Test fun newScoreUsesPrintInsteadOfImplicitCzerny() {
        val czerny = SheetDirectory(42, "간추린 체르니 100", 1)
        val print = SheetDirectory(7, "프린트 악보", 3)
        val custom = SheetDirectory(2, "내 악보", 2)
        val folders = listOf(czerny, custom, print)
        assertEquals(print, folders.suggestNewSheetFolder(null))
        assertEquals(print, folders.suggestNewSheetFolder(czerny.id))
        assertEquals(print, folders.suggestNewSheetFolder(99))
        assertEquals(custom, folders.suggestNewSheetFolder(custom.id))
        assertNull(listOf(czerny, custom).suggestNewSheetFolder(czerny.id))
        assertNull((folders + print.copy(id = 8)).suggestNewSheetFolder(null))
    }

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
