package eu.kanade.domain.ui.model

import dev.icerock.moko.resources.StringResource
import tachiyomi.i18n.aniyomi.AYMR

enum class HomeLayoutStyle(
    val titleRes: StringResource,
) {
    AURORA_CLASSIC(
        titleRes = AYMR.strings.pref_home_layout_aurora_classic,
    ),
    COMICK(
        titleRes = AYMR.strings.pref_home_layout_comick,
    ),
}
