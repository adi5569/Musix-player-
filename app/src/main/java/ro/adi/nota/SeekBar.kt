package ro.adi.nota

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

/** Bara de progres din ecranul de redare, în stilul ales în setări. */
@Composable
fun SeekBar(
    style: SeekBarStyle,
    value: Float,
    max: Float,
    playing: Boolean,
    enabled: Boolean,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit,
) {
    if (style == SeekBarStyle.STANDARD) {
        Slider(
            value = value,
            onValueChange = onChange,
            onValueChangeFinished = onFinished,
            valueRange = 0f..max,
            enabled = enabled,
        )
        return
    }

    val change by rememberUpdatedState(onChange)
    val finish by rememberUpdatedState(onFinished)
    val active = MaterialTheme.colorScheme.primary
    val inactive = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
    val wavy = style == SeekBarStyle.WAVY

    // Unda se mișcă doar în timpul redării; pe pauză linia se îndreaptă.
    val swell by animateFloatAsState(if (wavy && playing) 1f else 0f, label = "wave")
    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(wavy, playing) {
        while (wavy && playing) {
            withFrameNanos { phase = (it % 1_200_000_000L) / 1_200_000_000f * (2 * PI).toFloat() }
        }
    }

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .progressSemantics(value, 0f..max)
            .semantics {
                contentDescription = "Poziția în melodie"
                setProgress { target ->
                    change(target.coerceIn(0f, max))
                    finish()
                    true
                }
            }
            .pointerInput(max, enabled) {
                if (enabled) {
                    detectTapGestures { tap ->
                        change((tap.x / size.width).coerceIn(0f, 1f) * max)
                        finish()
                    }
                }
            }
            .pointerInput(max, enabled) {
                if (enabled) {
                    detectHorizontalDragGestures(onDragEnd = { finish() }, onDragCancel = { finish() }) { event, _ ->
                        event.consume()
                        change((event.position.x / size.width).coerceIn(0f, 1f) * max)
                    }
                }
            }
    ) {
        val y = size.height / 2
        val x = size.width * (value / max).coerceIn(0f, 1f)
        val stroke = (if (wavy) 4.dp else 3.dp).toPx()

        drawLine(inactive, Offset(x, y), Offset(size.width, y), stroke, StrokeCap.Round)
        if (wavy) {
            val amplitude = 3.dp.toPx() * swell
            val length = 28.dp.toPx()
            val path = Path()
            var at = 0f
            path.moveTo(0f, y + amplitude * sin(-phase))
            while (at < x) {
                at = minOf(at + 2.dp.toPx(), x)
                path.lineTo(at, y + amplitude * sin(at / length * (2 * PI).toFloat() - phase))
            }
            drawPath(path, active, style = Stroke(stroke, cap = StrokeCap.Round))
            val thumb = Size(4.dp.toPx(), 20.dp.toPx())
            drawRoundRect(
                active,
                topLeft = Offset(x - thumb.width / 2, y - thumb.height / 2),
                size = thumb,
                cornerRadius = CornerRadius(thumb.width / 2),
            )
        } else {
            drawLine(active, Offset(0f, y), Offset(x, y), stroke, StrokeCap.Round)
            drawCircle(active, 6.dp.toPx(), Offset(x, y))
        }
    }
}
