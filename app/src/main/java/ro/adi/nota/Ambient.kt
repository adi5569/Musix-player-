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
    val target = found?.let {
        Color(ColorUtils.HSLToColor(floatArrayOf(it[0], it[1].coerceIn(0.5f, 0.9f), 0.5f)))
    }
    val tint by animateColorAsState(target ?: MaterialTheme.colorScheme.primary, label = "ambient")
    // Aceeași animație de lavă ca pe ecranul de redare, dar mai calmă și mai discretă, în culorile imaginii.
    LavaBackground(playing = false, modifier = modifier, tint = tint, intensity = if (dark) 0.85f else 0.75f)
}
