@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package ro.adi.nota

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import androidx.core.graphics.ColorUtils
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.BitmapLoader
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import java.util.concurrent.Callable
import java.util.concurrent.Executors

private const val SESSION_ART_PX = 1024

/**
 * Coperta pentru notificare, ecranul blocat și cardul media: întâi imaginea din fișier,
 * la rezoluție mare, apoi miniatura Android sau coperta albumului din MediaStore.
 */
class ArtworkBitmapLoader(private val context: Context) : BitmapLoader {

    private val executor = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor())

    // Media3 cere coperta la fiecare actualizare a notificării; o pregătim o singură dată per piesă.
    private var lastKey: String? = null
    private var lastResult: ListenableFuture<Bitmap>? = null

    override fun supportsMimeType(mimeType: String): Boolean = mimeType.startsWith("image/")

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = executor.submit(
        Callable { requireNotNull(BitmapFactory.decodeByteArray(data, 0, data.size)) }
    )

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> = executor.submit(
        Callable { requireNotNull(open(uri)) }
    )

    override fun loadBitmapFromMetadata(metadata: MediaMetadata): ListenableFuture<Bitmap>? {
        val track = metadata.extras?.getString(EXTRA_TRACK_URI) ?: return null
        val style = Settings.get(context).notificationArt
        if (style == NotificationArt.NONE) return null
        val key = "$style|$track"
        if (key == lastKey) return lastResult
        val albumArt = metadata.artworkUri
        val seed = (metadata.albumTitle?.toString()?.ifEmpty { null } ?: metadata.title).toString()
        lastKey = key
        lastResult = executor.submit(
            Callable {
                val cover = loadArt(context, track, SESSION_ART_PX)
                    ?: albumArt?.let { runCatching { open(it) }.getOrNull() }
                if (style == NotificationArt.GRADIENT) return@Callable gradient(cover, seed)
                val art = requireNotNull(cover) { "Piesa nu are copertă" }
                if (style == NotificationArt.BLUR) art.blurred() else art.limitTo(SESSION_ART_PX)
            }
        )
        return lastResult
    }

    /** Degrade în nuanța copertei; piesele fără copertă primesc o nuanță după numele albumului. */
    private fun gradient(cover: Bitmap?, seed: String): Bitmap {
        val found = cover?.let(::dominantColor)
        val hue = found?.get(0) ?: seed.hashCode().mod(360).toFloat()
        val saturation = when {
            found != null -> found[1].coerceIn(0.45f, 0.8f)
            cover != null -> 0.05f // copertă alb-negru
            else -> 0.55f
        }
        val colors = intArrayOf(
            ColorUtils.HSLToColor(floatArrayOf(hue, saturation, 0.58f)),
            ColorUtils.HSLToColor(floatArrayOf((hue + 45f) % 360f, saturation, 0.2f)),
        )
        val side = 512
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply {
            shader = LinearGradient(0f, 0f, side.toFloat(), side.toFloat(), colors, null, Shader.TileMode.CLAMP)
        }
        Canvas(bitmap).drawPaint(paint)
        return bitmap
    }

    /** Estompare: imaginea este micșorată, netezită de trei ori și mărită la loc. */
    private fun Bitmap.blurred(): Bitmap {
        val side = 64
        val readable = copy(Bitmap.Config.ARGB_8888, false)
        val pixels = IntArray(side * side)
        Bitmap.createScaledBitmap(readable, side, side, true).getPixels(pixels, 0, side, 0, 0, side, side)
        repeat(3) { boxBlur(pixels, side, 3) }
        val small = Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888)
        return Bitmap.createScaledBitmap(small, 512, 512, true)
    }

    private fun boxBlur(pixels: IntArray, side: Int, radius: Int) {
        val source = pixels.copyOf()
        val count = (2 * radius + 1) * (2 * radius + 1)
        for (y in 0 until side) {
            for (x in 0 until side) {
                var red = 0
                var green = 0
                var blue = 0
                for (dy in -radius..radius) {
                    for (dx in -radius..radius) {
                        val pixel = source[(y + dy).coerceIn(0, side - 1) * side + (x + dx).coerceIn(0, side - 1)]
                        red += Color.red(pixel)
                        green += Color.green(pixel)
                        blue += Color.blue(pixel)
                    }
                }
                pixels[y * side + x] = Color.rgb(red / count, green / count, blue / count)
            }
        }
    }

    private fun open(uri: Uri): Bitmap? =
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }

    private fun Bitmap.limitTo(max: Int): Bitmap {
        val longest = maxOf(width, height)
        if (longest <= max) return this
        return Bitmap.createScaledBitmap(this, width * max / longest, height * max / longest, true)
    }
}
