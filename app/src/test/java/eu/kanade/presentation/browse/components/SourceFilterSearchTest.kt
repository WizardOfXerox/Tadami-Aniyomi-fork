package eu.kanade.presentation.browse.components

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SourceFilterSearchTest {

    @Test
    fun `matchesSourceFilterQuery matches blank query`() {
        assertTrue(matchesSourceFilterQuery("Fantasy", ""))
        assertTrue(matchesSourceFilterQuery("Fantasy", "   "))
    }

    @Test
    fun `matchesSourceFilterQuery matches substring ignoring case and whitespace`() {
        assertTrue(matchesSourceFilterQuery("Slice of Life", "life"))
        assertTrue(matchesSourceFilterQuery("Isekai", "  ISEK "))
        assertFalse(matchesSourceFilterQuery("Action", "romance"))
    }
}
