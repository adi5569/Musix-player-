package ro.adi.nota

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

enum class ServerType(val label: String, val defaultPort: Int) {
    FTP("FTP", 21), FTPS("FTPS", 21), SMB("SMB", 445), WEBDAV("WebDAV", 0)
}

/**
 * Un server cu muzică. `address` este numele sau IP-ul (la WebDAV, adresa URL completă),
 * iar `folder` este folderul de pornire (la SMB, folderul partajat și eventual un subfolder).
 */
data class Server(
    val id: Long,
    val type: ServerType,
    val name: String,
    val address: String,
    val port: Int,
    val folder: String,
    val user: String,
    val password: String,
    /** Doar la FTPS: acceptă și certificate auto-semnate (fără verificarea emitentului). */
    val trustAnyCertificate: Boolean = false,
) {
    val title: String get() = name.ifBlank { address }

    override fun toString() = "${type.label} $title" // fără parolă, ca să nu ajungă în jurnale
}

/** Serverele salvate pe telefon. Parolele sunt criptate cu o cheie din Android Keystore. */
class ServerStore private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("servers", Context.MODE_PRIVATE)

    var servers by mutableStateOf(read())
        private set

    /** Ultima stare a fiecărui server, afișată în setări. */
    val status = mutableStateMapOf<Long, String>()

    fun find(id: Long): Server? = servers.find { it.id == id }

    fun save(server: Server) {
        val others = servers.filterNot { it.id == server.id }
        write((others + server).sortedBy { it.id })
        status.remove(server.id)
    }

    fun delete(id: Long) {
        write(servers.filterNot { it.id == id })
        status.remove(id)
    }

    private fun write(list: List<Server>) {
        val json = JSONArray()
        list.forEach {
            json.put(
                JSONObject().put("id", it.id).put("type", it.type.name).put("name", it.name)
                    .put("address", it.address).put("port", it.port).put("folder", it.folder)
                    .put("user", it.user).put("secret", Secrets.encrypt(it.password))
                    .put("trustAny", it.trustAnyCertificate)
            )
        }
        prefs.edit().putString("list", json.toString()).apply()
        servers = list
    }

    private fun read(): List<Server> = runCatching {
        val json = JSONArray(prefs.getString("list", "[]"))
        List(json.length()) { i ->
            val s = json.getJSONObject(i)
            Server(
                s.getLong("id"), ServerType.valueOf(s.getString("type")), s.getString("name"),
                s.getString("address"), s.getInt("port"), s.getString("folder"), s.getString("user"),
                Secrets.decrypt(s.optString("secret")), s.optBoolean("trustAny", false),
            )
        }
    }.getOrDefault(emptyList())

    companion object {
        @Volatile private var instance: ServerStore? = null

        fun get(context: Context): ServerStore = instance ?: synchronized(this) {
            instance ?: ServerStore(context.applicationContext).also { instance = it }
        }
    }
}

private object Secrets {
    private const val ALIAS = "musix.servers"

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
            generateKey()
        }
    }

    fun encrypt(text: String): String {
        if (text.isEmpty()) return ""
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    fun decrypt(text: String): String = runCatching {
        if (text.isEmpty()) return ""
        val bytes = Base64.decode(text, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        String(cipher.doFinal(bytes, 12, bytes.size - 12))
    }.getOrDefault("")
}
