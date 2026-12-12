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

    @Test fun acceptsOnlyDedicatedDriveFolderLinks() {
        val id = "folder_A1234-56"
        assertEquals(id, driveFolderId("https://drive.google.com/drive/u/0/folders/$id?usp=sharing"))
        assertEquals(id, driveFolderId("https://drive.google.com/drive/folders/$id"))
        assertNull(driveFolderId("https://drive.google.com.example.org/drive/folders/$id"))
        assertNull(driveFolderId("https://drive.google.com/file/d/$id/view"))
        assertNull(driveFolderId("https://drive.google.com/drive/folders/$id/path"))
    }

    @Test fun lessonInstructionsOnlyShareTheFolderAfterOptIn() {
        val local = dotsLessonRequest(null)
        assertFalse("drive.google.com" in local)
        assertTrue("lesson.json" in local && "LittleStar-Lesson-" in local)
        assertTrue("22~23쪽은 10번" in local && "24~25쪽은 11번" in local)
        assertTrue("drive.google.com/drive/folders/sample-folder" in dotsLessonRequest("sample-folder"))
    }

    @Test fun acceptsOnlyDeliberatelyNamedScores() {
        assertFalse(isDotsScore("images.pdf"))
        assertFalse(isDotsScore("LittleStar - .pdf"))
        assertFalse(isDotsScore("LittleStar - 10.pdf.jpg"))
        assertTrue(isDotsScore("LittleStar - 10번 6도와 3도 겹음 연습.PDF"))
        assertEquals("소나티네 Op.36 No.1", scoreName("LittleStar - 소나티네 Op.36 No.1.pdf"))
        assertEquals("손가락 번호", scoreName("손가락\n번호.pdf"))
        assertTrue("folders/abc1234" in dotsPdfRequest("abc1234"))
        assertFalse("drive.google.com" in dotsPdfRequest(null))
    }
}
