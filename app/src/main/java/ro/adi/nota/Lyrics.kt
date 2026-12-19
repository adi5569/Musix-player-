package ro.adi.nota

import android.content.Context
import android.net.Uri
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/** O linie de versuri; timeMs e -1 când versurile nu sunt sincronizate. */
data class LyricLine(val timeMs: Long, val text: String)

class Lyrics(val lines: List<LyricLine>, val synced: Boolean)

/**
 * Versuri: întâi din memoria locală (descărcate sau importate dintr-un fișier .lrc), apoi, dacă setarea
 * e pornită, din LRCLIB (gratuit, fără cont). Spre internet pleacă doar titlul, artistul, albumul și durata.
 */
object LyricsRepo {
    private val http = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()
    private val missed = ConcurrentHashMap.newKeySet<String>()
    private val stamp = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")

    fun parse(text: String): Lyrics? {
        val synced = mutableListOf<LyricLine>()
        val plain = mutableListOf<String>()
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val stamps = mutableListOf<Long>()
            var rest = line
            while (true) {
                val m = stamp.find(rest)?.takeIf { it.range.first == 0 } ?: break
                val frac = m.groupValues[3]
                val fracMs = when (frac.length) { 0 -> 0L; 1 -> frac.toLong() * 100; 2 -> frac.toLong() * 10; else -> frac.toLong() }
                stamps += m.groupValues[1].toLong() * 60_000 + m.groupValues[2].toLong() * 1000 + fracMs
                rest = rest.substring(m.range.last + 1).trimStart()
            }
            if (stamps.isNotEmpty()) {
                if (rest.isNotBlank()) stamps.forEach { synced += LyricLine(it, rest) }
            } else if (!line.startsWith("[") || !line.contains(":")) {
                plain += line
            }
        }
        return when {
            synced.size >= 2 -> Lyrics(synced.sortedBy { it.timeMs }, true)
            plain.isNotEmpty() -> Lyrics(plain.map { LyricLine(-1, it) }, false)
            else -> null
        }
    }

    fun cleanTitle(title: String): String = title
        .replace(Regex("""\s*[(\[].*?[)\]]"""), "")
        .replace(Regex("""\s+-\s+(remaster|live|mono|stereo|single|radio|version|edit).*""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s+(feat|ft)\.?\s+.*""", RegexOption.IGNORE_CASE), "")
        .trim().ifBlank { title }

    private fun file(context: Context, uri: String): File {
        val dir = File(context.filesDir, "lyrics").also { it.mkdirs() }
        val hash = MessageDigest.getInstance("SHA-1").digest(uri.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(dir, "${hash.take(24)}.lrc")
    }

    fun save(context: Context, trackUri: String, text: String): Lyrics? {
        val parsed = parse(text) ?: return null
        file(context, trackUri).writeText(text)
        missed.remove(trackUri)
        return parsed
    }

    fun import(context: Context, trackUri: String, source: Uri): Lyrics? {
        val text = runCatching {
            context.contentResolver.openInputStream(source)?.bufferedReader()?.use { it.readText() }
        }.getOrNull() ?: return null
        return save(context, trackUri, text)
    }

    fun remove(context: Context, trackUri: String) {
        file(context, trackUri).delete()
    }

    private fun get(url: okhttp3.HttpUrl): String? = runCatching {
        val request = Request.Builder().url(url).header("User-Agent", "MusmixPlayer/2.9 (Android music player)").build()
        http.newCall(request).execute().use { if (it.isSuccessful) it.body?.string() else null }
    }.getOrNull()

    private fun pick(o: JSONObject): String? {
        val synced = if (o.isNull("syncedLyrics")) "" else o.optString("syncedLyrics")
        val plain = if (o.isNull("plainLyrics")) "" else o.optString("plainLyrics")
        return synced.ifBlank { plain }.takeIf { it.isNotBlank() }
    }

    private fun search(params: Map<String, String>): String? {
        val b = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
        params.forEach { (k, v) -> if (v.isNotBlank()) b.addQueryParameter(k, v) }
        val arr = runCatching { JSONArray(get(b.build()) ?: return null) }.getOrNull() ?: return null
        val items = (0 until arr.length()).map { arr.getJSONObject(it) }
        val withSynced = items.firstOrNull { !it.isNull("syncedLyrics") && it.optString("syncedLyrics").isNotBlank() }
        return (withSynced ?: items.firstOrNull { pick(it) != null })?.let(::pick)
    }

    /** Cache local, apoi internet (dacă [online]). Întoarce null când nu găsește nimic. */
    suspend fun load(
        context: Context, uri: String, title: String, artist: String, album: String, durationMs: Long, online: Boolean,
    ): Lyrics? = withContext(Dispatchers.IO) {
        val cached = file(context, uri)
        if (cached.exists()) parse(cached.readText())?.let { return@withContext it }
        if (!online || uri in missed) return@withContext null
        val name = cleanTitle(title)
        val who = ArtistInfo.primary(artist)
        var text: String? = null
        val exact = "https://lrclib.net/api/get".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", name).addQueryParameter("artist_name", who)
        if (album.isNotBlank()) exact.addQueryParameter("album_name", album)
        if (durationMs > 0) exact.addQueryParameter("duration", (durationMs / 1000).toString())
        get(exact.build())?.let { body -> runCatching { text = pick(JSONObject(body)) } }
        if (text == null) text = search(mapOf("track_name" to name, "artist_name" to who))
        val result = text?.let { save(context, uri, it) }
        if (result == null) missed += uri
        result
    }

    /** Căutare manuală, cu titlul și artistul scrise de utilizator. */
    suspend fun manual(context: Context, trackUri: String, title: String, artist: String): Lyrics? =
        withContext(Dispatchers.IO) {
            val text = search(mapOf("track_name" to title.trim(), "artist_name" to artist.trim()))
                ?: search(mapOf("q" to "${title.trim()} ${artist.trim()}".trim()))
            text?.let { save(context, trackUri, it) }
        }
}
