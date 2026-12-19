package ro.adi.nota

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.text.Html
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/** Informații despre un artist, luate din Wikipedia (gratuit, fără cheie de API). */
data class ArtistBio(val name: String, val summary: String, val imageUrl: String?, val pageUrl: String, val lang: String)

object ArtistInfo {
    private val http = OkHttpClient()
    private val cache = ConcurrentHashMap<String, ArtistBio?>()
    private val musicWords = Regex(
        "singer|band|musician|rapper|composer|disc jockey|\\bDJ\\b|songwriter|vocalist|duo|group|" +
            "cântăre|formați|trupă|muzic|compozitor|raper|interpret",
        RegexOption.IGNORE_CASE,
    )

    /** Dintr-un câmp de tip „A; B feat. C" păstrează primul artist. */
    fun primary(raw: String): String =
        raw.split(";", "/", " feat.", " ft.", " featuring ", " & ", ",").first().trim()

    private fun norm(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase().trim()

    suspend fun fetch(raw: String): ArtistBio? {
        val name = primary(raw)
        if (name.isBlank() || name.equals("<unknown>", true) || name.equals("necunoscut", true)) return null
        val key = norm(name)
        if (cache.containsKey(key)) return cache[key]
        val langs = if (Locale.getDefault().language == "ro") listOf("ro", "en") else listOf("en")
        val bio = withContext(Dispatchers.IO) { langs.firstNotNullOfOrNull { runCatching { query(name, it) }.getOrNull() } }
        if (bio != null) cache[key] = bio
        return bio
    }

    private fun query(name: String, lang: String): ArtistBio? {
        val url = Uri.parse("https://$lang.wikipedia.org/w/api.php").buildUpon()
            .appendQueryParameter("action", "query").appendQueryParameter("format", "json")
            .appendQueryParameter("generator", "search")
            .appendQueryParameter("gsrsearch", "$name musician OR band OR singer OR rapper OR DJ")
            .appendQueryParameter("gsrlimit", "5")
            .appendQueryParameter("prop", "extracts|pageimages|info")
            .appendQueryParameter("inprop", "url")
            .appendQueryParameter("exintro", "1").appendQueryParameter("explaintext", "1")
            .appendQueryParameter("exlimit", "max")
            .appendQueryParameter("piprop", "thumbnail").appendQueryParameter("pithumbsize", "500")
            .build().toString()
        val request = Request.Builder().url(url).header("User-Agent", "MusmixPlayer/2.9 (Android music player)").build()
        val body = http.newCall(request).execute().use { if (it.isSuccessful) it.body?.string() else null } ?: return null
        val pages = JSONObject(body).optJSONObject("query")?.optJSONObject("pages") ?: return null
        val target = norm(name)
        val list = pages.keys().asSequence().map { pages.getJSONObject(it) }.sortedBy { it.optInt("index", 99) }.toList()
        fun title(p: JSONObject) = norm(p.optString("title").replace(Regex("\\s*\\(.*\\)\\s*$"), ""))
        val page = list.firstOrNull { title(it) == target && musicWords.containsMatchIn(it.optString("extract")) }
            ?: list.firstOrNull { title(it) == target } ?: return null
        val extract = page.optString("extract").trim()
        if (extract.isBlank() || !musicWords.containsMatchIn(extract)) return null
        val clean = Html.fromHtml(extract, Html.FROM_HTML_MODE_COMPACT).toString().trim()
        return ArtistBio(
            name = page.optString("title"),
            summary = clean,
            imageUrl = page.optJSONObject("thumbnail")?.optString("source")?.takeIf { it.isNotBlank() },
            pageUrl = page.optString("fullurl"),
            lang = lang,
        )
    }

    suspend fun image(url: String): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder().url(url).header("User-Agent", "MusmixPlayer/2.9 (Android music player)").build()
            http.newCall(request).execute().use { r -> r.body?.bytes()?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }
        }.getOrNull()
    }
}

/** Foaia care apare când atingi numele unui artist. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistInfoSheet(artist: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var loading by remember(artist) { mutableStateOf(true) }
    var bio by remember(artist) { mutableStateOf<ArtistBio?>(null) }
    var photo by remember(artist) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(artist) {
        loading = true
        bio = ArtistInfo.fetch(artist)
        loading = false
        photo = bio?.imageUrl?.let { ArtistInfo.image(it) }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                photo?.let {
                    Image(
                        it.asImageBitmap(), null,
                        Modifier.size(88.dp).clip(CircleShape), contentScale = ContentScale.Crop,
                    )
                }
                Text(bio?.name ?: ArtistInfo.primary(artist), style = MaterialTheme.typography.headlineSmall)
            }
            when {
                loading -> Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularProgressIndicator() }
                bio == null -> Text(
                    "Nu am găsit informații despre acest artist (sau nu ești conectat la internet).",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> {
                    Text(bio!!.summary, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Sursa: Wikipedia (CC BY-SA)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(bio!!.pageUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }) { Text("Deschide pe Wikipedia") }
                }
            }
        }
    }
}
