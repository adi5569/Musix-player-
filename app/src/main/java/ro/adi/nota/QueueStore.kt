package ro.adi.nota

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import java.io.File
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

/** Ultima coadă și poziția în ea, păstrate pe telefon ca aplicația să reia de unde ai rămas. */
object QueueStore {
    private val io = Executors.newSingleThreadExecutor()

    data class Saved(val items: List<MediaItem>, val index: Int, val positionMs: Long)

    private fun file(context: Context) = File(context.filesDir, "queue.json")
    private fun prefs(context: Context) = context.getSharedPreferences("resume", Context.MODE_PRIVATE)

    /** Textul se construiește pe firul apelantului; scrierea pe disc se face separat. */
    fun saveQueue(context: Context, items: List<MediaItem>) {
        val app = context.applicationContext
        if (items.isEmpty()) {
            io.execute { file(app).delete() }
            prefs(app).edit().clear().apply()
            return
        }
        val json = JSONArray()
        items.forEach {
            val extras = it.requestMetadata.extras
            val art = it.mediaMetadata.artworkUri?.toString().orEmpty()
            json.put(
                JSONObject().put("id", it.mediaId)
                    .put("t", it.mediaMetadata.title?.toString().orEmpty())
                    .put("a", it.mediaMetadata.artist?.toString().orEmpty())
                    .put("al", it.mediaMetadata.albumTitle?.toString().orEmpty())
                    .put("art", if (art.startsWith("content:")) art else "") // adresele de rețea expiră
                    .put("f", extras?.getString("file").orEmpty())
                    .put("d", extras?.getLong("duration") ?: 0L)
            )
        }
        val text = json.toString()
        io.execute {
            val target = file(app)
            val temp = File(target.path + ".tmp")
            runCatching {
                temp.writeText(text)
                temp.renameTo(target)
            }
        }
    }

    fun savePosition(context: Context, index: Int, positionMs: Long) {
        prefs(context).edit().putInt("index", index).putLong("position", positionMs.coerceAtLeast(0)).apply()
    }

    fun restore(context: Context): Saved? = runCatching {
        val json = JSONArray(file(context).readText())
        val items = List(json.length()) { i ->
            val s = json.getJSONObject(i)
            val id = s.getString("id")
            MediaItem.Builder()
                .setMediaId(id)
                .setUri(id)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(s.optString("t"))
                        .setArtist(s.optString("a"))
                        .setAlbumTitle(s.optString("al"))
                        .setExtras(Bundle().apply { putString(EXTRA_TRACK_URI, id) })
                        .setArtworkUri(s.optString("art").takeIf { it.isNotEmpty() }?.let(Uri::parse))
                        .build()
                )
                .setRequestMetadata(
                    MediaItem.RequestMetadata.Builder()
                        .setMediaUri(Uri.parse(id))
                        .setExtras(Bundle().apply {
                            putString("file", s.optString("f"))
                            putLong("duration", s.optLong("d"))
                        })
                        .build()
                )
                .build()
        }
        if (items.isEmpty()) return null
        val prefs = prefs(context)
        Saved(items, prefs.getInt("index", 0).coerceIn(0, items.lastIndex), prefs.getLong("position", 0L))
    }.getOrNull()
}
