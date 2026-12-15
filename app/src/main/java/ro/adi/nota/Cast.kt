package ro.adi.nota

import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastState
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Starea Chromecast, citită de interfață și de serviciul de redare. */
object CastBridge {
    private var context: CastContext? = null
    private var tried = false

    var state by mutableIntStateOf(CastState.NO_DEVICES_AVAILABLE)
        private set
    var deviceName by mutableStateOf<String?>(null)
        private set

    /** Piesele așa cum erau înainte să fie expuse prin rețea, ca să le putem readuce pe telefon. */
    private val originals = ConcurrentHashMap<String, MediaItem>()

    /** Null dacă telefonul nu are Google Play Services. */
    @Synchronized
    fun init(app: Context): CastContext? {
        if (tried) return context
        tried = true
        context = runCatching { CastContext.getSharedInstance(app.applicationContext) }.getOrNull()
        context?.let { cast ->
            state = cast.castState
            cast.addCastStateListener {
                state = it
                deviceName = cast.sessionManager.currentCastSession?.castDevice?.friendlyName
            }
        }
        return context
    }

    fun endSession() {
        context?.sessionManager?.endCurrentSession(true)
    }

    fun expose(app: Context, item: MediaItem): MediaItem {
        originals[item.mediaId] = item
        val name = item.requestMetadata.extras?.getString("file").orEmpty()
            .ifEmpty { item.mediaId.substringAfterLast('/') }
        val url = CastServer.url(app, item.mediaId, name, "t") ?: return item
        val art = CastServer.url(app, item.mediaId, "cover.jpg", "a")
        return item.buildUpon()
            .setUri(url)
            .setMimeType(mimeOf(name))
            .setMediaMetadata(item.mediaMetadata.buildUpon().setArtworkUri(art?.let(Uri::parse)).build())
            .build()
    }

    fun original(item: MediaItem): MediaItem =
        originals[item.mediaId] ?: item.buildUpon().setUri(item.mediaId).build()

    fun release() {
        originals.clear()
        CastServer.stop()
    }
}

private fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
    "mp3", "mp2", "mpga" -> "audio/mpeg"
    "flac" -> "audio/flac"
    "m4a", "m4b", "mp4" -> "audio/mp4"
    "aac" -> "audio/aac"
    "ogg", "oga", "opus" -> "audio/ogg"
    "wav", "wave" -> "audio/wav"
    "weba", "webm" -> "audio/webm"
    "mka" -> "audio/x-matroska"
    else -> "application/octet-stream"
}

/**
 * Un mic server HTTP pe rețeaua locală, ca Chromecastul să poată descărca piesele de pe telefon.
 * Servește doar piesele pregătite pentru transmitere, fiecare cu un cod secret aleator,
 * și se oprește când se încheie transmiterea.
 */
object CastServer {
    private val byToken = ConcurrentHashMap<String, String>()
    private val byId = ConcurrentHashMap<String, String>()
    private val pool = Executors.newCachedThreadPool()
    private val random = SecureRandom()
    private var server: ServerSocket? = null
    private var app: Context? = null

    @Synchronized
    private fun start(context: Context): Int {
        server?.let { return it.localPort }
        app = context.applicationContext
        val socket = ServerSocket(0)
        server = socket
        pool.execute {
            while (!socket.isClosed) {
                val client = try {
                    socket.accept()
                } catch (e: IOException) {
                    break
                }
                pool.execute { handle(client) }
            }
        }
        return socket.localPort
    }

    @Synchronized
    fun stop() {
        runCatching { server?.close() }
        server = null
        byToken.clear()
        byId.clear()
    }

    fun hostAddress(context: Context): String? {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val link = manager.getLinkProperties(manager.activeNetwork) ?: return null
        return link.linkAddresses.map { it.address }
            .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.hostAddress
    }

    fun url(context: Context, mediaId: String, name: String, kind: String): String? {
        val host = hostAddress(context) ?: return null
        val port = start(context)
        val token = byId.getOrPut(mediaId) {
            ByteArray(16).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }
                .also { byToken[it] = mediaId }
        }
        return "http://$host:$port/$kind/$token/${Uri.encode(name)}"
    }

    private fun handle(client: Socket) {
        client.use { socket ->
            try {
                socket.soTimeout = 30_000
                val reader = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                val request = reader.readLine() ?: return
                val headers = HashMap<String, String>()
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                }
                val parts = request.split(' ')
                val method = parts[0]
                val segments = parts.getOrNull(1).orEmpty().substringBefore('?').split('/').filter { it.isNotEmpty() }
                val out = socket.getOutputStream()
                if (method == "OPTIONS") return reply(out, 204, "No Content")
                val mediaId = segments.getOrNull(1)?.let { byToken[it] }
                val name = Uri.decode(segments.getOrNull(2).orEmpty())
                when {
                    method != "GET" && method != "HEAD" -> reply(out, 405, "Method Not Allowed")
                    mediaId == null -> reply(out, 404, "Not Found")
                    segments[0] == "t" -> sendFile(out, method == "HEAD", headers["range"], mediaId, name)
                    segments[0] == "a" -> sendArt(out, method == "HEAD", mediaId)
                    else -> reply(out, 404, "Not Found")
                }
            } catch (e: IOException) {
                // Chromecastul a închis conexiunea: normal la salturi în melodie.
            }
        }
    }

    private fun reply(out: java.io.OutputStream, code: Int, text: String, extra: String = "", length: Long = 0) {
        val head = "HTTP/1.1 $code $text\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Access-Control-Allow-Headers: Range, Content-Type\r\n" +
            "Access-Control-Expose-Headers: Content-Length, Content-Range, Accept-Ranges\r\n" +
            "Accept-Ranges: bytes\r\nConnection: close\r\n" +
            (if (length >= 0) "Content-Length: $length\r\n" else "") + extra + "\r\n"
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        out.flush()
    }

    private fun sendFile(out: java.io.OutputStream, headOnly: Boolean, range: String?, mediaId: String, name: String) {
        val context = app ?: return reply(out, 404, "Not Found")
        val file = try {
            context.contentResolver.openFileDescriptor(Uri.parse(mediaId), "r")
        } catch (e: Exception) {
            null
        } ?: return reply(out, 404, "Not Found")
        file.use {
            val total = it.statSize
            var start = 0L
            var end = if (total > 0) total - 1 else Long.MAX_VALUE
            var partial = false
            val match = range?.let { r -> Regex("bytes=(\\d*)-(\\d*)").matchEntire(r.trim()) }
            if (match != null && total > 0) {
                val from = match.groupValues[1]
                val to = match.groupValues[2]
                when {
                    from.isNotEmpty() -> {
                        start = from.toLong()
                        if (to.isNotEmpty()) end = minOf(to.toLong(), total - 1)
                    }
                    to.isNotEmpty() -> start = maxOf(0L, total - to.toLong())
                }
                partial = true
            }
            if (total > 0 && start >= total) {
                return reply(out, 416, "Range Not Satisfiable", "Content-Range: bytes */$total\r\n")
            }
            val length = if (total > 0) end - start + 1 else -1L
            val type = "Content-Type: ${mimeOf(name)}\r\n"
            if (partial) {
                reply(out, 206, "Partial Content", type + "Content-Range: bytes $start-$end/$total\r\n", length)
            } else {
                reply(out, 200, "OK", type, length)
            }
            if (headOnly) return
            val input = FileInputStream(it.fileDescriptor)
            input.channel.position(start)
            val buffer = ByteArray(64 * 1024)
            var left = if (length >= 0) length else Long.MAX_VALUE
            while (left > 0) {
                val count = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                if (count < 0) break
                out.write(buffer, 0, count)
                left -= count
            }
            out.flush()
        }
    }

    private fun sendArt(out: java.io.OutputStream, headOnly: Boolean, mediaId: String) {
        val context = app ?: return reply(out, 404, "Not Found")
        val image: Bitmap = loadArt(context, mediaId, 512) ?: return reply(out, 404, "Not Found")
        val bytes = ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
        reply(out, 200, "OK", "Content-Type: image/jpeg\r\n", bytes.size.toLong())
        if (!headOnly) out.write(bytes)
        out.flush()
    }
}

/** Butonul din ecranul de redare: deschide lista de dispozitive sau oprește transmiterea. */
@Composable
fun CastButton() {
    val context = LocalContext.current
    val available = remember { CastBridge.init(context) != null }
    var open by remember { mutableStateOf(false) }
    if (!available) {
        Spacer(Modifier.size(48.dp))
        return
    }
    IconButton(onClick = { open = true }) {
        Icon(
            if (CastBridge.state == CastState.CONNECTED) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
            "Transmite pe Chromecast",
        )
    }
    if (open) CastDialog { open = false }
}

@Composable
private fun CastDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val cast = remember { CastBridge.init(context) }
    var routes by remember { mutableStateOf(emptyList<MediaRouter.RouteInfo>()) }

    DisposableEffect(cast) {
        val selector = cast?.mergedSelector
        if (selector == null) {
            onDispose { }
        } else {
            val router = MediaRouter.getInstance(context)
            fun refresh() {
                routes = router.routes.filter { !it.isDefaultOrBluetooth && it.matchesSelector(selector) }
            }
            val callback = object : MediaRouter.Callback() {
                override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
                override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
                override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
            }
            router.addCallback(selector, callback, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY)
            refresh()
            onDispose { router.removeCallback(callback) }
        }
    }

    val connected = CastBridge.state == CastState.CONNECTED
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (connected) "Transmiți pe ${CastBridge.deviceName ?: "Chromecast"}" else "Transmite pe") },
        text = {
            Column {
                if (connected) {
                    Text("Muzica se redă pe dispozitivul de la distanță. Telefonul rămâne telecomanda.")
                } else if (routes.isEmpty()) {
                    Text("Caut dispozitive Chromecast… Telefonul și Chromecastul trebuie să fie în aceeași rețea Wi-Fi.")
                } else {
                    routes.forEach { route ->
                        ListItem(
                            headlineContent = { Text(route.name) },
                            supportingContent = route.description?.takeIf { it.isNotBlank() }?.let { { Text(it) } },
                            modifier = Modifier.clickable {
                                route.select()
                                onDismiss()
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (connected) {
                TextButton(onClick = {
                    CastBridge.endSession()
                    onDismiss()
                }) { Text("Oprește transmiterea") }
            } else {
                TextButton(onClick = onDismiss) { Text("Închide") }
            }
        },
    )
}

private val MediaRouter.RouteInfo.isDefaultOrBluetooth: Boolean get() = isDefault || isBluetooth
