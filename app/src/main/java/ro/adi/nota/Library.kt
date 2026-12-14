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
    val album: String = "",
    val albumKey: String = "",
    val albumId: Long = 0,
    val trackNumber: Int = 0,
    val dateAdded: Long = 0,
)

enum class SongSort(val label: String) {
    TITLE("Titlu"), ARTIST("Artist"), RECENT("Adăugate recent"), DURATION("Durată")
}

fun List<Track>.sortedFor(sort: SongSort): List<Track> = when (sort) {
    SongSort.TITLE -> sortedBy { it.title.lowercase() }
    SongSort.ARTIST -> sortedWith(compareBy<Track> { it.artist.lowercase() }.thenBy { it.title.lowercase() })
    SongSort.RECENT -> sortedByDescending { it.dateAdded }
    SongSort.DURATION -> sortedByDescending { it.durationMs }
}

data class Album(val key: String, val title: String, val artist: String, val tracks: List<Track>)

data class Artist(val name: String, val tracks: List<Track>)

private const val UNKNOWN_ARTIST = "Artist necunoscut"
const val EXTRA_TRACK_URI = "trackUri"

fun albumsOf(tracks: List<Track>): List<Album> = tracks
    .groupBy { it.albumKey }
    .map { (key, list) ->
        val sorted = list.sortedWith(compareBy<Track> { it.trackNumber }.thenBy { it.title.lowercase() })
        val artists = sorted.map { it.artist }.filter { it.isNotBlank() }.distinct()
        Album(
            key = key,
            title = sorted.first().album.ifBlank { "Album necunoscut" },
            artist = when (artists.size) {
                0 -> UNKNOWN_ARTIST
                1 -> artists.first()
                else -> "Artiști diverși"
            },
            tracks = sorted,
        )
    }
    .sortedBy { it.title.lowercase() }

fun artistsOf(tracks: List<Track>): List<Artist> = tracks
    .groupBy { it.artist.ifBlank { UNKNOWN_ARTIST } }
    .map { (name, list) ->
        Artist(
            name,
            list.sortedWith(
                compareBy<Track> { it.album.lowercase() }
                    .thenBy { it.trackNumber }
                    .thenBy { it.title.lowercase() }
            ),
        )
    }
    .sortedBy { it.name.lowercase() }

val AUDIO_EXTENSIONS = setOf(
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
    return mergeTracks(indexed + picked)
}

/** Același fișier (nume și mărime) apare o singură dată; câștigă primul din listă. */
fun mergeTracks(tracks: List<Track>): List<Track> = tracks
    .distinctBy { "${it.fileName.lowercase()}|${it.size}" }
    .sortedBy { it.title.lowercase() }

private fun scanMediaStore(context: Context): List<Track> {
    val result = mutableListOf<Track>()
    val columns = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.DISPLAY_NAME,
        MediaStore.Audio.Media.SIZE,
        MediaStore.Audio.Media.DURATION,
        MediaStore.Audio.Media.ALBUM,
        MediaStore.Audio.Media.ALBUM_ID,
        MediaStore.Audio.Media.TRACK,
        MediaStore.Audio.Media.DATE_ADDED,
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
                album = c.getString(6)?.takeUnless { it == MediaStore.UNKNOWN_STRING }.orEmpty(),
                albumKey = "media:${c.getLong(7)}",
                albumId = c.getLong(7),
                trackNumber = c.getInt(8),
                dateAdded = c.getLong(9),
            )
        }
    }
    return result
}

private fun scanFolder(context: Context, tree: Uri): List<Track> {
    val result = mutableListOf<Track>()
    val rootId = DocumentsContract.getTreeDocumentId(tree)
    val pending = ArrayDeque<Pair<String, String>>()
    pending.add(rootId to rootId.substringAfterLast(':').substringAfterLast('/'))
    val columns = arrayOf(
        Document.COLUMN_DOCUMENT_ID,
        Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_MIME_TYPE,
        Document.COLUMN_SIZE,
        Document.COLUMN_LAST_MODIFIED,
    )
    while (pending.isNotEmpty()) {
        val (folderId, folderName) = pending.removeFirst()
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, folderId)
        context.contentResolver.query(children, columns, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                val name = c.getString(1) ?: continue
                if (c.getString(2) == Document.MIME_TYPE_DIR) {
                    pending.add(id to name)
                } else if (name.substringAfterLast('.', "").lowercase() in AUDIO_EXTENSIONS) {
                    result += Track(
                        uri = DocumentsContract.buildDocumentUriUsingTree(tree, id).toString(),
                        title = name.substringBeforeLast('.'),
                        artist = "",
                        fileName = name,
                        size = c.getLong(3),
                        album = folderName,
                        albumKey = "folder:$folderId",
                        dateAdded = c.getLong(4) / 1000,
                    )
                }
            }
        }
    }
    return result
}

fun Track.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(uri)
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            // Din acest fișier citește ArtworkBitmapLoader coperta pentru notificare.
            .setExtras(Bundle().apply { putString(EXTRA_TRACK_URI, uri) })
            // Coperta din notificare și de pe ecranul blocat, pentru muzica indexată de Android.
            .setArtworkUri(if (albumId > 0) Uri.parse("content://media/external/audio/albumart/$albumId") else null)
            .build()
    )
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
