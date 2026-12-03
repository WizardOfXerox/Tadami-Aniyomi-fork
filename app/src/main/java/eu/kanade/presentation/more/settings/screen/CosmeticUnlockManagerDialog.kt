package eu.kanade.presentation.more.settings.screen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import eu.kanade.domain.ui.model.AppTheme
import tachiyomi.domain.achievement.model.Achievement
import tachiyomi.domain.achievement.model.RewardType
import tachiyomi.domain.easteregg.crystal.CrystalMemorialIds

internal enum class CosmeticCategory(val label: String) {
    THEME("Themes"),
    AURA("Auras"),
    TITLE("Titles"),
    NICKNAME("Nickname"),
    FRAME("Frames"),
    BADGE("Badges"),
    BACKGROUND("Backgrounds"),
    SPECIAL("Effects & Display"),
}

internal data class CosmeticEntry(
    val id: String,
    val label: String,
    val category: CosmeticCategory,
)

private enum class CosmeticStatusFilter(val label: String) {
    ALL("All"),
    UNLOCKED("Unlocked"),
    LOCKED("Locked"),
}

private val TOMBSTONE_COSMETIC_IDS = setOf(
    "theme_achievement_gold",
    "theme_achievement_sapphire",
)

internal fun buildCosmeticCatalog(
    achievements: List<Achievement>,
    hiddenThemes: List<AppTheme>,
): List<CosmeticEntry> {
    val canonicalThemeIdByLower = hiddenThemes.associate { theme ->
        "theme_${theme.name.lowercase()}" to "theme_${theme.name}"
    }
    val rawIds = linkedSetOf<String>()

    hiddenThemes.forEach { theme ->
        rawIds += "theme_${theme.name}"
    }
    rawIds += allKnownCustomizationUnlockableIds()

    achievements.forEach { achievement ->
        achievement.unlockableId?.let { id ->
            if (id !in TOMBSTONE_COSMETIC_IDS && !id.startsWith("xp_")) {
                rawIds += id
            }
        }
        achievement.rewards?.forEach { reward ->
            if (
                reward.type != RewardType.EXPERIENCE &&
                reward.id !in TOMBSTONE_COSMETIC_IDS &&
                !reward.id.startsWith("xp_")
            ) {
                rawIds += reward.id
            }
        }
    }

    val seenCanonical = hashSetOf<String>()
    val entries = mutableListOf<CosmeticEntry>()
    for (rawId in rawIds) {
        val canonicalId = canonicalThemeIdByLower[rawId.lowercase()] ?: rawId
        if (!seenCanonical.add(canonicalId)) continue
        entries += CosmeticEntry(
            id = canonicalId,
            label = formatCosmeticLabel(canonicalId),
            category = classifyCosmeticCategory(canonicalId),
        )
    }

    return entries.sortedWith(
        compareBy<CosmeticEntry> { it.category.ordinal }
            .thenBy { it.label.lowercase() }
            .thenBy { it.id },
    )
}

internal fun normalizeUnlockedCosmetics(
    rawUnlockedIds: Set<String>,
    catalog: List<CosmeticEntry>,
): Set<String> {
    val canonicalByLower = catalog.associate { it.id.lowercase() to it.id }
    val catalogIds = catalog.mapTo(hashSetOf()) { it.id }
    return rawUnlockedIds.mapNotNullTo(linkedSetOf()) { raw ->
        when {
            raw in catalogIds -> raw
            else -> canonicalByLower[raw.lowercase()]
        }
    }
}

private fun classifyCosmeticCategory(id: String): CosmeticCategory = when {
    id.startsWith("theme_") -> CosmeticCategory.THEME
    id.startsWith("aura_") -> CosmeticCategory.AURA
    id.startsWith("title_") -> CosmeticCategory.TITLE
    id.startsWith("profile_nickname_effect_") -> CosmeticCategory.NICKNAME
    id.startsWith("avatar_frame_") -> CosmeticCategory.FRAME
    id.startsWith("badge_") || id.startsWith("home_badge_") -> CosmeticCategory.BADGE
    id.startsWith("special_background_") -> CosmeticCategory.BACKGROUND
    else -> CosmeticCategory.SPECIAL
}

private fun formatCosmeticLabel(id: String): String {
    if (id == CrystalMemorialIds.SILK) return "Crystal Moon Silk"
    if (id == CrystalMemorialIds.RELIC) return "Crystal Relic"
    val stripped = id
        .removePrefix("theme_")
        .removePrefix("aura_")
        .removePrefix("title_")
        .removePrefix("profile_nickname_effect_")
        .removePrefix("avatar_frame_")
        .removePrefix("home_badge_")
        .removePrefix("badge_")
        .removePrefix("special_background_")
        .removePrefix("special_navbar_")
        .removePrefix("special_")
        .removePrefix("display_")
        .removePrefix("profile_")
    return stripped
        .split('_')
        .filter { it.isNotBlank() }
        .joinToString(" ") { word ->
            word.lowercase().replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase() else ch.toString()
            }
        }
        .ifBlank { id }
}

@Composable
internal fun CosmeticUnlockManagerDialog(
    cosmetics: List<CosmeticEntry>,
    initialUnlockedIds: Set<String>,
    isApplying: Boolean,
    onDismiss: () -> Unit,
    onApplySelection: (Set<String>) -> Unit,
) {
    var selectedIds by remember(initialUnlockedIds) { mutableStateOf(initialUnlockedIds) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var statusFilter by rememberSaveable { mutableStateOf(CosmeticStatusFilter.ALL) }
    var categoryFilter by rememberSaveable { mutableStateOf<CosmeticCategory?>(null) }

    val filteredCosmetics = remember(
        cosmetics,
        selectedIds,
        searchQuery,
        statusFilter,
        categoryFilter,
    ) {
        val query = searchQuery.trim().lowercase()
        cosmetics.filter { item ->
            val isChecked = item.id in selectedIds
            val matchesStatus = when (statusFilter) {
                CosmeticStatusFilter.ALL -> true
                CosmeticStatusFilter.UNLOCKED -> isChecked
                CosmeticStatusFilter.LOCKED -> !isChecked
            }
            val matchesCategory = categoryFilter == null || item.category == categoryFilter
            val matchesQuery = query.isEmpty() ||
                item.label.lowercase().contains(query) ||
                item.id.lowercase().contains(query) ||
                item.category.label.lowercase().contains(query)

            matchesStatus && matchesCategory && matchesQuery
        }
    }

    val addedCount = remember(selectedIds, initialUnlockedIds) {
        (selectedIds - initialUnlockedIds).size
    }
    val removedCount = remember(selectedIds, initialUnlockedIds) {
        (initialUnlockedIds - selectedIds).size
    }
    val hasChanges = selectedIds != initialUnlockedIds

    Dialog(
        onDismissRequest = { if (!isApplying) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.86f),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Manage Cosmetics",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "${selectedIds.size} / ${cosmetics.size} unlocked",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            enabled = !isApplying && cosmetics.isNotEmpty(),
                            onClick = { selectedIds = cosmetics.mapTo(linkedSetOf()) { it.id } },
                        ) {
                            Text("All")
                        }
                        TextButton(
                            enabled = !isApplying && cosmetics.isNotEmpty(),
                            onClick = { selectedIds = emptySet() },
                        ) {
                            Text("None")
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("Search name, category, or ID") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Outlined.Clear, contentDescription = "Clear search")
                            }
                        }
                    },
                )

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CosmeticStatusFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = statusFilter == filter,
                            onClick = { statusFilter = filter },
                            label = { Text(filter.label) },
                        )
                    }
                    FilterChip(
                        selected = categoryFilter == null,
                        onClick = { categoryFilter = null },
                        label = { Text("All Types") },
                    )
                    CosmeticCategory.entries.forEach { category ->
                        FilterChip(
                            selected = categoryFilter == category,
                            onClick = {
                                categoryFilter = if (categoryFilter == category) null else category
                            },
                            label = { Text(category.label) },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Showing ${filteredCosmetics.size} of ${cosmetics.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            enabled = !isApplying && filteredCosmetics.isNotEmpty(),
                            onClick = {
                                selectedIds = selectedIds + filteredCosmetics.map { it.id }
                            },
                        ) {
                            Text("Select visible")
                        }
                        TextButton(
                            enabled = !isApplying && filteredCosmetics.isNotEmpty(),
                            onClick = {
                                selectedIds = selectedIds - filteredCosmetics.map { it.id }.toSet()
                            },
                        ) {
                            Text("Clear visible")
                        }
                    }
                }

                HorizontalDivider()

                if (filteredCosmetics.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "No cosmetics match the current filters.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(
                            items = filteredCosmetics,
                            key = { it.id },
                        ) { item ->
                            val isSelected = item.id in selectedIds
                            CosmeticSelectionRow(
                                item = item,
                                isSelected = isSelected,
                                enabled = !isApplying,
                                onToggle = {
                                    selectedIds = if (isSelected) {
                                        selectedIds - item.id
                                    } else {
                                        selectedIds + item.id
                                    }
                                },
                            )
                        }
                    }
                }

                HorizontalDivider()
                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (hasChanges) {
                            "+$addedCount unlock / -$removedCount lock"
                        } else {
                            "No pending changes"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (hasChanges) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            enabled = !isApplying,
                            onClick = onDismiss,
                        ) {
                            Text("Cancel")
                        }
                        Button(
                            enabled = hasChanges && !isApplying,
                            onClick = { onApplySelection(selectedIds) },
                        ) {
                            if (isApplying) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("Apply")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CosmeticSelectionRow(
    item: CosmeticEntry,
    isSelected: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onToggle),
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = isSelected,
                enabled = enabled,
                onCheckedChange = { onToggle() },
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = item.category.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
                Text(
                    text = item.id,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
