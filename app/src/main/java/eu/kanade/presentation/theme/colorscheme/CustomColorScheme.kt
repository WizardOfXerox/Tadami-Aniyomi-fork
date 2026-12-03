package eu.kanade.presentation.theme.colorscheme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.math.abs

/**
 * Generates cohesive Material 3 light and dark schemes from any arbitrary ARGB seed color.
 */
internal class CustomColorScheme(seedArgb: Int) : BaseColorScheme() {

    private val opaqueSeedArgb = seedArgb or 0xFF000000.toInt()

    private fun hslTone(
        hueShift: Float = 0f,
        saturationScale: Float = 1f,
        targetLightness: Float,
    ): Color {
        val r = ((opaqueSeedArgb ushr 16) and 0xFF) / 255f
        val g = ((opaqueSeedArgb ushr 8) and 0xFF) / 255f
        val b = (opaqueSeedArgb and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        val rawHue = when {
            delta == 0f -> 0f
            max == r -> 60f * (((g - b) / delta) % 6f)
            max == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }
        val l = (max + min) / 2f
        val rawSat = if (delta == 0f) 0f else delta / (1f - abs(2f * l - 1f))

        val hue = ((rawHue + hueShift) % 360f + 360f) % 360f
        val sat = (rawSat * saturationScale).coerceIn(0f, 1f)
        val light = targetLightness.coerceIn(0f, 1f)

        val c = (1f - abs(2f * light - 1f)) * sat
        val x = c * (1f - abs((hue / 60f) % 2f - 1f))
        val m = light - c / 2f
        val (r1, g1, b1) = when {
            hue < 60f -> Triple(c, x, 0f)
            hue < 120f -> Triple(x, c, 0f)
            hue < 180f -> Triple(0f, c, x)
            hue < 240f -> Triple(0f, x, c)
            hue < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return Color(
            red = (r1 + m).coerceIn(0f, 1f),
            green = (g1 + m).coerceIn(0f, 1f),
            blue = (b1 + m).coerceIn(0f, 1f),
            alpha = 1f,
        )
    }

    private fun contrastOn(background: Color): Color {
        return if (background.luminance() > 0.42f) Color(0xFF15151A) else Color(0xFFFFFFFF)
    }

    override val darkScheme: ColorScheme = run {
        val primary = hslTone(targetLightness = 0.72f)
        val primaryContainer = hslTone(saturationScale = 0.78f, targetLightness = 0.27f)
        val secondary = hslTone(hueShift = 28f, saturationScale = 0.65f, targetLightness = 0.74f)
        val secondaryContainer = hslTone(hueShift = 28f, saturationScale = 0.60f, targetLightness = 0.25f)
        val tertiary = hslTone(hueShift = -48f, saturationScale = 0.70f, targetLightness = 0.76f)
        val tertiaryContainer = hslTone(hueShift = -48f, saturationScale = 0.60f, targetLightness = 0.26f)

        darkColorScheme(
            primary = primary,
            onPrimary = contrastOn(primary),
            primaryContainer = primaryContainer,
            onPrimaryContainer = hslTone(saturationScale = 0.9f, targetLightness = 0.90f),
            inversePrimary = hslTone(targetLightness = 0.42f),

            secondary = secondary,
            onSecondary = contrastOn(secondary),
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = hslTone(hueShift = 28f, saturationScale = 0.8f, targetLightness = 0.90f),

            tertiary = tertiary,
            onTertiary = contrastOn(tertiary),
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = hslTone(hueShift = -48f, saturationScale = 0.8f, targetLightness = 0.90f),

            background = hslTone(saturationScale = 0.18f, targetLightness = 0.06f),
            onBackground = Color(0xFFECEBF2),
            surface = hslTone(saturationScale = 0.18f, targetLightness = 0.07f),
            onSurface = Color(0xFFECEBF2),
            surfaceVariant = hslTone(saturationScale = 0.22f, targetLightness = 0.17f),
            onSurfaceVariant = Color(0xFFC8C5D4),
            surfaceTint = primary,
            inverseSurface = Color(0xFFE6E4EE),
            inverseOnSurface = Color(0xFF282730),

            outline = hslTone(saturationScale = 0.20f, targetLightness = 0.56f),
            outlineVariant = hslTone(saturationScale = 0.20f, targetLightness = 0.26f),

            error = Color(0xFFFFB4AB),
            onError = Color(0xFF690005),
            errorContainer = Color(0xFF93000A),
            onErrorContainer = Color(0xFFFFDAD6),

            scrim = Color(0xFF000000),

            surfaceDim = hslTone(saturationScale = 0.18f, targetLightness = 0.06f),
            surfaceBright = hslTone(saturationScale = 0.22f, targetLightness = 0.22f),
            surfaceContainerLowest = hslTone(saturationScale = 0.16f, targetLightness = 0.04f),
            surfaceContainerLow = hslTone(saturationScale = 0.18f, targetLightness = 0.09f),
            surfaceContainer = hslTone(saturationScale = 0.20f, targetLightness = 0.12f),
            surfaceContainerHigh = hslTone(saturationScale = 0.21f, targetLightness = 0.15f),
            surfaceContainerHighest = hslTone(saturationScale = 0.22f, targetLightness = 0.19f),
        )
    }

    override val lightScheme: ColorScheme = run {
        val primary = hslTone(targetLightness = 0.42f)
        val primaryContainer = hslTone(saturationScale = 0.85f, targetLightness = 0.88f)
        val secondary = hslTone(hueShift = 28f, saturationScale = 0.65f, targetLightness = 0.44f)
        val secondaryContainer = hslTone(hueShift = 28f, saturationScale = 0.72f, targetLightness = 0.89f)
        val tertiary = hslTone(hueShift = -48f, saturationScale = 0.70f, targetLightness = 0.40f)
        val tertiaryContainer = hslTone(hueShift = -48f, saturationScale = 0.75f, targetLightness = 0.88f)

        lightColorScheme(
            primary = primary,
            onPrimary = contrastOn(primary),
            primaryContainer = primaryContainer,
            onPrimaryContainer = hslTone(saturationScale = 0.90f, targetLightness = 0.14f),
            inversePrimary = hslTone(targetLightness = 0.75f),

            secondary = secondary,
            onSecondary = contrastOn(secondary),
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = hslTone(hueShift = 28f, saturationScale = 0.80f, targetLightness = 0.14f),

            tertiary = tertiary,
            onTertiary = contrastOn(tertiary),
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = hslTone(hueShift = -48f, saturationScale = 0.80f, targetLightness = 0.14f),

            background = hslTone(saturationScale = 0.25f, targetLightness = 0.98f),
            onBackground = Color(0xFF1A1A22),
            surface = hslTone(saturationScale = 0.25f, targetLightness = 0.98f),
            onSurface = Color(0xFF1A1A22),
            surfaceVariant = hslTone(saturationScale = 0.28f, targetLightness = 0.90f),
            onSurfaceVariant = Color(0xFF474654),
            surfaceTint = primary,
            inverseSurface = Color(0xFF2F2E37),
            inverseOnSurface = Color(0xFFF3F1FA),

            outline = hslTone(saturationScale = 0.20f, targetLightness = 0.48f),
            outlineVariant = hslTone(saturationScale = 0.24f, targetLightness = 0.78f),

            error = Color(0xFFBA1A1A),
            onError = Color(0xFFFFFFFF),
            errorContainer = Color(0xFFFFDAD6),
            onErrorContainer = Color(0xFF410002),

            scrim = Color(0xFF000000),

            surfaceDim = hslTone(saturationScale = 0.25f, targetLightness = 0.87f),
            surfaceBright = hslTone(saturationScale = 0.25f, targetLightness = 0.98f),
            surfaceContainerLowest = Color(0xFFFFFFFF),
            surfaceContainerLow = hslTone(saturationScale = 0.25f, targetLightness = 0.96f),
            surfaceContainer = hslTone(saturationScale = 0.25f, targetLightness = 0.94f),
            surfaceContainerHigh = hslTone(saturationScale = 0.26f, targetLightness = 0.92f),
            surfaceContainerHighest = hslTone(saturationScale = 0.26f, targetLightness = 0.89f),
        )
    }
}
