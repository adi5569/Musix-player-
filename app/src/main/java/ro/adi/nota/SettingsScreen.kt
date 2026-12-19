@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package ro.adi.nota

import android.os.Build
import kotlin.math.roundToInt
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
fun SettingsScreen(settings: Settings, onClose: () -> Unit) {
    val context = LocalContext.current
    val version = remember {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }
    BackHandler(onBack = onClose)

    Surface(Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Setări") },
                    navigationIcon = {
                        IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Înapoi") }
                    },
                )
            },
        ) { padding ->
            Column(
                Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())
                    .navigationBarsPadding().padding(bottom = 24.dp)
            ) {
                Section("Sursa muzicii")
                Choice("Afișează", LibrarySource.entries, settings.source, { it.label }) { settings.source = it }
                ServerSection()

                Section("Aspect")
                Choice("Temă", ThemeMode.entries, settings.theme, { it.label }) { settings.theme = it }
                Toggle("Negru pur", "Fundal complet negru în tema întunecată", settings.pureBlack) {
                    settings.pureBlack = it
                }
                if (Build.VERSION.SDK_INT >= 31) {
                    Toggle("Material You", "Culori din imaginea de fundal a telefonului", settings.dynamicColor) {
                        settings.dynamicColor = it
                    }
                }
                if (!(Build.VERSION.SDK_INT >= 31 && settings.dynamicColor)) {
                    Choice("Culoare de accent", Accent.entries, settings.accent, { it.label }) { settings.accent = it }
                }
                Toggle("Culori din copertă", "Pentru ecranul de redare și mini-player", settings.coverColors) {
                    settings.coverColors = it
                }

                Section("Player")
                Choice("Ecran de redare", PlayerStyle.entries, settings.playerStyle, { it.label }) {
                    settings.playerStyle = it
                }
                Toggle("Animație de lavă", "Fundal în mișcare pe ecranul de redare, în culorile copertei", settings.lava) {
                    settings.lava = it
                }
                Toggle("Culori ambientale", "Fundal de lavă în mișcare pe pagini, în culorile copertei sau avatarului", settings.ambient) {
                    settings.ambient = it
                }
                Choice("Mini-player", MiniPlayerStyle.entries, settings.miniPlayer, { it.label }) {
                    settings.miniPlayer = it
                }
                Choice("Bara de progres", SeekBarStyle.entries, settings.seekBar, { it.label }) {
                    settings.seekBar = it
                }

                Section("Notificare")
                Choice("Imagine", NotificationArt.entries, settings.notificationArt, { it.label }) {
                    settings.notificationArt = it
                }
                Choice(
                    "Butoane în plus",
                    NotificationButtons.entries,
                    settings.notificationButtons,
                    { it.label },
                ) { settings.notificationButtons = it }
                Text(
                    "Forma cardului de notificare este stabilită de Android.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )

                Section("Redare și bibliotecă")
                Toggle("Pauză la scoaterea căștilor", "Și la deconectarea Bluetooth", settings.pauseOnUnplug) {
                    settings.pauseOnUnplug = it
                }
                Toggle("Reia ultima coadă", "La pornire, în pauză, de unde ai rămas", settings.resumeQueue) {
                    settings.resumeQueue = it
                }
                Toggle("Ascunde sunetele scurte", "Fișierele sub 30 de secunde", settings.hideShort) {
                    settings.hideShort = it
                }
                Choice("Fila de pornire", StartTab.entries, settings.startTab, { it.label }) {
                    settings.startTab = it
                }

                Section("Versuri")
                Toggle("Descarcă versuri automat", "Din LRCLIB, gratuit. Trimite doar titlul, artistul și durata", settings.lyricsAuto) {
                    settings.lyricsAuto = it
                }
                Choice("Mărime text", LyricsSize.entries, settings.lyricsSize, { it.label }) { settings.lyricsSize = it }
                Choice("Aliniere", LyricsAlign.entries, settings.lyricsAlign, { it.label }) { settings.lyricsAlign = it }
                Toggle("Estompează liniile inactive", "Doar pe Android 12 sau mai nou", settings.lyricsBlur) {
                    settings.lyricsBlur = it
                }
                ListItem(
                    headlineContent = { Text("Sincronizare") },
                    supportingContent = {
                        Column {
                            Text("%+.1f s. Pozitiv = versurile apar mai devreme".format(settings.lyricsOffset / 1000f))
                            androidx.compose.material3.Slider(
                                value = settings.lyricsOffset.toFloat(),
                                onValueChange = { settings.lyricsOffset = (it / 100f).roundToInt() * 100 },
                                valueRange = -3000f..3000f,
                            )
                        }
                    },
                )

                Section("Despre")
                ListItem(headlineContent = { Text("Musmix player") }, supportingContent = { Text("Versiunea $version") })
                var showLog by remember { mutableStateOf(false) }
                ListItem(
                    headlineContent = { Text("Jurnal de diagnostic") },
                    supportingContent = { Text("Ajută la găsirea problemelor de redare") },
                    modifier = Modifier.clickable { showLog = true },
                )
                if (showLog) {
                    AlertDialog(
                        onDismissRequest = { showLog = false },
                        title = { Text("Jurnal de diagnostic") },
                        text = {
                            Column(Modifier.verticalScroll(rememberScrollState())) {
                                Text(Diag.text(), style = MaterialTheme.typography.bodySmall)
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                val clip = context.getSystemService(android.content.ClipboardManager::class.java)
                                clip.setPrimaryClip(android.content.ClipData.newPlainText("jurnal", Diag.text()))
                                android.widget.Toast.makeText(context, "Copiat", android.widget.Toast.LENGTH_SHORT).show()
                            }) { Text("Copiază") }
                        },
                        dismissButton = {
                            TextButton(onClick = { Diag.clear(); showLog = false }) { Text("Șterge") }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
    )
}

@Composable
private fun Toggle(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
        modifier = Modifier.clickable { onChange(!checked) },
    )
}

@Composable
private fun <T> Choice(
    title: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option ->
                FilterChip(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    label = { Text(label(option)) },
                    leadingIcon = if (option == selected) {
                        { Icon(Icons.Rounded.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }
                    } else {
                        null
                    },
                )
            }
        }
    }
}
