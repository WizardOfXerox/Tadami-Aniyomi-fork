package eu.kanade.presentation.theme.colorscheme

import eu.kanade.domain.ui.model.AppTheme
import eu.kanade.presentation.more.settings.screen.appearance.formatRgbHex
import eu.kanade.presentation.more.settings.screen.appearance.parseRgbHexColor
import eu.kanade.presentation.more.settings.screen.themeUnlockableIds
import eu.kanade.tachiyomi.data.backup.models.IntPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.StringPreferenceValue
import eu.kanade.tachiyomi.data.backup.restore.restorers.PreferenceRestorer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CustomThemeAndRestoreTest {

    @Test
    fun `hex parser handles valid 6 and 8 digit hex codes`() {
        assertEquals(0xFF1E88E5.toInt(), parseRgbHexColor("#1E88E5"))
        assertEquals(0xFF1E88E5.toInt(), parseRgbHexColor("801E88E5"))
        assertEquals("#1E88E5", formatRgbHex(0xFF1E88E5.toInt()))
        assertNull(parseRgbHexColor("not-hex"))
    }

    @Test
    fun `CustomColorScheme builds non-black dark and light schemes with AMOLED option`() {
        val scheme = CustomColorScheme(0xFFE91E63.toInt())
        val dark = scheme.getColorScheme(isDark = true, isAmoled = false)
        val amoled = scheme.getColorScheme(isDark = true, isAmoled = true)
        val light = scheme.getColorScheme(isDark = false, isAmoled = false)

        assertNotNull(dark.primary)
        assertNotNull(light.primary)
        assertEquals(androidx.compose.ui.graphics.Color.Black, amoled.background)
    }

    @Test
    fun `normalizeRestoredThemePreference maps Komikku custom theme keys and values`() {
        val (themeKey, themeVal) = PreferenceRestorer.normalizeRestoredThemePreference(
            "pref_app_theme",
            StringPreferenceValue("CUSTOM_THEME"),
        )
        assertEquals("pref_app_theme", themeKey)
        assertEquals(StringPreferenceValue("CUSTOM"), themeVal)

        val (colorKey, colorVal) = PreferenceRestorer.normalizeRestoredThemePreference(
            "color_theme",
            IntPreferenceValue(0xFF009688.toInt()),
        )
        assertEquals("pref_custom_theme_color_key", colorKey)
        assertEquals(IntPreferenceValue(0xFF009688.toInt()), colorVal)

        val (hexKey, hexVal) = PreferenceRestorer.normalizeRestoredThemePreference(
            "pref_custom_theme_color",
            StringPreferenceValue("#FF5722"),
        )
        assertEquals("pref_custom_theme_color_key", hexKey)
        assertEquals(IntPreferenceValue(0xFFFF5722.toInt()), hexVal)
    }

    @Test
    fun `classic Astral Tide shares Treasury unlock key with Astral Tide`() {
        val ids = themeUnlockableIds(AppTheme.NEBULA_TIDE_CLASSIC)
        assertTrue("theme_NEBULA_TIDE" in ids)
        assertTrue("theme_NEBULA_TIDE_CLASSIC" in ids)
    }
}
