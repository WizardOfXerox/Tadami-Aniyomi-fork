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
import tachiyomi.domain.achievement.model.Achievement
import tachiyomi.domain.achievement.model.AchievementCategory

private enum class AchievementStatusFilter(val label: String) {
    ALL("All"),
    UNLOCKED("Unlocked"),
    LOCKED("Locked"),
}

@Composable
internal fun AchievementUnlockManagerDialog(
    achievements: List<Achievement>,
    initialUnlockedIds: Set<String>,
    isApplying: Boolean,
    onDismiss: () -> Unit,
    onApplySelection: (Set<String>) -> Unit,
    onUnlockAll: () -> Unit,
    onLockAll: () -> Unit,
) {
    var selectedIds by remember(initialUnlockedIds) { mutableStateOf(initialUnlockedIds) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var statusFilter by rememberSaveable { mutableStateOf(AchievementStatusFilter.ALL) }
    var categoryFilter by rememberSaveable { mutableStateOf<AchievementCategory?>(null) }

    val filteredAchievements = remember(
        achievements,
        selectedIds,
        searchQuery,
        statusFilter,
        categoryFilter,
    ) {
        val query = searchQuery.trim().lowercase()
        achievements.filter { achievement ->
            val isChecked = achievement.id in selectedIds
            val matchesStatus = when (statusFilter) {
                AchievementStatusFilter.ALL -> true
                AchievementStatusFilter.UNLOCKED -> isChecked
                AchievementStatusFilter.LOCKED -> !isChecked
            }
            val matchesCategory = categoryFilter == null || achievement.category == categoryFilter
            val matchesQuery = query.isEmpty() ||
                achievement.title.lowercase().contains(query) ||
                achievement.id.lowercase().contains(query) ||
                (achievement.description?.lowercase()?.contains(query) == true) ||
                (achievement.unlockableId?.lowercase()?.contains(query) == true) ||
                (achievement.rewards?.any {
                    it.id.lowercase().contains(query) || it.title.lowercase().contains(query)
                } == true)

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
                            text = "Manage Achievements",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "${selectedIds.size} / ${achievements.size} selected as unlocked",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            enabled = !isApplying && achievements.isNotEmpty(),
                            onClick = onUnlockAll,
                        ) {
                            Text("All")
                        }
                        TextButton(
                            enabled = !isApplying && achievements.isNotEmpty(),
                            onClick = onLockAll,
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
                    placeholder = { Text("Search title, description, id, or reward") },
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
                    AchievementStatusFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = statusFilter == filter,
                            onClick = { statusFilter = filter },
                            label = { Text(filter.label) },
                        )
                    }
                    FilterChip(
                        selected = categoryFilter == null,
                        onClick = { categoryFilter = null },
                        label = { Text("All Categories") },
                    )
                    AchievementCategory.entries.forEach { category ->
                        FilterChip(
                            selected = categoryFilter == category,
                            onClick = {
                                categoryFilter = if (categoryFilter == category) null else category
                            },
                            label = { Text(category.displayLabel()) },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Showing ${filteredAchievements.size} of ${achievements.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            enabled = !isApplying && filteredAchievements.isNotEmpty(),
                            onClick = {
                                selectedIds = selectedIds + filteredAchievements.map { it.id }
                            },
                        ) {
                            Text("Select visible")
                        }
                        TextButton(
                            enabled = !isApplying && filteredAchievements.isNotEmpty(),
                            onClick = {
                                selectedIds = selectedIds - filteredAchievements.map { it.id }.toSet()
                            },
                        ) {
                            Text("Clear visible")
                        }
                    }
                }

                HorizontalDivider()

                if (filteredAchievements.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "No achievements match the current filters.",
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
                            items = filteredAchievements,
                            key = { it.id },
                        ) { achievement ->
                            val isSelected = achievement.id in selectedIds
                            AchievementSelectionRow(
                                achievement = achievement,
                                isSelected = isSelected,
                                enabled = !isApplying,
                                onToggle = {
                                    selectedIds = if (isSelected) {
                                        selectedIds - achievement.id
                                    } else {
                                        selectedIds + achievement.id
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
private fun AchievementSelectionRow(
    achievement: Achievement,
    isSelected: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val rewardCount = remember(achievement) {
        buildSet {
            achievement.unlockableId?.let(::add)
            achievement.rewards?.forEach { add(it.id) }
        }.size
    }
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
                        text = achievement.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (achievement.isHidden || achievement.isSecret) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                        ) {
                            Text(
                                text = if (achievement.isSecret) "Secret" else "Hidden",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
                if (!achievement.description.isNullOrBlank()) {
                    Text(
                        text = achievement.description.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val rewardSuffix = if (rewardCount > 0) " • $rewardCount reward(s)" else ""
                Text(
                    text = "${achievement.category.displayLabel()} • +${achievement.points} XP$rewardSuffix",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

private fun AchievementCategory.displayLabel(): String = when (this) {
    AchievementCategory.ANIME -> "Anime"
    AchievementCategory.MANGA -> "Manga"
    AchievementCategory.BOTH -> "Both"
    AchievementCategory.SECRET -> "Secret"
    AchievementCategory.NOVEL -> "Novel"
}
