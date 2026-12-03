package eu.kanade.presentation.entries.components

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ChapterSearchTest {

    @Test
    fun `matchesChapterSearchQuery matches blank query`() {
        assertTrue(matchesChapterSearchQuery("Chapter 1", "Group A", ""))
        assertTrue(matchesChapterSearchQuery("Chapter 1", null, "   "))
    }

    @Test
    fun `matchesChapterSearchQuery checks chapter name and scanlator`() {
        assertTrue(matchesChapterSearchQuery("Chapter 142: Return", null, "return"))
        assertTrue(matchesChapterSearchQuery("Ch. 5", "Asura Scans", "asura"))
        assertFalse(matchesChapterSearchQuery("Chapter 10", "Official", "reaper"))
    }
}
