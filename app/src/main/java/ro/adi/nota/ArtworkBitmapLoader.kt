@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package ro.adi.nota

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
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

    // Media3 cere coperta la fiecare actualizare a notificării; o citim o singură dată per piesă.
    private var lastTrack: String? = null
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
        if (track == lastTrack) return lastResult
        val albumArt = metadata.artworkUri
        lastTrack = track
        lastResult = executor.submit(
            Callable {
                val art = loadArt(context, track, SESSION_ART_PX) ?: albumArt?.let { open(it) }
                requireNotNull(art) { "Piesa nu are copertă" }.limitTo(SESSION_ART_PX)
            }
        )
        return lastResult
    }

    private fun open(uri: Uri): Bitmap? =
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }

    private fun Bitmap.limitTo(max: Int): Bitmap {
        val longest = maxOf(width, height)
        if (longest <= max) return this
        return Bitmap.createScaledBitmap(this, width * max / longest, height * max / longest, true)
    }
}
