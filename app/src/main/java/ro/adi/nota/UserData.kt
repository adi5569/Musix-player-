package ro.adi.nota

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

data class Playlist(val id: Long, val name: String, val uris: List<String>)

/** Favoritele și playlisturile, salvate local pe telefon. */
class UserData private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("userdata", Context.MODE_PRIVATE)

    var favorites by mutableStateOf(prefs.getStringSet("favorites", emptySet()).orEmpty().toSet())
        private set
    var playlists by mutableStateOf(readPlaylists())
        private set

    companion object {
        @Volatile private var instance: UserData? = null

        fun get(context: Context): UserData = instance ?: synchronized(this) {
            instance ?: UserData(context.applicationContext).also { instance = it }
        }
    }

    fun toggleFavorite(uri: String) {
        favorites = if (uri in favorites) favorites - uri else favorites + uri
        prefs.edit().putStringSet("favorites", favorites).apply()
    }

    fun createPlaylist(name: String, uris: List<String>) {
        save(playlists + Playlist(System.currentTimeMillis(), name.trim(), uris))
    }

    fun addToPlaylist(id: Long, uri: String) {
        update(id) { if (uri in it.uris) it else it.copy(uris = it.uris + uri) }
    }

    fun removeFromPlaylist(id: Long, uri: String) {
        update(id) { it.copy(uris = it.uris - uri) }
    }

    fun deletePlaylist(id: Long) {
        save(playlists.filterNot { it.id == id })
    }

    private fun update(id: Long, change: (Playlist) -> Playlist) {
        save(playlists.map { if (it.id == id) change(it) else it })
    }

    private fun save(list: List<Playlist>) {
        playlists = list
        val json = JSONArray()
        list.forEach {
            json.put(JSONObject().put("id", it.id).put("name", it.name).put("uris", JSONArray(it.uris)))
        }
        prefs.edit().putString("playlists", json.toString()).apply()
    }

    private fun readPlaylists(): List<Playlist> = runCatching {
        val json = JSONArray(prefs.getString("playlists", "[]"))
        List(json.length()) { i ->
            val entry = json.getJSONObject(i)
            val uris = entry.getJSONArray("uris")
            Playlist(entry.getLong("id"), entry.getString("name"), List(uris.length()) { uris.getString(it) })
        }
    }.getOrDefault(emptyList())
}
