package eu.kanade.presentation.browse

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.i18n.stringResource

internal val LocalBrowseSelectedUrls = compositionLocalOf<Set<String>> { emptySet() }

internal fun <T> resolveBrowseRangeAddition(
    items: List<T>,
    selectedUrls: Set<String>,
    lastSelectedUrl: String?,
    targetItem: T,
    urlOf: (T) -> String,
): List<T> {
    val targetUrl = urlOf(targetItem)
    if (lastSelectedUrl == null) {
        return if (targetUrl in selectedUrls) emptyList() else listOf(targetItem)
    }
    val startIdx = items.indexOfFirst { urlOf(it) == lastSelectedUrl }
    val endIdx = items.indexOfFirst { urlOf(it) == targetUrl }
    if (startIdx < 0 || endIdx < 0) {
        return if (targetUrl in selectedUrls) emptyList() else listOf(targetItem)
    }
    val low = minOf(startIdx, endIdx)
    val high = maxOf(startIdx, endIdx)
    return items.subList(low, high + 1).filterNot { urlOf(it) in selectedUrls }
}

@Composable
internal fun BrowseBulkActionBar(
    visible: Boolean,
    selectedCount: Int,
    onFavoriteAll: () -> Unit,
    onSelectAllLoaded: (() -> Unit)? = null,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(visible = visible, modifier = modifier) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
            tonalElevation = 6.dp,
            shadowElevation = 8.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(onClick = onClear) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(MR.strings.action_cancel),
                    )
                }
                Text(
                    text = stringResource(AYMR.strings.browse_bulk_selected_count, selectedCount),
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(modifier = Modifier.weight(1f))
                if (onSelectAllLoaded != null) {
                    IconButton(onClick = onSelectAllLoaded) {
                        Icon(
                            imageVector = Icons.Outlined.SelectAll,
                            contentDescription = stringResource(MR.strings.action_select_all),
                        )
                    }
                }
                Button(
                    onClick = onFavoriteAll,
                    enabled = selectedCount > 0,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Favorite,
                        contentDescription = null,
                    )
                    Text(
                        text = " ${stringResource(AYMR.strings.browse_bulk_favorite, selectedCount)}",
                    )
                }
            }
        }
    }
}
