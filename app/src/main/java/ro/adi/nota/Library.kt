package ro.adi.nota

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

data class Track(
    val uri: String,
    val title: String,
    val artist: String,
    val fileName: String,
    val size: Long,
    val durationMs: Long = 0,
)

private val AUDIO_EXTENSIONS = setOf(
    "mp3", "mp2", "mpga", "aac", "m4a", "m4b", "alac", "flac", "wav", "wave", "w64",
    "aif", "aiff", "aifc", "caf", "ogg", "oga", "opus", "spx", "wma", "asf", "ape", "wv",
    "mpc", "tta", "tak", "shn", "dsf", "dff", "ac3", "eac3", "dts", "thd", "mka", "weba",
    "amr", "awb", "au", "snd", "ra", "3ga", "mod", "xm", "s3m", "it",
)

/** Muzica indexată de Android + tot ce găsim în folderele alese de utilizator. */
fun scanLibrary(context: Context, folders: Set<String>): List<Track> {
    val indexed = runCatching { scanMediaStore(context) }.getOrDefault(emptyList())
    val picked = folders.flatMap { folder ->
        runCatching { scanFolder(context, Uri.parse(folder)) }.getOrDefault(emptyList())
    }
    return (indexed + picked)
        .distinctBy { "${it.fileName.lowercase()}|${it.size}" }
        .sortedBy { it.title.lowercase() }
}

private fun scanMediaStore(context: Context): List<Track> {
    val result = mutableListOf<Track>()
    val columns = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.DISPLAY_NAME,
        MediaStore.Audio.Media.SIZE,
        MediaStore.Audio.Media.DURATION,
    )
    context.contentResolver.query(
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
        columns,
        "${MediaStore.Audio.Media.IS_MUSIC} != 0",
        null,
        null,
    )?.use { c ->
        while (c.moveToNext()) {
            val name = c.getString(3) ?: continue
            result += Track(
                uri = Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getString(0)).toString(),
                title = c.getString(1) ?: name,
                artist = c.getString(2)?.takeUnless { it == MediaStore.UNKNOWN_STRING }.orEmpty(),
                fileName = name,
                size = c.getLong(4),
                durationMs = c.getLong(5),
            )
        }
    }
    return result
}

private fun scanFolder(context: Context, tree: Uri): List<Track> {
    val result = mutableListOf<Track>()
    val pending = ArrayDeque<String>()
    pending.add(DocumentsContract.getTreeDocumentId(tree))
    val columns = arrayOf(
        Document.COLUMN_DOCUMENT_ID,
        Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_MIME_TYPE,
        Document.COLUMN_SIZE,
    )
    while (pending.isNotEmpty()) {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, pending.removeFirst())
        context.contentResolver.query(children, columns, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                val name = c.getString(1) ?: continue
                if (c.getString(2) == Document.MIME_TYPE_DIR) {
                    pending.add(id)
                } else if (name.substringAfterLast('.', "").lowercase() in AUDIO_EXTENSIONS) {
                    result += Track(
                        uri = DocumentsContract.buildDocumentUriUsingTree(tree, id).toString(),
                        title = name.substringBeforeLast('.'),
                        artist = "",
                        fileName = name,
                        size = c.getLong(3),
                    )
                }
            }
        }
    }
    return result
}

fun Track.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(uri)
    .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(artist).build())
    .setRequestMetadata(
        MediaItem.RequestMetadata.Builder()
            .setMediaUri(Uri.parse(uri))
            .setExtras(Bundle().apply {
                putString("file", fileName)
                putLong("duration", durationMs)
            })
            .build()
    )
    .build()
