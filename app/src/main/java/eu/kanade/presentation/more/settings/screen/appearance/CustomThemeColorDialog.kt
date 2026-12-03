package eu.kanade.presentation.more.settings.screen.appearance

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.i18n.stringResource

private val CUSTOM_THEME_PRESETS = listOf(
    0xFF6750A4.toInt(),
    0xFF006B78.toInt(),
    0xFF2196F3.toInt(),
    0xFF009688.toInt(),
    0xFF4CAF50.toInt(),
    0xFFF48024.toInt(),
    0xFFE91E63.toInt(),
    0xFFB00020.toInt(),
    0xFF795548.toInt(),
    0xFF607D8B.toInt(),
)

internal fun formatRgbHex(argb: Int): String {
    return String.format("#%06X", argb and 0xFFFFFF)
}

internal fun parseRgbHexColor(input: String): Int? {
    val clean = input.trim().removePrefix("#")
    if (clean.length != 6 && clean.length != 8) return null
    val parsed = clean.toLongOrNull(16) ?: return null
    val rgb = if (clean.length == 6) {
        0xFF000000L or parsed
    } else {
        0xFF000000L or (parsed and 0x00FFFFFFL)
    }
    return rgb.toInt()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CustomThemeColorDialog(
    initialColorArgb: Int,
    onDismissRequest: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var selectedArgb by remember(initialColorArgb) {
        mutableIntStateOf(initialColorArgb or 0xFF000000.toInt())
    }
    var hexInput by remember(initialColorArgb) {
        mutableStateOf(formatRgbHex(initialColorArgb))
    }
    val parsedHex = remember(hexInput) { parseRgbHexColor(hexInput) }

    val r = (selectedArgb shr 16) and 0xFF
    val g = (selectedArgb shr 8) and 0xFF
    val b = selectedArgb and 0xFF

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringResource(AYMR.strings.pref_custom_theme_color)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color(selectedArgb))
                            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                    )
                    OutlinedTextField(
                        value = hexInput,
                        onValueChange = { text ->
                            hexInput = text
                            parseRgbHexColor(text)?.let { selectedArgb = it }
                        },
                        label = { Text(stringResource(AYMR.strings.pref_custom_theme_color_hex)) },
                        singleLine = true,
                        isError = parsedHex == null,
                        supportingText = if (parsedHex == null) {
                            { Text(stringResource(AYMR.strings.custom_theme_color_invalid_hex)) }
                        } else {
                            null
                        },
                        modifier = Modifier.weight(1f),
                    )
                }

                Text(
                    text = stringResource(AYMR.strings.pref_custom_theme_color_presets),
                    style = MaterialTheme.typography.labelMedium,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CUSTOM_THEME_PRESETS.forEach { preset ->
                        val isCurrent = (preset and 0xFFFFFF) == (selectedArgb and 0xFFFFFF)
                        val borderTint = if (isCurrent) {
                            if (Color(preset).luminance() > 0.5f) Color.Black else Color.White
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        }
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color(preset))
                                .border(if (isCurrent) 2.dp else 1.dp, borderTint, CircleShape)
                                .clickable {
                                    selectedArgb = preset
                                    hexInput = formatRgbHex(preset)
                                },
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))
                ChannelSlider(
                    label = "R: $r",
                    value = r,
                    tint = Color(0xFFE53935),
                    onValueChange = { nextR ->
                        val updated = Color(nextR / 255f, g / 255f, b / 255f).toArgb()
                        selectedArgb = updated
                        hexInput = formatRgbHex(updated)
                    },
                )
                ChannelSlider(
                    label = "G: $g",
                    value = g,
                    tint = Color(0xFF43A047),
                    onValueChange = { nextG ->
                        val updated = Color(r / 255f, nextG / 255f, b / 255f).toArgb()
                        selectedArgb = updated
                        hexInput = formatRgbHex(updated)
                    },
                )
                ChannelSlider(
                    label = "B: $b",
                    value = b,
                    tint = Color(0xFF1E88E5),
                    onValueChange = { nextB ->
                        val updated = Color(r / 255f, g / 255f, nextB / 255f).toArgb()
                        selectedArgb = updated
                        hexInput = formatRgbHex(updated)
                    },
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = parsedHex != null,
                onClick = { onConfirm(parsedHex ?: selectedArgb) },
            ) {
                Text(stringResource(MR.strings.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text(stringResource(MR.strings.action_cancel))
            }
        },
    )
}

@Composable
private fun ChannelSlider(
    label: String,
    value: Int,
    tint: Color,
    onValueChange: (Int) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        Slider(
            value = value.toFloat(),
            onValueChange = { onValueChange(it.toInt().coerceIn(0, 255)) },
            valueRange = 0f..255f,
            colors = SliderDefaults.colors(thumbColor = tint, activeTrackColor = tint),
        )
    }
}
