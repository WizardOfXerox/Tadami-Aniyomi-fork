package eu.kanade.presentation.more.settings.screen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

private enum class XpEditorMode(val label: String) {
    BY_LEVEL("By Level"),
    BY_XP("By Total XP"),
}

private const val MAX_EDITOR_LEVEL = 500
private const val MAX_EDITOR_XP = 999_999_999

@Composable
internal fun ProfileXpEditorDialog(
    currentLevel: Int,
    currentTotalXp: Int,
    isApplying: Boolean,
    calculateLevel: (Int) -> Int,
    xpForLevel: (Int) -> Int,
    onDismiss: () -> Unit,
    onApplyTotalXp: (Int) -> Unit,
) {
    var mode by rememberSaveable { mutableStateOf(XpEditorMode.BY_LEVEL) }
    var levelInput by rememberSaveable(currentLevel) { mutableStateOf(currentLevel.coerceAtLeast(1).toString()) }
    var xpInput by rememberSaveable(currentTotalXp) { mutableStateOf(currentTotalXp.coerceAtLeast(0).toString()) }

    val parsedLevel = levelInput.toIntOrNull()?.takeIf { it in 1..MAX_EDITOR_LEVEL }
    val parsedXp = xpInput.toIntOrNull()?.takeIf { it in 0..MAX_EDITOR_XP }

    val targetTotalXp = remember(mode, parsedLevel, parsedXp) {
        when (mode) {
            XpEditorMode.BY_LEVEL -> parsedLevel?.let(xpForLevel)
            XpEditorMode.BY_XP -> parsedXp
        }
    }
    val resultingLevel = remember(targetTotalXp) {
        targetTotalXp?.let(calculateLevel)
    }

    Dialog(onDismissRequest = { if (!isApplying) onDismiss() }) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Profile XP & Level Editor",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Current: Level $currentLevel • $currentTotalXp XP",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    XpEditorMode.entries.forEach { entry ->
                        FilterChip(
                            selected = mode == entry,
                            onClick = { mode = entry },
                            label = { Text(entry.label) },
                        )
                    }
                }

                when (mode) {
                    XpEditorMode.BY_LEVEL -> {
                        OutlinedTextField(
                            value = levelInput,
                            onValueChange = { raw ->
                                levelInput = raw.filter(Char::isDigit).take(4)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("Target Level (1–$MAX_EDITOR_LEVEL)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            isError = parsedLevel == null,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(1, 10, 25, 50, 100, 250).forEach { preset ->
                                FilterChip(
                                    selected = parsedLevel == preset,
                                    onClick = { levelInput = preset.toString() },
                                    label = { Text("Lv $preset") },
                                )
                            }
                        }
                        Text(
                            text = if (targetTotalXp != null && resultingLevel != null) {
                                "Required XP: $targetTotalXp XP (Level $resultingLevel)"
                            } else {
                                "Enter a level between 1 and $MAX_EDITOR_LEVEL"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (targetTotalXp != null) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                        )
                    }
                    XpEditorMode.BY_XP -> {
                        OutlinedTextField(
                            value = xpInput,
                            onValueChange = { raw ->
                                xpInput = raw.filter(Char::isDigit).take(9)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("Total XP (0–$MAX_EDITOR_XP)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            isError = parsedXp == null,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(0, 1_000, 10_000, 100_000, 1_000_000).forEach { preset ->
                                FilterChip(
                                    selected = parsedXp == preset,
                                    onClick = { xpInput = preset.toString() },
                                    label = { Text(preset.toString()) },
                                )
                            }
                        }
                        Text(
                            text = if (resultingLevel != null) {
                                "Resulting Level: Level $resultingLevel"
                            } else {
                                "Enter a valid XP value"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (resultingLevel != null) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    OutlinedButton(
                        enabled = !isApplying,
                        onClick = onDismiss,
                    ) {
                        Text("Cancel")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        enabled = targetTotalXp != null && !isApplying,
                        onClick = { targetTotalXp?.let(onApplyTotalXp) },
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
