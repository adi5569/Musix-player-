@file:OptIn(ExperimentalMaterial3Api::class)

package ro.adi.nota

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun App() {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val prefs = remember { context.getSharedPreferences("nota", Context.MODE_PRIVATE) }
    var folders by remember { mutableStateOf(prefs.getStringSet("folders", emptySet()).orEmpty().toSet()) }
    var refresh by remember { mutableIntStateOf(0) }
    var tracks by remember { mutableStateOf(emptyList<Track>()) }
    var loading by remember { mutableStateOf(true) }

    // Navigare
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var albumKey by rememberSaveable { mutableStateOf<String?>(null) }
    var artistName by rememberSaveable { mutableStateOf<String?>(null) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var showPlayer by rememberSaveable { mutableStateOf(false) }

    val controller = rememberController()
    val now = rememberNowPlaying(controller)

    val permission =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        refresh++
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            folders = folders + uri.toString()
            prefs.edit().putStringSet("folders", folders).apply()
        }
    }

    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED) {
            askPermission.launch(permission)
        }
    }
    LaunchedEffect(folders, refresh) {
        loading = true
        ArtCache.missing.clear()
        tracks = withContext(Dispatchers.IO) { scanLibrary(context, folders) }
        loading = false
    }

    val albums = remember(tracks) { albumsOf(tracks) }
    val artists = remember(tracks) { artistsOf(tracks) }
    val found = remember(tracks, query) {
        if (query.isBlank()) tracks else tracks.filter {
            it.title.contains(query, true) || it.artist.contains(query, true) || it.album.contains(query, true)
        }
    }
    val foundAlbums = remember(found) { albumsOf(found) }
    val foundArtists = remember(found) { artistsOf(found) }
    val album = albums.find { it.key == albumKey }
    val artist = artists.find { it.name == artistName }

    fun play(list: List<Track>, start: Int) {
        val player = controller ?: return
        player.setMediaItems(list.map { it.toMediaItem() }, start, 0L)
        player.prepare()
        player.play()
    }

    fun playAll(list: List<Track>) {
        controller?.shuffleModeEnabled = false
        play(list, 0)
    }

    fun shuffle(list: List<Track>) {
        if (list.isEmpty()) return
        controller?.shuffleModeEnabled = true
        play(list, list.indices.random())
    }

    fun back() {
        when {
            albumKey != null -> albumKey = null
            artistName != null -> artistName = null
            else -> {
                searching = false
                query = ""
            }
        }
    }
    BackHandler(enabled = albumKey != null || artistName != null || searching) { back() }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                val detail = album?.title ?: artist?.name
                TopAppBar(
                    navigationIcon = {
                        if (detail != null || searching) {
                            IconButton(onClick = { back() }) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Înapoi")
                            }
                        }
                    },
                    title = {
                        when {
                            detail != null -> Text(detail, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            searching -> SearchField(query) { query = it }
                            else -> Text("Musix player")
                        }
                    },
                    actions = {
                        if (detail == null && !searching) {
                            IconButton(onClick = { searching = true }) { Icon(Icons.Rounded.Search, "Caută") }
                        }
                        OverflowMenu(
                            onAddFolder = { pickFolder.launch(null) },
                            onRescan = { refresh++ },
                        )
                    },
                )
            },
            bottomBar = {
                if (controller != null && now.uri != null) {
                    MiniPlayer(now, controller) {
                        focusManager.clearFocus()
                        showPlayer = true
                    }
                }
            },
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize()) {
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                when {
                    !loading && tracks.isEmpty() -> EmptyLibrary(
                        onAllow = { askPermission.launch(permission) },
                        onAddFolder = { pickFolder.launch(null) },
                    )
                    album != null -> CollectionScreen(
                        album.title, album.artist, album.tracks, now.uri, ::play, ::playAll, ::shuffle,
                    )
                    artist != null -> CollectionScreen(
                        artist.name, "Artist", artist.tracks, now.uri, ::play, ::playAll, ::shuffle,
                    )
                    else -> LibraryTabs(
                        tab = tab,
                        onTab = { tab = it },
                        tracks = found,
                        albums = foundAlbums,
                        artists = foundArtists,
                        currentUri = now.uri,
                        onPlay = ::play,
                        onShuffle = ::shuffle,
                        onAlbum = { albumKey = it.key },
                        onArtist = { artistName = it.name },
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = showPlayer && controller != null && now.uri != null,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            if (controller != null) NowPlayingScreen(now, controller) { showPlayer = false }
        }
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    TextField(
        value = query,
        onValueChange = onQuery,
        placeholder = { Text("Caută melodii, albume, artiști") },
        singleLine = true,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}

@Composable
private fun OverflowMenu(onAddFolder: () -> Unit, onRescan: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, "Meniu") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Adaugă folder") },
                onClick = {
                    open = false
                    onAddFolder()
                },
            )
            DropdownMenuItem(
                text = { Text("Rescanează biblioteca") },
                onClick = {
                    open = false
                    onRescan()
                },
            )
        }
    }
}

@Composable
private fun EmptyLibrary(onAllow: () -> Unit, onAddFolder: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Nicio melodie găsită", textAlign = TextAlign.Center)
        Button(onClick = onAddFolder, modifier = Modifier.padding(top = 16.dp)) { Text("Adaugă folder") }
        TextButton(onClick = onAllow) { Text("Permite accesul la muzică") }
    }
}
