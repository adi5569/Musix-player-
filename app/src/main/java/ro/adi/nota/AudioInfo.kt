package ro.adi.nota

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val roLocale = Locale("ro", "RO")

private val losslessExtensions = setOf("flac", "wav", "wave", "aiff", "aif", "aifc", "ape", "wv", "tta", "dsf", "dff", "alac", "tak", "mlp")
private val lossyExtensions = setOf("mp3", "mp2", "aac", "m4a", "ogg", "oga", "opus", "wma", "amr", "awb", "ac3", "eac3", "mka", "mpc")

private fun codecName(mime: String?, extension: String): String = when (mime) {
    "audio/mpeg" -> "MP3"
    "audio/mpeg-L2" -> "MP2"
    "audio/flac" -> "FLAC"
    "audio/mp4a-latm" -> "AAC"
    "audio/vorbis" -> "Vorbis"
    "audio/opus" -> "Opus"
    "audio/raw" -> "PCM (WAV)"
    "audio/alac" -> "ALAC"
    "audio/ac3" -> "AC-3"
    "audio/eac3" -> "E-AC-3"
    "audio/3gpp", "audio/amr-wb" -> "AMR"
    null -> when (extension) {
        "ape" -> "Monkey's Audio (APE)"
        "wv" -> "WavPack"
        "wma" -> "WMA"
        "dsf", "dff" -> "DSD"
        "" -> "Necunoscut"
        else -> extension.uppercase()
    }
    else -> mime.substringAfter('/').uppercase()
}

private fun bitsLabel(encoding: Int) = when (encoding) {
    3 -> 8
    2 -> 16
    21 -> 24
    22 -> 32
    4 -> 32
    else -> 0
}

private fun channelsLabel(count: Int) = when (count) {
    0 -> null
    1 -> "Mono"
    2 -> "Stereo"
    else -> "$count canale"
}

private fun kilohertz(hz: Int): String =
    String.format(roLocale, "%.1f", hz / 1000.0).removeSuffix(",0") + " kHz"

private fun megabytes(bytes: Long): String = when {
    bytes >= 1_000_000 -> String.format(roLocale, "%.1f MB", bytes / 1_000_000.0)
    else -> String.format(roLocale, "%.0f kB", bytes / 1000.0)
}

private fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) String.format(roLocale, "%d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60)
    else String.format(roLocale, "%d:%02d", s / 60, s % 60)
}

/** Citește din fișier tot ce se poate afla despre format. Ce nu se poate citi lipsește din listă, nu e inventat. */
suspend fun loadAudioDetails(context: Context, uri: String, durationHint: Long): List<Pair<String, String>> =
    withContext(Dispatchers.IO) {
        val u = Uri.parse(uri)
        var name: String? = null
        var size = -1L
        runCatching {
            context.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
                if (it.moveToFirst()) {
                    name = it.getString(0)
                    size = if (it.isNull(1)) -1L else it.getLong(1)
                }
            }
        }
        if (size <= 0) size = runCatching {
            context.contentResolver.openAssetFileDescriptor(u, "r")?.use { it.length }
        }.getOrNull() ?: -1L
        val fileName = name ?: u.lastPathSegment.orEmpty()
        val extension = fileName.substringAfterLast('.', "").lowercase()

        var mime: String? = null
        var rate = 0
        var channels = 0
        var bitrate = 0
        var bits = 0
        var durationMs = durationHint
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, u, null)
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val m = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (!m.startsWith("audio/")) continue
                mime = m
                if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                if (f.containsKey(MediaFormat.KEY_BIT_RATE)) bitrate = f.getInteger(MediaFormat.KEY_BIT_RATE)
                if (f.containsKey(MediaFormat.KEY_PCM_ENCODING)) bits = bitsLabel(f.getInteger(MediaFormat.KEY_PCM_ENCODING))
                if (f.containsKey(MediaFormat.KEY_DURATION)) durationMs = f.getLong(MediaFormat.KEY_DURATION) / 1000
                break
            }
        } catch (_: Exception) {
        } finally {
            runCatching { extractor.release() }
        }
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, u)
            if (bitrate <= 0) bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0
            if (mime == null) mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)?.takeIf { it.startsWith("audio/") }
            if (Build.VERSION.SDK_INT >= 31) {
                if (rate <= 0) rate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull() ?: 0
                if (bits <= 0) bits = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)?.toIntOrNull() ?: 0
            }
            if (durationMs <= 0) durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
        } catch (_: Exception) {
        } finally {
            runCatching { retriever.release() }
        }

        val lossless = when {
            mime == "audio/flac" || mime == "audio/raw" || mime == "audio/alac" -> true
            extension in losslessExtensions -> true
            mime != null -> false
            extension in lossyExtensions -> false
            else -> null
        }
        val rows = mutableListOf<Pair<String, String>>()
        if (fileName.isNotEmpty()) rows += "Fișier" to fileName
        rows += "Format" to codecName(mime, extension)
        if (extension.isNotEmpty()) rows += "Extensie" to ".$extension"
        lossless?.let { rows += "Calitate" to if (it) "Fără pierderi" else "Cu pierderi" }
        if (rate > 0) rows += "Frecvență de eșantionare" to kilohertz(rate)
        channelsLabel(channels)?.let { rows += "Canale" to it }
        if (bits > 0) rows += "Adâncime" to "$bits biți"
        if (bitrate > 0) rows += "Bitrate" to "${bitrate / 1000} kb/s"
        else if (size > 0 && durationMs > 0) rows += "Bitrate mediu" to "~${size * 8 / durationMs} kb/s"
        if (size > 0) rows += "Dimensiune" to megabytes(size)
        if (durationMs > 0) rows += "Durată" to clock(durationMs)
        rows += "Motor de redare" to "libVLC"
        rows
    }

@Composable
fun AudioFormatDialog(uri: String?, title: String, durationMs: Long, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val rows by produceState<List<Pair<String, String>>?>(null, uri) {
        value = if (uri == null) emptyList() else loadAudioDetails(context.applicationContext, uri, durationMs)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Detalii format audio") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                val list = rows
                if (list == null) {
                    CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                } else if (list.isEmpty()) {
                    Text("Nu s-au putut citi detaliile fișierului.")
                } else {
                    list.forEach { (label, value) ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(0.45f),
                            )
                            Text(
                                value,
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(0.55f).padding(start = 4.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Închide") } },
    )
}
