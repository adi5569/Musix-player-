package ro.adi.nota

import android.content.Context
import android.net.wifi.WifiManager
import android.os.SystemClock
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

enum class RendererKind(val label: String) { DLNA("DLNA"), ROKU("Roku, funcții limitate") }

/** Un dispozitiv găsit în rețea. `url` e adresa de control (DLNA) sau adresa Roku. */
data class RendererInfo(val id: String, val name: String, val kind: RendererKind, val url: String)

enum class RState { PLAYING, PAUSED, STOPPED, LOADING }

data class RStatus(val state: RState, val positionMs: Long, val durationMs: Long)

data class TrackInfo(
    val url: String,
    val mime: String,
    val title: String,
    val artist: String,
    val album: String,
    val art: String?,
)

/** Toate apelurile se fac pe un fir de fundal; aruncă IOException când dispozitivul nu răspunde. */
interface Renderer {
    val canSeek: Boolean
    fun load(track: TrackInfo)
    fun resume()
    fun pause()
    fun stop()
    fun seek(ms: Long)
    fun status(): RStatus?
}

fun createRenderer(info: RendererInfo): Renderer = when (info.kind) {
    RendererKind.DLNA -> DlnaRenderer(info)
    RendererKind.ROKU -> RokuRenderer(info)
}

private val http = OkHttpClient.Builder()
    .connectTimeout(4, TimeUnit.SECONDS)
    .readTimeout(8, TimeUnit.SECONDS)
    .build()

private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    .replace("\"", "&quot;").replace("'", "&apos;")

private fun tag(xml: String, name: String): String? =
    Regex("<(?:\\w+:)?$name(?:\\s[^>]*)?>([^<]*)</(?:\\w+:)?$name>").find(xml)?.groupValues?.get(1)?.trim()

private fun clock(ms: Long): String {
    val s = ms / 1000
    return "%02d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)
}

private fun parseClock(text: String?): Long {
    val parts = text?.substringBefore('.')?.split(':')?.mapNotNull { it.toLongOrNull() } ?: return 0L
    if (parts.size != 3) return 0L
    return (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000
}

/** Televizoare, receivere și boxe care acceptă DLNA/UPnP (AVTransport). */
class DlnaRenderer(private val info: RendererInfo) : Renderer {
    override val canSeek = true
    private val service = "urn:schemas-upnp-org:service:AVTransport:1"

    private fun soap(action: String, args: String = ""): String {
        val body = "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
            "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>" +
            "<u:$action xmlns:u=\"$service\"><InstanceID>0</InstanceID>$args</u:$action></s:Body></s:Envelope>"
        val request = Request.Builder().url(info.url)
            .header("SOAPAction", "\"$service#$action\"")
            .post(body.toRequestBody("text/xml; charset=\"utf-8\"".toMediaType()))
            .build()
        http.newCall(request).execute().use {
            if (!it.isSuccessful) throw IOException("$action: cod ${it.code}")
            return it.body?.string().orEmpty()
        }
    }

    private fun didl(t: TrackInfo): String {
        val art = t.art?.let { "<upnp:albumArtURI>${escape(it)}</upnp:albumArtURI>" }.orEmpty()
        return "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" " +
            "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">" +
            "<item id=\"0\" parentID=\"-1\" restricted=\"1\"><dc:title>${escape(t.title)}</dc:title>" +
            "<upnp:artist>${escape(t.artist)}</upnp:artist><upnp:album>${escape(t.album)}</upnp:album>$art" +
            "<upnp:class>object.item.audioItem.musicTrack</upnp:class>" +
            "<res protocolInfo=\"http-get:*:${t.mime}:DLNA.ORG_OP=01;DLNA.ORG_CI=0;" +
            "DLNA.ORG_FLAGS=01700000000000000000000000000000\">${escape(t.url)}</res></item></DIDL-Lite>"
    }

    override fun load(track: TrackInfo) {
        runCatching { soap("Stop") } // unele aparate refuză o piesă nouă cât încă redau
        soap("SetAVTransportURI", "<CurrentURI>${escape(track.url)}</CurrentURI><CurrentURIMetaData>${escape(didl(track))}</CurrentURIMetaData>")
        soap("Play", "<Speed>1</Speed>")
    }

    override fun resume() {
        soap("Play", "<Speed>1</Speed>")
    }

    override fun pause() {
        soap("Pause")
    }

    override fun stop() {
        soap("Stop")
    }

    override fun seek(ms: Long) {
        soap("Seek", "<Unit>REL_TIME</Unit><Target>${clock(ms)}</Target>")
    }

    override fun status(): RStatus? {
        val transport = soap("GetTransportInfo")
        val position = soap("GetPositionInfo")
        val state = when (tag(transport, "CurrentTransportState")) {
            "PLAYING" -> RState.PLAYING
            "PAUSED_PLAYBACK", "PAUSED_RECORDING" -> RState.PAUSED
            "TRANSITIONING" -> RState.LOADING
            else -> RState.STOPPED
        }
        return RStatus(state, parseClock(tag(position, "RelTime")), parseClock(tag(position, "TrackDuration")))
    }
}

/** Roku acceptă doar redarea unei adrese, pauza și starea: fără salt în melodie. */
class RokuRenderer(private val info: RendererInfo) : Renderer {
    override val canSeek = false

    private fun post(path: String) {
        val request = Request.Builder().url(info.url.trimEnd('/') + path).post("".toRequestBody()).build()
        http.newCall(request).execute().use { if (!it.isSuccessful) throw IOException("Roku: cod ${it.code}") }
    }

    private fun enc(text: String) = URLEncoder.encode(text, "UTF-8")

    override fun load(track: TrackInfo) {
        val format = when (track.mime) {
            "audio/mpeg" -> "mp3"
            "audio/mp4" -> "m4a"
            "audio/aac" -> "aac"
            "audio/flac" -> "flac"
            "audio/wav" -> "wav"
            else -> track.url.substringAfterLast('.', "mp3")
        }
        post(
            "/input/15985?t=a&u=${enc(track.url)}&songname=${enc(track.title)}&artistname=${enc(track.artist)}" +
                "&albumname=${enc(track.album)}&songformat=$format" + (track.art?.let { "&albumarturl=${enc(it)}" } ?: "")
        )
    }

    // Tasta Play comută între redare și pauză.
    override fun resume() {
        if (status()?.state == RState.PAUSED) post("/keypress/Play")
    }

    override fun pause() {
        if (status()?.state == RState.PLAYING) post("/keypress/Play")
    }

    override fun stop() {
        post("/keypress/Back")
    }

    override fun seek(ms: Long) = Unit

    override fun status(): RStatus? {
        val request = Request.Builder().url(info.url.trimEnd('/') + "/query/media-player").build()
        val xml = http.newCall(request).execute().use { it.body?.string().orEmpty() }
        val state = when (Regex("state=\"(\\w+)\"").find(xml)?.groupValues?.get(1)) {
            "play" -> RState.PLAYING
            "pause" -> RState.PAUSED
            "buffer", "startup" -> RState.LOADING
            else -> RState.STOPPED
        }
        fun ms(name: String) = Regex("<$name>(\\d+)").find(xml)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        return RStatus(state, ms("position"), ms("duration"))
    }
}

/** Caută în rețea (SSDP) televizoare, boxe și playere Roku. */
object Discovery {
    fun search(context: Context, onFound: (RendererInfo) -> Unit) {
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        val lock = wifi.createMulticastLock("musmix:ssdp").apply { setReferenceCounted(false); acquire() }
        val seen = HashSet<String>()
        try {
            DatagramSocket().use { socket ->
                socket.soTimeout = 700
                val group = InetAddress.getByName("239.255.255.250")
                for (target in listOf("urn:schemas-upnp-org:device:MediaRenderer:1", "roku:ecp")) {
                    val message = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n" +
                        "MAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $target\r\n\r\n").toByteArray()
                    repeat(2) { socket.send(DatagramPacket(message, message.size, group, 1900)) }
                }
                val deadline = SystemClock.elapsedRealtime() + 4500
                val buffer = ByteArray(4096)
                while (SystemClock.elapsedRealtime() < deadline) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (e: SocketTimeoutException) {
                        continue
                    }
                    val headers = String(packet.data, 0, packet.length).lineSequence()
                        .mapNotNull { line -> line.indexOf(':').takeIf { it > 0 }?.let { line.substring(0, it).trim().lowercase() to line.substring(it + 1).trim() } }
                        .toMap()
                    val location = headers["location"] ?: continue
                    if (!seen.add(location)) continue
                    runCatching { describe(location, headers["st"].orEmpty()) }.getOrNull()?.let(onFound)
                }
            }
        } finally {
            lock.release()
        }
    }

    private fun fetch(url: String): String =
        http.newCall(Request.Builder().url(url).build()).execute().use { it.body?.string().orEmpty() }

    private fun describe(location: String, st: String): RendererInfo? {
        if (st.contains("roku", ignoreCase = true)) {
            val uri = URI(location)
            val base = "http://${uri.host}:${if (uri.port > 0) uri.port else 8060}"
            val xml = fetch("$base/query/device-info")
            val name = tag(xml, "friendly-device-name") ?: tag(xml, "user-device-name") ?: "Roku"
            return RendererInfo("roku:${uri.host}", name, RendererKind.ROKU, base)
        }
        val xml = fetch(location)
        val name = tag(xml, "friendlyName") ?: return null
        val base = tag(xml, "URLBase")?.takeIf { it.isNotBlank() } ?: location
        for (block in Regex("<service>(.*?)</service>", RegexOption.DOT_MATCHES_ALL).findAll(xml)) {
            val body = block.groupValues[1]
            if (tag(body, "serviceType")?.contains("AVTransport") != true) continue
            val control = tag(body, "controlURL") ?: continue
            val id = tag(xml, "UDN") ?: location
            return RendererInfo("dlna:$id", name, RendererKind.DLNA, URL(URL(base), control).toString())
        }
        return null
    }
}
