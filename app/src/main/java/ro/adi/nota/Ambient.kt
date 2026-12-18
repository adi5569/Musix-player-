package ro.adi.nota

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Strălucire discretă în partea de sus a paginii, în culoarea dominantă a copertei sau a avatarului.
 * Încearcă pe rând imaginile date, până găsește una cu culoare; dacă nu găsește, nu apare nimic.
 */
@Composable
fun AmbientGlow(uris: List<String>, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val accent by produceState<FloatArray?>(null, uris) {
        value = withContext(Dispatchers.IO) {
            uris.firstNotNullOfOrNull { uri ->
                runCatching { loadArt(context, uri, 96)?.let(::dominantColor) }.getOrNull()
            }
        }
    }
    val found = accent
    val target = if (found == null) {
        Color.Transparent
    } else {
        Color(
            ColorUtils.HSLToColor(
                floatArrayOf(found[0], found[1].coerceIn(0.5f, 0.9f), if (dark) 0.36f else 0.62f)
            )
        )
    }
    val color by animateColorAsState(target, label = "ambient")
    androidx.compose.foundation.layout.Box(
        modifier
            .fillMaxWidth()
            .fillMaxHeight(0.62f)
            .background(
                Brush.verticalGradient(
                    0f to color.copy(alpha = color.alpha * if (dark) 0.90f else 0.70f),
                    0.25f to color.copy(alpha = color.alpha * if (dark) 0.64f else 0.50f),
                    0.5f to color.copy(alpha = color.alpha * if (dark) 0.34f else 0.26f),
                    0.75f to color.copy(alpha = color.alpha * if (dark) 0.12f else 0.09f),
                    1f to Color.Transparent,
                )
            )
    )
}
