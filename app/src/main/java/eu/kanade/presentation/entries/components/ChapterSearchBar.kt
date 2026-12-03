package eu.kanade.presentation.entries.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.theme.AuroraTheme
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Pure chapter search matcher checking both chapter title and scanlator/translator name.
 */
internal fun matchesChapterSearchQuery(
    name: String,
    scanlator: String?,
    query: String,
): Boolean {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return true
    if (name.contains(trimmed, ignoreCase = true)) return true
    return !scanlator.isNullOrBlank() && scanlator.contains(trimmed, ignoreCase = true)
}

@Composable
fun ChapterSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    isAurora: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current
    val auroraColors = if (isAurora) AuroraTheme.colors else null
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        leadingIcon = {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                tint = auroraColors?.textSecondary ?: MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingIcon = {
            IconButton(
                onClick = {
                    if (query.isNotEmpty()) {
                        onQueryChange("")
                    } else {
                        onClose()
                    }
                },
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(MR.strings.action_close),
                    tint = auroraColors?.textSecondary ?: MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        placeholder = {
            Text(
                text = stringResource(AYMR.strings.hint_search_chapters),
                color = auroraColors?.textSecondary ?: MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        colors = if (auroraColors != null) {
            OutlinedTextFieldDefaults.colors(
                focusedTextColor = auroraColors.textPrimary,
                unfocusedTextColor = auroraColors.textPrimary,
                focusedContainerColor = auroraColors.cardBackground.copy(alpha = 0.72f),
                unfocusedContainerColor = auroraColors.cardBackground.copy(alpha = 0.52f),
                focusedBorderColor = auroraColors.accent,
                unfocusedBorderColor = auroraColors.divider,
            )
        } else {
            OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
            )
        },
    )
}
