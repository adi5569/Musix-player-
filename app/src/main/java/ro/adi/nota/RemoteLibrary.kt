package ro.adi.nota

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

private const val MAX_FILES = 20_000
private const val MAX_FOLDERS = 5_000
private val SKIPPED_FOLDERS = setOf("@eadir", "\$recycle.bin", "#recycle", "system volume information")

/** Un fișier audio de pe server, cu etichetele citite din el. */
data class RemoteSong(
    val path: String,
    val size: Long,
    val modified: Long,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0,
    val trackNumber: Int = 0,
    val tagged: Boolean = false,
)

fun RemoteSong.toTrack(server: Server): Track {
    val fileName = path.substringAfterLast('/')
    val folder = path.substringBeforeLast('/', "")
    val albumName = album.ifBlank { folder.substringAfterLast('/').ifEmpty { server.title } }
    return Track(
        uri = remoteUri(server.id, path, size, modified),
        title = title.ifBlank { fileName.substringBeforeLast('.') },
        artist = artist,
        fileName = fileName,
        size = size,
        durationMs = durationMs,
        album = albumName,
        albumKey = if (album.isBlank()) "server:${server.id}:dir:$folder" else "server:${server.id}:${album.lowercase()}",
        trackNumber = trackNumber,
        dateAdded = modified / 1000,
    )
}

/** Lista fiecărui server este păstrată pe telefon, ca aplicația să pornească fără să aștepte rețeaua. */
object RemoteLibrary {

    private fun file(context: Context, id: Long) = File(context.filesDir, "server_$id.json")

    // La schimbarea adresei sau a folderului, lista veche nu mai e valabilă.
    private fun origin(server: Server) =
        "${server.type}|${server.address}|${server.port}|${server.folder}|${server.user}"

    fun cached(context: Context, server: Server): List<RemoteSong> = runCatching {
        val root = JSONObject(file(context, server.id).readText())
        if (root.getString("origin") != origin(server)) return emptyList()
        val json = root.getJSONArray("songs")
        List(json.length()) { i ->
            val s = json.getJSONObject(i)
            RemoteSong(
                s.getString("p"), s.getLong("s"), s.getLong("m"), s.optString("t"), s.optString("a"),
                s.optString("al"), s.optLong("d"), s.optInt("n"), s.optBoolean("ok"),
            )
        }
    }.getOrDefault(emptyList())

    @Synchronized
    fun save(context: Context, server: Server, songs: List<RemoteSong>) {
        val json = JSONArray()
        songs.forEach {
            json.put(
                JSONObject().put("p", it.path).put("s", it.size).put("m", it.modified).put("t", it.title)
                    .put("a", it.artist).put("al", it.album).put("d", it.durationMs)
                    .put("n", it.trackNumber).put("ok", it.tagged)
            )
        }
        val target = file(context, server.id)
        val temp = File(target.path + ".tmp")
        temp.writeText(JSONObject().put("origin", origin(server)).put("songs", json).toString())
        temp.renameTo(target)
    }

    fun forget(context: Context, id: Long) {
        file(context, id).delete()
    }

    /** Parcurge folderele serverului. Aruncă o eroare doar dacă nu se poate citi folderul de pornire. */
    fun list(context: Context, server: Server, check: () -> Unit): List<RemoteSong> {
        val client = Remotes.of(server)
        val known = cached(context, server).associateBy { "${it.path}|${it.size}|${it.modified}" }
        val result = mutableListOf<RemoteSong>()
        val pending = ArrayDeque(listOf(""))
        var folders = 0
        while (pending.isNotEmpty() && result.size < MAX_FILES && folders < MAX_FOLDERS) {
            check()
            val folder = pending.removeFirst()
            folders++
            val entries = try {
                client.list(folder)
            } catch (e: Exception) {
                if (folder.isEmpty()) throw e
                continue
            }
            for (entry in entries) {
                val path = if (folder.isEmpty()) entry.name else "$folder/${entry.name}"
                if (entry.name.startsWith(".")) continue
                if (entry.isFolder) {
                    if (entry.name.lowercase() !in SKIPPED_FOLDERS) pending.add(path)
                } else if (entry.name.substringAfterLast('.', "").lowercase() in AUDIO_EXTENSIONS) {
                    result += known["$path|${entry.size}|${entry.modified}"]
                        ?: RemoteSong(path, entry.size, entry.modified)
                }
            }
        }
        return result
    }

    /** Citește titlul, artistul și albumul dintr-un fișier; descarcă doar părțile necesare. */
    fun readTags(context: Context, server: Server, song: RemoteSong): RemoteSong {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, Uri.parse(remoteUri(server.id, song.path, song.size, song.modified)))
            fun text(key: Int) = retriever.extractMetadata(key)?.trim().orEmpty()
            song.copy(
                title = text(MediaMetadataRetriever.METADATA_KEY_TITLE),
                artist = text(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                album = text(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                durationMs = text(MediaMetadataRetriever.METADATA_KEY_DURATION).toLongOrNull() ?: 0L,
                trackNumber = text(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
                    .substringBefore('/').toIntOrNull() ?: 0,
                tagged = true,
            )
        } catch (e: Exception) {
            // Format pe care Android nu îl citește (sau rețea întreruptă): rămâne numele fișierului.
            song.copy(tagged = true)
        } finally {
            runCatching { retriever.release() }
        }
    }
}
