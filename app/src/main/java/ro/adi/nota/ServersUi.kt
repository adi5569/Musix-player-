package ro.adi.nota

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Switch
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Lista serverelor din ecranul de setări. */
@Composable
fun ServerSection() {
    val context = LocalContext.current
    val store = remember { ServerStore.get(context) }
    var editing by remember { mutableStateOf<Server?>(null) }
    var adding by remember { mutableStateOf(false) }

    store.servers.forEach { server ->
        ListItem(
            headlineContent = { Text(server.title) },
            supportingContent = {
                val status = store.status[server.id]
                Text(if (status == null) server.type.label else "${server.type.label} · $status")
            },
            leadingContent = { Icon(Icons.Rounded.Dns, null) },
            modifier = Modifier.clickable { editing = server },
        )
    }
    ListItem(
        headlineContent = { Text("Adaugă server") },
        supportingContent = { Text("FTP, SMB sau WebDAV") },
        leadingContent = { Icon(Icons.Rounded.Add, null) },
        modifier = Modifier.clickable { adding = true },
    )

    if (adding || editing != null) {
        ServerDialog(
            server = editing,
            onSave = { store.save(it) },
            onDelete = {
                store.delete(it.id)
                RemoteLibrary.forget(context, it.id)
            },
            onDismiss = {
                adding = false
                editing = null
            },
        )
    }
}

@Composable
private fun ServerDialog(
    server: Server?,
    onSave: (Server) -> Unit,
    onDelete: (Server) -> Unit,
    onDismiss: () -> Unit,
) {
    var type by remember { mutableStateOf(server?.type ?: ServerType.SMB) }
    var name by remember { mutableStateOf(server?.name.orEmpty()) }
    var address by remember { mutableStateOf(server?.address.orEmpty()) }
    var port by remember { mutableStateOf(server?.port?.takeIf { it > 0 }?.toString().orEmpty()) }
    var folder by remember { mutableStateOf(server?.folder.orEmpty()) }
    var user by remember { mutableStateOf(server?.user.orEmpty()) }
    var password by remember { mutableStateOf(server?.password.orEmpty()) }
    var trustAny by remember { mutableStateOf(server?.trustAnyCertificate ?: false) }
    var message by remember { mutableStateOf<String?>(null) }
    var test by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val id = remember { server?.id ?: System.currentTimeMillis() }

    fun build(): Server {
        var host = address.trim()
        var path = folder.trim().replace('\\', '/')
        if (type != ServerType.WEBDAV) {
            // Acceptă și adrese lipite întregi, de tipul smb://nas/Muzica sau \\nas\Muzica.
            host = host.replace('\\', '/').substringAfter("://").trimStart('/')
            if ('/' in host) {
                if (path.isEmpty()) path = host.substringAfter('/')
                host = host.substringBefore('/')
            }
            if (port.isEmpty() && host.count { it == ':' } == 1) {
                port = host.substringAfter(':').filter { it.isDigit() }
                host = host.substringBefore(':')
            }
        }
        return Server(
            id, type, name.trim(), host,
            if (type == ServerType.WEBDAV) 0 else port.toIntOrNull() ?: 0,
            if (type == ServerType.WEBDAV) "" else path,
            user.trim(), password,
            trustAnyCertificate = type == ServerType.FTPS && trustAny,
        )
    }

    fun problem(candidate: Server): String? = when {
        candidate.address.isEmpty() -> "Scrie adresa serverului"
        candidate.type == ServerType.SMB && candidate.folder.trim('/').isEmpty() -> "Scrie folderul partajat"
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (server == null) "Server nou" else "Server") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    ServerType.entries.forEach {
                        FilterChip(
                            selected = it == type,
                            onClick = {
                                type = it
                                message = null
                            },
                            label = { Text(it.label) },
                        )
                    }
                }
                Field("Nume (opțional)", name) { name = it }
                if (type == ServerType.WEBDAV) {
                    Field("Adresă URL", address, KeyboardType.Uri, "http://192.168.1.10/dav/muzica") { address = it }
                } else {
                    Field("Adresă sau IP", address, KeyboardType.Uri, "192.168.1.10") { address = it }
                    Field("Port (${type.defaultPort})", port, KeyboardType.Number) { value ->
                        port = value.filter { it.isDigit() }.take(5)
                    }
                    if (type == ServerType.SMB) {
                        Field("Folder partajat", folder, hint = "Muzica sau Muzica/Rock") { folder = it }
                    } else {
                        Field("Folder (opțional)", folder, hint = "muzica") { folder = it }
                    }
                }
                Field("Utilizator (opțional)", user) { user = it }
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Parolă") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (type == ServerType.FTPS) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Acceptă certificat auto-semnat")
                            Text(
                                "Doar pentru serverul tău de acasă. Fără verificare, cineva din rețea s-ar putea da drept server.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = trustAny, onCheckedChange = { trustAny = it })
                    }
                }
                if (type == ServerType.FTP || (type == ServerType.WEBDAV && !address.trim().startsWith("https://"))) {
                    Text(
                        "Conexiune necriptată: folosește-o doar în rețeaua ta de acasă.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
                Row {
                    TextButton(
                        onClick = {
                            val candidate = build()
                            message = problem(candidate)
                            if (message == null) {
                                test?.cancel()
                                message = "Se conectează…"
                                test = scope.launch {
                                    message = withContext(Dispatchers.IO) {
                                        runCatching { newClient(candidate).use { it.list("").size } }
                                            .fold({ "Conectat: $it elemente în folder" }, { describeError(it) })
                                    }
                                }
                            }
                        },
                    ) { Text("Testează") }
                    if (server != null) {
                        TextButton(
                            onClick = {
                                onDelete(server)
                                onDismiss()
                            },
                        ) { Text("Șterge", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val candidate = build()
                    message = problem(candidate)
                    if (message == null) {
                        onSave(candidate)
                        onDismiss()
                    }
                },
            ) { Text("Salvează") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Renunță") } },
    )
}

@Composable
private fun Field(
    label: String,
    value: String,
    keyboard: KeyboardType = KeyboardType.Text,
    hint: String = "",
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = if (hint.isEmpty()) null else ({ Text(hint) }),
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        modifier = Modifier.fillMaxWidth(),
    )
}
