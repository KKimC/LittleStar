package com.example.littlestar

import com.example.littlestar.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class PdfScoreTest {
    @Test fun ignoresSourceNumbersAndOutOfRangeNumbers() {
        assertEquals(10, condensedNumber("간추린 체르니 100 10번 - 6도와 3도 겹음 연습"))
        assertEquals(11, condensedNumber("간추린 체르니 100 11번 - 셋잇단음표 연습"))
        assertNull(condensedNumber("체르니 100 No.7"))
        assertNull(condensedNumber("체르니 110 No.18"))
        assertNull(condensedNumber("간추린 체르니 100 31번"))
    }

    @Test fun readsLocalFilenamesWithOrWithoutPrefix() {
        assertEquals("소나티네 Op.36 No.1", scoreName("LittleStar - 소나티네 Op.36 No.1.pdf"))
        assertEquals("손가락 번호", scoreName("손가락\n번호.pdf"))
    }
}
