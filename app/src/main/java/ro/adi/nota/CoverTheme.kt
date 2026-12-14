package ro.adi.nota

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Colorează conținutul după coperta piesei; fără copertă colorată rămâne tema obișnuită. */
@Composable
fun CoverTheme(uri: String?, content: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val settings = Settings.get(context)
    val accent by produceState<FloatArray?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching { uri?.let { loadArt(context, it, 96) }?.let(::dominantColor) }.getOrNull()
        }
    }
    val base = MaterialTheme.colorScheme
    val dark = base.surface.luminance() < 0.5f
    val found = accent
    val tinted = if (found == null || !settings.coverColors) {
        base
    } else {
        coverScheme(base, found[0], found[1].coerceIn(0.35f, 0.75f), dark)
    }
    val target = if (dark && settings.pureBlack) tinted.copy(surface = Color.Black) else tinted

    val surface by animateColorAsState(target.surface, label = "surface")
    val primary by animateColorAsState(target.primary, label = "primary")
    val container by animateColorAsState(target.secondaryContainer, label = "container")
    MaterialTheme(
        colorScheme = target.copy(surface = surface, primary = primary, secondaryContainer = container),
        content = content,
    )
}

/** Nuanța și saturația dominante, ca [hue, saturation]. */
fun dominantColor(bitmap: Bitmap): FloatArray? {
    val readable = bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return null
    val small = Bitmap.createScaledBitmap(readable, 32, 32, true)
    val pixels = IntArray(32 * 32)
    small.getPixels(pixels, 0, 32, 0, 0, 32, 32)

    val weight = FloatArray(36)
    val saturation = FloatArray(36)
    val hsl = FloatArray(3)
    for (pixel in pixels) {
        ColorUtils.colorToHSL(pixel, hsl)
        val w = hsl[1] * (1f - abs(2f * hsl[2] - 1f))
        val bucket = (hsl[0] / 10f).toInt().coerceIn(0, 35)
        weight[bucket] += w
        saturation[bucket] += hsl[1] * w
    }
    val best = weight.indices.maxByOrNull { weight[it] } ?: return null
    if (weight[best] < 12f) return null
    return floatArrayOf(best * 10f + 5f, saturation[best] / weight[best])
}

private fun hsl(h: Float, s: Float, l: Float) = Color(ColorUtils.HSLToColor(floatArrayOf(h, s.coerceIn(0f, 1f), l)))

private fun coverScheme(base: ColorScheme, h: Float, s: Float, dark: Boolean): ColorScheme =
    if (dark) {
        base.copy(
            primary = hsl(h, s, 0.78f),
            onPrimary = hsl(h, s, 0.14f),
            secondaryContainer = hsl(h, s * 0.6f, 0.28f),
            onSecondaryContainer = hsl(h, s * 0.5f, 0.92f),
            surface = hsl(h, s * 0.45f, 0.11f),
            onSurface = hsl(h, 0.2f, 0.93f),
            onSurfaceVariant = hsl(h, 0.2f, 0.78f),
            surfaceContainerHighest = hsl(h, s * 0.4f, 0.24f),
        )
    } else {
        base.copy(
            primary = hsl(h, s, 0.32f),
            onPrimary = Color.White,
            secondaryContainer = hsl(h, s, 0.84f),
            onSecondaryContainer = hsl(h, s, 0.14f),
            surface = hsl(h, s * 0.8f, 0.94f),
            onSurface = hsl(h, 0.25f, 0.10f),
            onSurfaceVariant = hsl(h, 0.2f, 0.30f),
            surfaceContainerHighest = hsl(h, s * 0.5f, 0.86f),
        )
    }
