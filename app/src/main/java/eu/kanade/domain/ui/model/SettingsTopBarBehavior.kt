package eu.kanade.domain.ui.model

import dev.icerock.moko.resources.StringResource
import tachiyomi.i18n.aniyomi.AYMR

enum class SettingsTopBarBehavior(
    val titleRes: StringResource,
) {
    SCROLLABLE(AYMR.strings.pref_settings_top_bar_scrollable),
    FIXED(AYMR.strings.pref_settings_top_bar_fixed),
}
