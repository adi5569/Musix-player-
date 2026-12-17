package ro.adi.nota

import android.util.Xml
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import java.io.Closeable
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.time.Duration
import java.util.EnumSet
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient
import org.apache.commons.net.util.TrustManagerUtils
import javax.net.ssl.SSLException
import org.xmlpull.v1.XmlPullParser

data class RemoteEntry(val name: String, val isFolder: Boolean, val size: Long, val modified: Long)

/** Căile sunt relative la folderul ales în setările serverului și folosesc „/”. */
interface RemoteClient : Closeable {
    fun list(path: String): List<RemoteEntry>
    fun open(path: String, offset: Long): InputStream
    fun size(path: String): Long
    override fun close() {}
}

class LoginException : IOException("Utilizator sau parolă greșită")

fun newClient(server: Server): RemoteClient = when (server.type) {
    ServerType.FTP, ServerType.FTPS -> FtpRemote(server)
    ServerType.SMB -> SmbRemote(server)
    ServerType.WEBDAV -> WebDavRemote(server)
}

/** Câte un client pentru fiecare server, refolosit cât timp setările lui nu se schimbă. */
object Remotes {
    private val clients = ConcurrentHashMap<Long, Pair<Server, RemoteClient>>()

    @Synchronized
    fun of(server: Server): RemoteClient {
        clients[server.id]?.let { (saved, client) -> if (saved == server) return client }
        clients.remove(server.id)?.second?.let { old -> Thread { runCatching { old.close() } }.start() }
        return newClient(server).also { clients[server.id] = server to it }
    }
}

fun describeError(error: Throwable): String {
    val causes = generateSequence(error) { it.cause }.take(6).toList()
    val text = causes.joinToString(" ") { it.message.orEmpty() }
    return when {
        causes.any { it is LoginException } || "STATUS_LOGON_FAILURE" in text -> "Utilizator sau parolă greșită"
        "STATUS_BAD_NETWORK_NAME" in text -> "Folderul partajat nu există"
        "STATUS_ACCESS_DENIED" in text -> "Acces refuzat"
        causes.any { it is SSLException } && ("cert" in text.lowercase() || "hostname" in text.lowercase()) ->
            "Certificatul serverului nu e de încredere. Dacă e auto-semnat și ai încredere în el, bifează «Acceptă certificat auto-semnat»."
        causes.any { it is SSLException } -> "Conexiune criptată eșuată: " + (causes.firstNotNullOfOrNull { it.message }?.take(120) ?: "")
        causes.any { it is UnknownHostException } -> "Adresa nu a fost găsită"
        causes.any { it is SocketTimeoutException || it is ConnectException || it is NoRouteToHostException } ->
            "Serverul nu răspunde. Verifică adresa, portul și rețeaua."
        else -> causes.firstNotNullOfOrNull { it.message }?.take(160) ?: "Eroare necunoscută"
    }
}

private fun join(base: String, path: String): String = when {
    path.isEmpty() -> base
    base.isEmpty() -> path
    else -> base.trimEnd('/') + "/" + path
}

private class FtpRemote(private val server: Server) : RemoteClient {
    // O conexiune FTP face un singur lucru odată: una pentru listare, câte una pentru fiecare fișier deschis.
    private var listing: FTPClient? = null
    private var root = ""

    private fun connect(): FTPClient {
        val port = server.port.takeIf { it > 0 } ?: server.type.defaultPort
        val secure = server.type == ServerType.FTPS
        val ftp: FTPClient = if (secure) {
            // Port 990 = FTPS implicit; altfel FTPS explicit (AUTH TLS pe portul obișnuit).
            FTPSClient(port == 990).apply {
                if (server.trustAnyCertificate) {
                    trustManager = TrustManagerUtils.getAcceptAllTrustManager()
                    isEndpointCheckingEnabled = false
                }
            }
        } else FTPClient()
        ftp.connectTimeout = 10_000
        ftp.defaultTimeout = 15_000
        ftp.setAutodetectUTF8(true)
        try {
            ftp.connect(server.address, port)
            if (!FTPReply.isPositiveCompletion(ftp.replyCode)) throw IOException(ftp.replyString.trim())
            ftp.soTimeout = 15_000
            val user = server.user.ifEmpty { "anonymous" }
            val password = if (server.user.isEmpty()) "anonymous@" else server.password
            if (!ftp.login(user, password)) throw LoginException()
            if (ftp is FTPSClient) {
                ftp.execPBSZ(0)
                ftp.execPROT("P") // criptează și transferul fișierelor, nu doar autentificarea
            }
            ftp.setDataTimeout(Duration.ofSeconds(15))
            ftp.enterLocalPassiveMode()
            ftp.setFileType(FTP.BINARY_FILE_TYPE)
            if (root.isEmpty()) {
                val folder = server.folder.trimEnd('/')
                root = if (server.folder.startsWith("/")) folder.ifEmpty { "/" }
                else join(ftp.printWorkingDirectory() ?: "/", folder)
            }
        } catch (e: Exception) {
            runCatching { ftp.disconnect() }
            throw e
        }
        return ftp
    }

    @Synchronized
    override fun list(path: String): List<RemoteEntry> {
        fun read(ftp: FTPClient): List<RemoteEntry> {
            val folder = join(root, path)
            if (!ftp.changeWorkingDirectory(folder)) throw IOException("Folderul nu există: $folder")
            val files = if (ftp.hasFeature("MLST")) ftp.mlistDir() else ftp.listFiles()
            return files.filterNotNull()
                .filter { it.name != "." && it.name != ".." }
                .map { RemoteEntry(it.name, it.isDirectory, it.size, it.timestamp?.timeInMillis ?: 0L) }
        }
        listing?.let { old -> runCatching { return read(old) }.onFailure { runCatching { old.disconnect() } } }
        val fresh = connect()
        listing = fresh
        return read(fresh)
    }

    override fun open(path: String, offset: Long): InputStream {
        val ftp = connect()
        try {
            ftp.restartOffset = offset
            val data = ftp.retrieveFileStream(join(root, path)) ?: throw IOException(ftp.replyString.trim())
            return object : FilterInputStream(data) {
                override fun close() {
                    runCatching { super.close() }
                    runCatching { ftp.disconnect() }
                }
            }
        } catch (e: Exception) {
            runCatching { ftp.disconnect() }
            throw e
        }
    }

    override fun size(path: String): Long {
        val name = path.substringAfterLast('/')
        return list(path.substringBeforeLast('/', "")).first { it.name == name }.size
    }

    @Synchronized
    override fun close() {
        runCatching { listing?.disconnect() }
        listing = null
    }
}

private class SmbRemote(private val server: Server) : RemoteClient {
    private val shareName = server.folder.trim('/').substringBefore('/')
    private val base = server.folder.trim('/').substringAfter('/', "")
    private var client: SMBClient? = null
    private var disk: DiskShare? = null

    @Synchronized
    private fun share(): DiskShare {
        disk?.let { if (it.isConnected && it.treeConnect.session.connection.isConnected) return it }
        reset()
        if (shareName.isEmpty()) throw IOException("Scrie numele folderului partajat")
        val config = SmbConfig.builder()
            .withTimeout(15, TimeUnit.SECONDS)
            .withSoTimeout(30, TimeUnit.SECONDS)
            .build()
        val smb = SMBClient(config)
        client = smb
        val connection = smb.connect(server.address, server.port.takeIf { it > 0 } ?: server.type.defaultPort)
        val auth = if (server.user.isEmpty()) {
            AuthenticationContext.guest()
        } else {
            // „DOMENIU\utilizator” este acceptat.
            val domain = server.user.substringBefore('\\', "")
            AuthenticationContext(server.user.substringAfter('\\'), server.password.toCharArray(), domain)
        }
        return (connection.authenticate(auth).connectShare(shareName) as DiskShare).also { disk = it }
    }

    private fun path(path: String) = join(base, path).replace('/', '\\')

    override fun list(path: String): List<RemoteEntry> = share().list(path(path))
        .filter { it.fileName != "." && it.fileName != ".." }
        .map {
            val folder = it.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L
            RemoteEntry(it.fileName, folder, it.endOfFile, it.lastWriteTime.toEpochMillis())
        }

    override fun open(path: String, offset: Long): InputStream {
        val file = share().openFile(
            path(path),
            EnumSet.of(AccessMask.GENERIC_READ),
            null,
            SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OPEN,
            null,
        )
        return object : InputStream() {
            private var position = offset

            override fun read(): Int {
                val one = ByteArray(1)
                return if (read(one, 0, 1) == 1) one[0].toInt() and 0xff else -1
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val count = file.read(b, position, off, len)
                if (count > 0) position += count
                return count
            }

            override fun close() {
                runCatching { file.close() }
            }
        }
    }

    override fun size(path: String): Long = share().getFileInformation(path(path)).standardInformation.endOfFile

    private fun reset() {
        runCatching { client?.close() }
        client = null
        disk = null
    }

    @Synchronized
    override fun close() = reset()
}

private class WebDavRemote(private val server: Server) : RemoteClient {
    private val base: HttpUrl = server.address.trim().trimEnd('/')
        .let { if ("://" in it) it else "http://$it" }
        .toHttpUrl()

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun url(path: String, folder: Boolean): HttpUrl {
        val builder = base.newBuilder()
        path.split('/').filter { it.isNotEmpty() }.forEach { builder.addPathSegment(it) }
        val url = builder.build()
        // Folderele se cer cu „/” la final, altfel multe servere răspund cu o redirecționare.
        return if (folder && url.pathSegments.last().isNotEmpty()) url.newBuilder().addPathSegment("").build() else url
    }

    private fun request(url: HttpUrl) = Request.Builder().url(url).apply {
        if (server.user.isNotEmpty()) {
            header("Authorization", Credentials.basic(server.user, server.password, Charsets.UTF_8))
        }
    }

    override fun list(path: String): List<RemoteEntry> {
        val url = url(path, folder = true)
        val body = """<?xml version="1.0"?><d:propfind xmlns:d="DAV:"><d:prop>""" +
            """<d:resourcetype/><d:getcontentlength/><d:getlastmodified/></d:prop></d:propfind>"""
        val request = request(url).method("PROPFIND", body.toRequestBody()).header("Depth", "1").build()
        http.newCall(request).execute().use { response ->
            if (response.code == 401) throw LoginException()
            if (response.code != 207) throw IOException("Serverul nu răspunde ca WebDAV (cod ${response.code})")
            return parse(response.body!!.byteStream(), response.request.url)
        }
    }

    private fun parse(stream: InputStream, requested: HttpUrl): List<RemoteEntry> {
        val self = requested.pathSegments.filter { it.isNotEmpty() }
        val result = mutableListOf<RemoteEntry>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(stream, null)
        val dates = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)
        var href = ""
        var folder = false
        var size = 0L
        var modified = 0L
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.namespace == "DAV:") {
                when (parser.name) {
                    "response" -> {
                        href = ""
                        folder = false
                        size = 0L
                        modified = 0L
                    }
                    "href" -> href = parser.nextText().trim()
                    "collection" -> folder = true
                    "getcontentlength" -> size = parser.nextText().trim().toLongOrNull() ?: size
                    "getlastmodified" -> {
                        val text = parser.nextText().trim()
                        modified = runCatching { dates.parse(text)?.time }.getOrNull() ?: modified
                    }
                }
            } else if (parser.eventType == XmlPullParser.END_TAG && parser.name == "response") {
                val segments = requested.resolve(href)?.pathSegments?.filter { it.isNotEmpty() } ?: continue
                if (segments != self && segments.isNotEmpty()) {
                    result += RemoteEntry(segments.last(), folder, size, modified)
                }
            }
        }
        return result
    }

    override fun open(path: String, offset: Long): InputStream {
        val request = request(url(path, folder = false)).header("Range", "bytes=$offset-").build()
        val response = http.newCall(request).execute()
        if (response.code != 206 && response.code != 200) {
            response.close()
            if (response.code == 401) throw LoginException()
            throw IOException("Serverul a răspuns cu ${response.code}")
        }
        val stream = response.body!!.byteStream()
        // Unele servere ignoră Range și trimit fișierul de la început.
        if (response.code == 200) stream.skipFully(offset)
        return stream
    }

    override fun size(path: String): Long {
        http.newCall(request(url(path, folder = false)).head().build()).execute().use {
            if (!it.isSuccessful) throw IOException("Serverul a răspuns cu ${it.code}")
            return it.header("Content-Length")?.toLong() ?: throw IOException("Mărime necunoscută")
        }
    }

    private fun InputStream.skipFully(count: Long) {
        val buffer = ByteArray(32 * 1024)
        var left = count
        while (left > 0) {
            val read = read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
            if (read < 0) throw IOException("Fișier mai scurt decât era de așteptat")
            left -= read
        }
    }
}
