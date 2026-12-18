package ro.adi.nota

import android.provider.Settings as AndroidSettings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import kotlin.math.min
import kotlin.math.sin

/** O pată de lavă: unde se mișcă, cât de mare e și ce culoare ia din paletă. */
private class Blob(
    val x: Float, val y: Float,       // centrul în jurul căruia se mișcă (0..1)
    val ax: Float, val ay: Float,     // cât se abate pe orizontală și pe verticală
    val sx: Float, val sy: Float,     // viteza mișcării
    val px: Float, val py: Float,     // faza de pornire
    val radius: Float,                // raza, ca parte din latura mică a ecranului
    val color: Int,                   // indicele în paleta de 4 culori
)

private val blobs = listOf(
    Blob(0.25f, 0.30f, 0.22f, 0.30f, 0.21f, 0.15f, 0.0f, 1.3f, 0.62f, 0),
    Blob(0.75f, 0.25f, 0.20f, 0.28f, 0.17f, 0.19f, 2.1f, 0.4f, 0.55f, 1),
    Blob(0.50f, 0.55f, 0.30f, 0.34f, 0.13f, 0.11f, 4.0f, 2.6f, 0.70f, 2),
    Blob(0.20f, 0.80f, 0.22f, 0.22f, 0.19f, 0.17f, 1.1f, 3.5f, 0.58f, 3),
    Blob(0.80f, 0.75f, 0.20f, 0.26f, 0.15f, 0.23f, 3.3f, 5.0f, 0.60f, 0),
    Blob(0.55f, 0.15f, 0.30f, 0.18f, 0.10f, 0.14f, 5.2f, 0.9f, 0.48f, 1),
)

/** Paleta lavei, dedusă din culoarea primară a temei, care urmează coperta și Material You. */
private fun lavaPalette(primary: Color, dark: Boolean): List<Color> {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(primary.toArgb(), hsl)
    val saturation = hsl[1].coerceIn(0.45f, 0.9f)
    fun tone(shift: Float, lightness: Float) = Color(
        ColorUtils.HSLToColor(floatArrayOf((hsl[0] + shift + 360f) % 360f, saturation, lightness))
    )
    return if (dark) listOf(tone(0f, 0.50f), tone(28f, 0.42f), tone(-30f, 0.46f), tone(150f, 0.38f))
    else listOf(tone(0f, 0.62f), tone(28f, 0.70f), tone(-30f, 0.66f), tone(150f, 0.72f))
}

/**
 * Fundal de lavalamp: pete moi care plutesc încet. Culorile vin din tema curentă, deci se schimbă
 * odată cu coperta. Merge mai încet când muzica e oprită și stă pe loc dacă animațiile sunt oprite din sistem.
 */
@Composable
fun LavaBackground(
    playing: Boolean,
    modifier: Modifier = Modifier,
    tint: Color? = null,   // dacă lipsește, culorile vin din tema curentă
    intensity: Float = 1f, // cât de vizibile sunt petele
) {
    val context = LocalContext.current
    val animationsOff = remember {
        AndroidSettings.Global.getFloat(context.contentResolver, AndroidSettings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val speed by animateFloatAsState(if (playing) 1f else 0.3f, label = "lavaSpeed")
    val currentSpeed by rememberUpdatedState(speed)
    val time = remember { mutableFloatStateOf(12f) }

    LaunchedEffect(animationsOff) {
        if (animationsOff) return@LaunchedEffect
        var last = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { now ->
                if (last != 0L) time.floatValue += (now - last) / 1_000_000_000f * currentSpeed
                last = now
            }
        }
    }

    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.5f
    val base = tint ?: scheme.primary
    val palette = remember(base, dark) { lavaPalette(base, dark) }
    val strength = (if (dark) 0.55f else 0.50f) * intensity

    androidx.compose.foundation.layout.Box(
        modifier.fillMaxSize().drawBehind {
            val t = time.floatValue
            val side = min(size.width, size.height)
            for (blob in blobs) {
                val cx = size.width * (blob.x + blob.ax * sin(t * blob.sx + blob.px))
                val cy = size.height * (blob.y + blob.ay * sin(t * blob.sy + blob.py))
                val pulse = 1f + 0.12f * sin(t * 0.31f + blob.px)
                val r = side * blob.radius * pulse
                val color = palette[blob.color]
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to color.copy(alpha = strength),
                        0.55f to color.copy(alpha = strength * 0.55f),
                        1f to color.copy(alpha = 0f),
                        center = Offset(cx, cy),
                        radius = r,
                    ),
                    radius = r,
                    center = Offset(cx, cy),
                )
            }
        }
    )
}
