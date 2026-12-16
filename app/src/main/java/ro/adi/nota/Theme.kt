package ro.adi.nota

import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.ColorScheme
import androidx.core.graphics.ColorUtils

// Accent portocaliu pentru telefoanele fără Dynamic Color (sub Android 12).
private val LightColors = lightColorScheme(
    primary = Color(0xFF9A4600),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBC8),
    onPrimaryContainer = Color(0xFF321300),
    secondaryContainer = Color(0xFFFFDBC8),
    onSecondaryContainer = Color(0xFF2B160A),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB68B),
    onPrimary = Color(0xFF522300),
    primaryContainer = Color(0xFF753400),
    onPrimaryContainer = Color(0xFFFFDBC8),
    secondaryContainer = Color(0xFF5C4032),
    onSecondaryContainer = Color(0xFFFFDBC8),
)

private fun tone(hue: Float, saturation: Float, lightness: Float) =
    Color(ColorUtils.HSLToColor(floatArrayOf(hue, saturation, lightness)))

private fun accentColors(accent: Accent, dark: Boolean): ColorScheme {
    val h = accent.hue ?: return if (dark) DarkColors else LightColors
    return if (dark) {
        darkColorScheme(
            primary = tone(h, 0.9f, 0.78f),
            onPrimary = tone(h, 0.9f, 0.14f),
            primaryContainer = tone(h, 0.7f, 0.28f),
            onPrimaryContainer = tone(h, 0.9f, 0.9f),
            secondaryContainer = tone(h, 0.4f, 0.27f),
            onSecondaryContainer = tone(h, 0.6f, 0.9f),
        )
    } else {
        lightColorScheme(
            primary = tone(h, 0.75f, 0.32f),
            onPrimary = Color.White,
            primaryContainer = tone(h, 0.9f, 0.88f),
            onPrimaryContainer = tone(h, 0.9f, 0.12f),
            secondaryContainer = tone(h, 0.7f, 0.88f),
            onSecondaryContainer = tone(h, 0.6f, 0.14f),
        )
    }
}

@Composable
fun MusixTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val settings = Settings.get(context)
    val dark = when (settings.theme) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    var colors = when {
        Build.VERSION.SDK_INT >= 31 && settings.dynamicColor ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> accentColors(settings.accent, dark)
    }
    if (dark && settings.pureBlack) {
        colors = colors.copy(background = Color.Black, surface = Color.Black, surfaceContainerLowest = Color.Black)
    }

    // Pictogramele din barele de sistem urmează tema aleasă, nu pe cea a telefonului.
    val activity = context as? ComponentActivity
    DisposableEffect(activity, dark) {
        val bars = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark }
        activity?.enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        onDispose {}
    }
    MaterialTheme(colorScheme = colors, content = content)
}
