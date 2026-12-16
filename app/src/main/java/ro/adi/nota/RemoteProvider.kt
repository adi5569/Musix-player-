package ro.adi.nota

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.system.ErrnoException
import android.system.OsConstants
import android.util.Log
import java.io.FileNotFoundException
import java.io.InputStream

private const val AUTHORITY = "ro.adi.nota.remote"

fun isRemoteUri(uri: String) = uri.startsWith("content://$AUTHORITY/")

fun remoteUri(serverId: Long, path: String, size: Long, modified: Long): String {
    val builder = Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(serverId.toString())
    path.split('/').filter { it.isNotEmpty() }.forEach { builder.appendPath(it) }
    return builder.appendQueryParameter("s", size.toString())
        .appendQueryParameter("m", modified.toString())
        .build().toString()
}

/**
 * Face fișierele de pe server să arate ca niște fișiere de pe telefon, cu salt la orice poziție.
 * Așa motorul VLC și cititorul de coperte le deschid la fel ca pe cele locale.
 */
class RemoteProvider : ContentProvider() {

    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val context = context ?: throw FileNotFoundException()
        val segments = uri.pathSegments
        val server = segments.firstOrNull()?.toLongOrNull()?.let { ServerStore.get(context).find(it) }
        if (server == null || mode != "r") throw FileNotFoundException("Server necunoscut")
        val reader = RemoteReader(
            server,
            segments.drop(1).joinToString("/"),
            uri.getQueryParameter("s")?.toLongOrNull() ?: 0L,
        )
        // Un fir separat pentru fiecare fișier, ca un server lent să nu le blocheze pe celelalte.
        val thread = HandlerThread("remote-file").apply { start() }
        return context.getSystemService(StorageManager::class.java).openProxyFileDescriptor(
            ParcelFileDescriptor.MODE_READ_ONLY,
            object : ProxyFileDescriptorCallback() {
                override fun onGetSize(): Long = guard("size") { reader.size() }

                override fun onRead(offset: Long, size: Int, data: ByteArray): Int =
                    guard("read") { reader.read(offset, size, data) }

                override fun onRelease() {
                    reader.close()
                    thread.quitSafely()
                }
            },
            Handler(thread.looper),
        )
    }

    private fun <T> guard(what: String, block: () -> T): T = try {
        block()
    } catch (e: Exception) {
        Log.w("Musix", "Citire de pe server eșuată: ${describeError(e)}")
        throw ErrnoException(what, OsConstants.EIO)
    }

    override fun getType(uri: Uri) = "audio/*"
    override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}

private const val BLOCK = 256 * 1024
private const val KEPT_BLOCKS = 8

/** Citește pe bucăți și ține ultimele bucăți în memorie; citirea în ordine folosește un singur transfer. */
private class RemoteReader(private val server: Server, private val path: String, private var length: Long) {
    private val blocks = LinkedHashMap<Long, ByteArray>(16, 0.75f, true)
    private var stream: InputStream? = null
    private var position = 0L

    fun size(): Long {
        if (length <= 0) length = Remotes.of(server).size(path)
        return length
    }

    fun read(offset: Long, size: Int, data: ByteArray): Int {
        var done = 0
        while (done < size) {
            val at = offset + done
            if (at >= size()) break
            val block = block(at / BLOCK)
            val from = (at % BLOCK).toInt()
            val count = minOf(size - done, block.size - from)
            if (count <= 0) break
            System.arraycopy(block, from, data, done, count)
            done += count
        }
        return done
    }

    private fun block(number: Long): ByteArray {
        blocks[number]?.let { return it }
        // Conexiunea poate expira în pauză sau serverul poate pica o clipă: încercăm de trei ori, cu pauze.
        var attempt = 0
        while (true) {
            try {
                return fetch(number)
            } catch (e: Exception) {
                close()
                if (++attempt >= 3) throw e
                Thread.sleep(attempt * 1500L)
            }
        }
    }

    private fun fetch(number: Long): ByteArray {
        val start = number * BLOCK
        if (stream == null || start < position || start - position > 2L * BLOCK) {
            close()
            stream = Remotes.of(server).open(path, start)
            position = start
        }
        while (true) {
            val current = position / BLOCK
            val bytes = ByteArray(minOf(BLOCK.toLong(), size() - position).toInt())
            var filled = 0
            while (filled < bytes.size) {
                val count = stream!!.read(bytes, filled, bytes.size - filled)
                if (count < 0) throw java.io.EOFException("Transfer întrerupt")
                filled += count
            }
            position += filled
            blocks[current] = bytes
            while (blocks.size > KEPT_BLOCKS) blocks.remove(blocks.keys.first())
            if (current == number) return bytes
        }
    }

    fun close() {
        runCatching { stream?.close() }
        stream = null
    }
}
