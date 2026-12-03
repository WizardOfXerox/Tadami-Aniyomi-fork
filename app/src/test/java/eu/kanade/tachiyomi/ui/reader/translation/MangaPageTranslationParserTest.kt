package eu.kanade.tachiyomi.ui.reader.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MangaPageTranslationParserTest {
    @Test
    fun `parses markdown fenced json array with ymin xmin ymax xmax`() {
        val raw = """
            ```json
            [
              {"ymin": 120, "xmin": 340, "ymax": 280, "xmax": 560, "text": "Hello world!"},
              {"ymin": 500, "xmin": 100, "ymax": 600, "xmax": 250, "text": ""}
            ]
            ```
        """.trimIndent()

        val regions = parseTranslatedPageRegions(raw)
        assertEquals(1, regions.size)
        assertEquals(120, regions[0].ymin)
        assertEquals(340, regions[0].xmin)
        assertEquals(280, regions[0].ymax)
        assertEquals(560, regions[0].xmax)
        assertEquals("Hello world!", regions[0].text)
    }

    @Test
    fun `parses wrapped regions object with box_2d and clamps bounds`() {
        val raw = """
            {"regions": [
              {"box_2d": [-50, 990, 200, 1200], "translation": "Clamped caption"}
            ]}
        """.trimIndent()

        val regions = parseTranslatedPageRegions(raw)
        assertEquals(1, regions.size)
        assertEquals(0, regions[0].ymin)
        assertEquals(940, regions[0].xmin)
        assertEquals(200, regions[0].ymax)
        assertEquals(1000, regions[0].xmax)
        assertEquals("Clamped caption", regions[0].text)
    }

    @Test
    fun `returns empty list when response contains no valid json`() {
        assertTrue(parseTranslatedPageRegions("Sorry, I cannot process this image.").isEmpty())
    }
}
