package eu.kanade.tachiyomi.data.translation

import eu.kanade.tachiyomi.ui.reader.novel.setting.NovelReaderPreferences
import eu.kanade.tachiyomi.ui.reader.novel.setting.NovelTranslationProvider
import eu.kanade.tachiyomi.ui.reader.novel.translation.hasConfiguredTranslationProvider
import eu.kanade.tachiyomi.ui.reader.novel.translation.supportsAdultPromptMode
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore

class GoogleBatchTranslationPolicyTest {

    @Test
    fun `google translation provider requires no api key and produces valid batch snapshot`() {
        val settings = NovelReaderPreferences(InMemoryPreferenceStore(), Json).resolveSettings(1).copy(
            geminiEnabled = true,
            translationProvider = NovelTranslationProvider.GOOGLE,
            geminiSourceLang = "English",
            geminiTargetLang = "Russian",
            geminiApiKey = "",
        )
        assertTrue(settings.hasConfiguredTranslationProvider())
        assertFalse(NovelTranslationProvider.GOOGLE.supportsAdultPromptMode())

        val snapshot = settings.toTranslationQueueProfileSnapshot(replaceRulesFingerprint = "none")
        assertEquals("GOOGLE", snapshot.translationProvider)
        assertEquals(1, snapshot.snapshotVersion)
        val restored = snapshot.toReaderSettings(settings)
        assertEquals(NovelTranslationProvider.GOOGLE, restored.translationProvider)
    }
}
