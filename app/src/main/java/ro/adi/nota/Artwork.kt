package ro.adi.nota

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import java.io.File
import java.security.MessageDigest
import java.util.Collections
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext

/** Cache în memorie pentru coperte, ca listele să se deruleze fluent. */
object ArtCache {
    val images = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    val missing: MutableSet<String> = Collections.synchronizedSet(HashSet<String>())
}

@OptIn(ExperimentalCoroutinesApi::class)
private val artDispatcher = Dispatchers.IO.limitedParallelism(3)

@Composable
fun Artwork(
    uri: String?,
    modifier: Modifier = Modifier,
    sizePx: Int = 144,
    shape: Shape = MaterialTheme.shapes.small,
) {
    val context = LocalContext.current.applicationContext
    val key = "$uri@$sizePx"
    val bitmap by produceState<Bitmap?>(ArtCache.images.get(key), key) {
        value = ArtCache.images.get(key)
        if (value == null && uri != null && key !in ArtCache.missing) {
            value = withContext(artDispatcher) {
                val loaded = loadArt(context, uri, sizePx)
                if (loaded != null) ArtCache.images.put(key, loaded) else ArtCache.missing.add(key)
                loaded
            }
        }
    }
    Box(
        modifier.clip(shape).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        val image = bitmap
        if (image != null) {
            Image(image.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Icon(
                Icons.Rounded.MusicNote,
                null,
                Modifier.fillMaxSize(0.5f),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

fun loadArt(context: Context, uri: String, sizePx: Int): Bitmap? {
    if (isRemoteUri(uri)) return loadRemoteArt(context, uri, sizePx)

    val embedded = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, Uri.parse(uri))
            retriever.embeddedPicture?.let { decode(it, sizePx) }
        } finally {
            retriever.release()
        }
    }.getOrNull()
    if (embedded != null) return embedded

    // Miniatura Android acoperă și copertele de tip folder.jpg.
    if (Build.VERSION.SDK_INT >= 29 && uri.startsWith("content://media/")) {
        return runCatching {
            context.contentResolver.loadThumbnail(Uri.parse(uri), Size(sizePx, sizePx), null)
        }.getOrNull()
    }
    return null
}

/** Coperțile de pe server se păstrează pe telefon; un fișier gol înseamnă „nu are copertă”. */
private fun loadRemoteArt(context: Context, uri: String, sizePx: Int): Bitmap? {
    val name = MessageDigest.getInstance("SHA-1").digest("$uri@$sizePx".toByteArray())
        .joinToString("") { "%02x".format(it) }
    val saved = File(File(context.cacheDir, "art").apply { mkdirs() }, name)
    if (saved.exists()) return BitmapFactory.decodeFile(saved.path)
    return runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, Uri.parse(uri))
            val image = retriever.embeddedPicture?.let { decode(it, sizePx) }
            val temp = File.createTempFile("art", null, saved.parentFile)
            if (image != null) temp.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            temp.renameTo(saved)
            image
        } finally {
            retriever.release()
        }
    }.getOrNull()
}

private fun decode(bytes: ByteArray, sizePx: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= sizePx) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}
