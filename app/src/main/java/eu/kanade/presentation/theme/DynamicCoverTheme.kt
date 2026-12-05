package eu.kanade.presentation.theme

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.util.LruCache
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import coil3.BitmapImage
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.domain.ui.model.EInkProfile
import eu.kanade.presentation.theme.colorscheme.CustomColorScheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlin.math.abs

private object DynamicCoverSeedCache {
    private val cache = LruCache<String, Int>(64)

    fun get(key: String): Int? = synchronized(cache) { cache.get(key) }

    fun put(key: String, seedArgb: Int) {
        synchronized(cache) {
            cache.put(key, seedArgb)
        }
    }
}

/**
 * Extracts a vibrant Material 3 seed color from an ARGB pixel buffer using
 * quantized HSV hue buckets weighted by saturation and mid-range value.
 */
internal fun extractVibrantSeedArgb(pixels: IntArray): Int? {
    if (pixels.isEmpty()) return null

    val bucketCount = 24
    val bucketWeights = FloatArray(bucketCount)
    val bucketR = FloatArray(bucketCount)
    val bucketG = FloatArray(bucketCount)
    val bucketB = FloatArray(bucketCount)
    val hsv = FloatArray(3)

    var hasVibrant = false
    for (pixel in pixels) {
        val alpha = (pixel ushr 24) and 0xFF
        if (alpha < 128) continue

        val r = (pixel ushr 16) and 0xFF
        val g = (pixel ushr 8) and 0xFF
        val b = pixel and 0xFF
        rgbToHsv(r, g, b, hsv)

        val hue = hsv[0]
        val sat = hsv[1]
        val value = hsv[2]
        if (sat < 0.20f || value < 0.14f || value > 0.94f) continue

        hasVibrant = true
        val bucket = ((hue / 15f).toInt()).coerceIn(0, bucketCount - 1)
        val lightnessPreference = (1f - abs(value - 0.55f)).coerceAtLeast(0.25f)
        val weight = (0.25f + sat * 1.5f) * lightnessPreference

        bucketWeights[bucket] += weight
        bucketR[bucket] += r * weight
        bucketG[bucket] += g * weight
        bucketB[bucket] += b * weight
    }

    if (!hasVibrant) return null

    var bestBucket = 0
    for (i in 1 until bucketCount) {
        if (bucketWeights[i] > bucketWeights[bestBucket]) {
            bestBucket = i
        }
    }
    val bestWeight = bucketWeights[bestBucket]
    if (bestWeight <= 0f) return null

    val avgR = (bucketR[bestBucket] / bestWeight).toInt().coerceIn(0, 255)
    val avgG = (bucketG[bestBucket] / bestWeight).toInt().coerceIn(0, 255)
    val avgB = (bucketB[bestBucket] / bestWeight).toInt().coerceIn(0, 255)

    rgbToHsv(avgR, avgG, avgB, hsv)
    hsv[1] = hsv[1].coerceIn(0.45f, 0.85f)
    hsv[2] = hsv[2].coerceIn(0.45f, 0.82f)
    return hsvToOpaqueArgb(hsv[0], hsv[1], hsv[2])
}

private fun hsvToOpaqueArgb(hue: Float, sat: Float, value: Float): Int {
    val c = value * sat
    val hPrime = (hue / 60f) % 6f
    val x = c * (1f - abs((hPrime % 2f) - 1f))
    val m = value - c
    val (r1, g1, b1) = when {
        hPrime < 1f -> Triple(c, x, 0f)
        hPrime < 2f -> Triple(x, c, 0f)
        hPrime < 3f -> Triple(0f, c, x)
        hPrime < 4f -> Triple(0f, x, c)
        hPrime < 5f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val ri = ((r1 + m) * 255f).toInt().coerceIn(0, 255)
    val gi = ((g1 + m) * 255f).toInt().coerceIn(0, 255)
    val bi = ((b1 + m) * 255f).toInt().coerceIn(0, 255)
    return (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
}

internal fun extractVibrantSeedArgb(bitmap: Bitmap): Int? {
    val scaled = if (bitmap.width > 48 || bitmap.height > 48) {
        Bitmap.createScaledBitmap(bitmap, 48, 48, true)
    } else {
        bitmap
    }
    val pixels = IntArray(scaled.width * scaled.height)
    scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
    if (scaled !== bitmap) {
        scaled.recycle()
    }
    return extractVibrantSeedArgb(pixels)
}

private fun rgbToHsv(r: Int, g: Int, b: Int, out: FloatArray) {
    val rf = r / 255f
    val gf = g / 255f
    val bf = b / 255f
    val max = maxOf(rf, gf, bf)
    val min = minOf(rf, gf, bf)
    val delta = max - min
    val hue = when {
        delta == 0f -> 0f
        max == rf -> 60f * (((gf - bf) / delta) % 6f)
        max == gf -> 60f * (((bf - rf) / delta) + 2f)
        else -> 60f * (((rf - gf) / delta) + 4f)
    }
    out[0] = (hue % 360f + 360f) % 360f
    out[1] = if (max == 0f) 0f else delta / max
    out[2] = max
}

/**
 * Applies a dynamic cover-derived palette over [LocalAuroraColors] and [MaterialTheme]
 * when [UiPreferences.dynamicCoverTheme] is enabled.
 */
@Composable
fun DynamicCoverThemeOverlay(
    coverData: Any?,
    cacheKey: String?,
    content: @Composable () -> Unit,
) {
    val uiPreferences = remember { Injekt.get<UiPreferences>() }
    val enabled by uiPreferences.dynamicCoverTheme().collectAsState()
    val isAmoled by uiPreferences.themeDarkAmoled().collectAsState()
    val eInkProfile by uiPreferences.eInkProfile().collectAsState()
    val eInkThemeMode by uiPreferences.eInkThemeMode().collectAsState()
    val isDark = resolveEInkThemeIsDark(
        eInkProfile = eInkProfile,
        eInkThemeMode = eInkThemeMode,
        isSystemDarkTheme = isSystemInDarkTheme(),
    )

    if (!enabled || coverData == null || cacheKey.isNullOrBlank() || eInkProfile == EInkProfile.MONOCHROME) {
        content()
        return
    }

    val context = LocalContext.current
    var seedArgb by remember(cacheKey) {
        mutableStateOf(DynamicCoverSeedCache.get(cacheKey))
    }

    LaunchedEffect(cacheKey, coverData) {
        val cached = DynamicCoverSeedCache.get(cacheKey)
        if (cached != null) {
            seedArgb = cached
            return@LaunchedEffect
        }
        val extracted = withContext(Dispatchers.IO) {
            runCatching {
                val request = ImageRequest.Builder(context)
                    .data(coverData)
                    .size(96, 96)
                    .allowHardware(false)
                    .build()
                val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult
                val image = result?.image ?: return@runCatching null
                val bitmap = (image as? BitmapImage)?.bitmap ?: image.toBitmap()
                extractVibrantSeedArgb(bitmap)
            }.getOrNull()
        }
        if (extracted != null) {
            DynamicCoverSeedCache.put(cacheKey, extracted)
            seedArgb = extracted
        }
    }

    val activeSeed = seedArgb
    if (activeSeed == null) {
        content()
        return
    }

    val colorScheme = remember(activeSeed, isDark, isAmoled) {
        CustomColorScheme(activeSeed).getColorScheme(isDark = isDark, isAmoled = isAmoled)
    }
    val auroraColors = remember(colorScheme, isDark, isAmoled, eInkProfile) {
        AuroraColors.fromColorScheme(
            colorScheme = colorScheme,
            isDark = isDark,
            isAmoled = isAmoled,
            eInkProfile = eInkProfile,
        )
    }

    CompositionLocalProvider(LocalAuroraColors provides auroraColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MaterialTheme.typography,
            content = content,
        )
    }
}
