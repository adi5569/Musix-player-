@file:OptIn(ExperimentalMaterial3Api::class)

package ro.adi.nota

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.material.icons.rounded.Settings

@Composable
fun App() {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val prefs = remember { context.getSharedPreferences("nota", Context.MODE_PRIVATE) }
    var folders by remember { mutableStateOf(prefs.getStringSet("folders", emptySet()).orEmpty().toSet()) }
    var refresh by remember { mutableIntStateOf(0) }
    var localTracks by remember { mutableStateOf(emptyList<Track>()) }
    var loading by remember { mutableStateOf(true) }

    // Navigare
    val settings = remember { Settings.get(context) }
    var tab by rememberSaveable { mutableIntStateOf(settings.startTab.ordinal) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var albumKey by rememberSaveable { mutableStateOf<String?>(null) }
    var artistName by rememberSaveable { mutableStateOf<String?>(null) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    var listId by rememberSaveable { mutableStateOf<Long?>(null) }
    var sort by rememberSaveable { mutableStateOf(SongSort.TITLE) }

    val userData = remember { UserData.get(context) }
    var addingTrack by remember { mutableStateOf<String?>(null) }
    var creatingList by remember { mutableStateOf(false) }

    val controller = rememberController()
    val now = rememberNowPlaying(controller)
    // Funcțiile de mai jos pot fi apelate din copii mai vechi ale ecranului; citesc serviciul în clipa atingerii.
    val liveController by rememberUpdatedState(controller)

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
        localTracks = withContext(Dispatchers.IO) { scanLibrary(context, folders) }
        loading = false
    }

    val source = settings.source
    val remote = rememberRemoteTracks(context, source != LibrarySource.LOCAL, refresh)
    val tracks = remember(localTracks, remote.tracks, source) {
        when (source) {
            LibrarySource.LOCAL -> localTracks
            LibrarySource.SERVER -> mergeTracks(remote.tracks)
            LibrarySource.COMBINED -> mergeTracks(localTracks + remote.tracks)
        }
    }
    val busy = (loading && source != LibrarySource.SERVER) || remote.syncing

    // Durata 0 înseamnă necunoscută (fișiere din folderele adăugate), deci acelea rămân.
    val shownTracks = remember(tracks, settings.hideShort) {
        if (settings.hideShort) tracks.filterNot { it.durationMs in 1 until 30_000 } else tracks
    }
    val albums = remember(shownTracks) { albumsOf(shownTracks) }
    val artists = remember(shownTracks) { artistsOf(shownTracks) }
    val found = remember(shownTracks, query) {
        if (query.isBlank()) shownTracks else shownTracks.filter {
            it.title.contains(query, true) || it.artist.contains(query, true) || it.album.contains(query, true)
        }
    }
    val foundAlbums = remember(found) { albumsOf(found) }
    val foundArtists = remember(found) { artistsOf(found) }
    val album = albums.find { it.key == albumKey }
    val artist = artists.find { it.name == artistName }
    val byUri = remember(tracks) { tracks.associateBy { it.uri } }
    val favoriteTracks = remember(tracks, userData.favorites) { tracks.filter { it.uri in userData.favorites } }
    val playlist = userData.playlists.find { it.id == listId }
    val openList: Pair<String, List<Track>>? = when {
        listId == FAVORITES_ID -> "Favorite" to favoriteTracks
        playlist != null -> playlist.name to playlist.uris.mapNotNull { byUri[it] }
        else -> null
    }

    // O atingere făcută înainte ca serviciul să se conecteze nu se pierde: pornește imediat ce e gata.
    var pendingPlay by remember { mutableStateOf<Pair<List<Track>, Int>?>(null) }
    fun play(list: List<Track>, start: Int) {
        val player = liveController
        Diag.log("UI: atingere pe melodie ${start + 1}/${list.size}, serviciu ${if (player == null) "NECONECTAT" else "conectat"}")
        if (player == null) {
            pendingPlay = list to start
            return
        }
        pendingPlay = null
        player.setMediaItems(list.map { it.toMediaItem() }, start, 0L)
        player.prepare()
        player.play()
    }

    // Pornește atingerea în așteptare oricând există un serviciu conectat, nu doar la momentul conectării.
    LaunchedEffect(controller, pendingPlay) {
        val waiting = pendingPlay
        if (controller != null && waiting != null) play(waiting.first, waiting.second)
    }

    fun queue(track: Track, next: Boolean) {
        val player = liveController ?: return
        if (player.mediaItemCount == 0) {
            play(listOf(track), 0)
            return
        }
        val at = if (next) player.currentMediaItemIndex + 1 else player.mediaItemCount
        player.addMediaItem(at, track.toMediaItem())
        val message = if (next) "Urmează: ${track.title}" else "Adăugată la coadă: ${track.title}"
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    val actions = SongActions(
        playNext = { queue(it, next = true) },
        enqueue = { queue(it, next = false) },
        addToPlaylist = { addingTrack = it.uri },
        toggleFavorite = { userData.toggleFavorite(it.uri) },
        isFavorite = { it.uri in userData.favorites },
    )

    fun playAll(list: List<Track>) {
        if (list.isEmpty()) return
        liveController?.shuffleModeEnabled = false
        play(list, 0)
    }

    fun shuffle(list: List<Track>) {
        if (list.isEmpty()) return
        liveController?.shuffleModeEnabled = true
        play(list, list.indices.random())
    }

    fun back() {
        when {
            listId != null -> listId = null
            albumKey != null -> albumKey = null
            artistName != null -> artistName = null
            else -> {
                searching = false
                query = ""
            }
        }
    }
    BackHandler(enabled = listId != null || albumKey != null || artistName != null || searching) { back() }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        if (settings.ambient) {
            // Pagina deschisă își alege imaginea; pe paginile principale se folosește coperta piesei curente.
            val glowUris = (openList?.second ?: album?.tracks ?: artist?.tracks)?.take(4)?.map { it.uri }
                ?: listOfNotNull(now.uri)
            AmbientGlow(glowUris, Modifier.align(Alignment.TopCenter))
        }
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                val detail = openList?.first ?: album?.title ?: artist?.name
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent,
                    ),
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
                            else -> BrandLogo()
                        }
                    },
                    actions = {
                        if (detail == null && !searching) {
                            IconButton(onClick = { searching = true }) { Icon(Icons.Rounded.Search, "Caută") }
                        }
                        IconButton(
                            onClick = {
                                focusManager.clearFocus()
                                showSettings = true
                            },
                        ) { Icon(Icons.Rounded.Settings, "Setări") }
                        OverflowMenu(
                            onAddFolder = { pickFolder.launch(null) },
                            onRescan = { refresh++ },
                            onDeleteList = playlist?.let {
                                {
                                    userData.deletePlaylist(it.id)
                                    listId = null
                                }
                            },
                        )
                    },
                )
            },
            bottomBar = {
                AnimatedVisibility(
                    visible = controller != null && now.uri != null,
                    enter = slideInVertically(tween(300)) { it } + fadeIn(tween(300)),
                    exit = slideOutVertically(tween(220)) { it } + fadeOut(tween(220)),
                ) {
                    if (controller != null) {
                        CoverTheme(now.uri) {
                            MiniPlayer(now, controller, settings.miniPlayer) {
                                focusManager.clearFocus()
                                showPlayer = true
                            }
                        }
                    }
                }
            },
        ) { padding ->
            // Pastila plutește peste listă; bara clasică își păstrează locul ei, sub listă.
            val floating = settings.miniPlayer == MiniPlayerStyle.PILL
            val direction = LocalLayoutDirection.current
            val area = if (floating) {
                Modifier.padding(
                    start = padding.calculateStartPadding(direction),
                    top = padding.calculateTopPadding(),
                    end = padding.calculateEndPadding(direction),
                )
            } else {
                Modifier.padding(padding)
            }
            val inset = if (floating) padding.calculateBottomPadding() else 0.dp
            CompositionLocalProvider(LocalBottomInset provides inset) {
                Column(area.fillMaxSize()) {
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    when {
                        !busy && tracks.isEmpty() && source == LibrarySource.SERVER -> EmptyServer {
                            showSettings = true
                        }
                        !busy && tracks.isEmpty() -> EmptyLibrary(
                            onAllow = { askPermission.launch(permission) },
                            onAddFolder = { pickFolder.launch(null) },
                        )
                        openList != null -> CollectionScreen(
                            openList.first, "Listă", openList.second, now.uri, ::play, ::playAll, ::shuffle, actions,
                            onRemove = playlist?.let { p -> { track: Track -> userData.removeFromPlaylist(p.id, track.uri) } },
                        )
                        album != null -> CollectionScreen(
                            album.title, album.artist, album.tracks, now.uri, ::play, ::playAll, ::shuffle, actions,
                        )
                        artist != null -> CollectionScreen(
                            artist.name, "Artist", artist.tracks, now.uri, ::play, ::playAll, ::shuffle, actions,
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
                            actions = actions,
                            sort = sort,
                            onSort = { sort = it },
                            favoriteCount = favoriteTracks.size,
                            playlists = userData.playlists,
                            onList = { listId = it },
                            onNewList = { creatingList = true },
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showSettings,
            enter = slideInHorizontally(tween(280)) { it / 3 } + fadeIn(tween(280)),
            exit = slideOutHorizontally(tween(220)) { it / 3 } + fadeOut(tween(220)),
        ) {
            SettingsScreen(settings) { showSettings = false }
        }

        AnimatedVisibility(
            visible = showPlayer && controller != null && now.uri != null,
            enter = slideInVertically(tween(320)) { it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(260)) { it } + fadeOut(tween(200)),
        ) {
            if (controller != null) {
                CoverTheme(now.uri) {
                    NowPlayingScreen(
                        now = now,
                        player = controller,
                        favorite = now.uri in userData.favorites,
                        onFavorite = { now.uri?.let(userData::toggleFavorite) },
                        onAddToPlaylist = { addingTrack = now.uri },
                        onClose = { showPlayer = false },
                        onOpenArtist = {
                            listId = null; albumKey = null; searching = false
                            artistName = now.artist.ifBlank { null }
                            showPlayer = false
                        },
                        onOpenAlbum = {
                            byUri[now.uri]?.albumKey?.let {
                                listId = null; artistName = null; searching = false
                                albumKey = it
                                showPlayer = false
                            }
                        },
                    )
                }
            }
        }
    }

    addingTrack?.let { uri ->
        PlaylistDialog(
            title = "Adaugă în listă",
            playlists = userData.playlists,
            onPick = {
                userData.addToPlaylist(it.id, uri)
                addingTrack = null
                Toast.makeText(context, "Adăugată în ${it.name}", Toast.LENGTH_SHORT).show()
            },
            onCreate = {
                userData.createPlaylist(it, listOf(uri))
                addingTrack = null
            },
            onDismiss = { addingTrack = null },
        )
    }
    if (creatingList) {
        PlaylistDialog(
            title = "Listă nouă",
            playlists = emptyList(),
            onPick = {},
            onCreate = {
                userData.createPlaylist(it, emptyList())
                creatingList = false
            },
            onDismiss = { creatingList = false },
        )
    }
}

@Composable
private fun PlaylistDialog(
    title: String,
    playlists: List<Playlist>,
    onPick: (Playlist) -> Unit,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                playlists.forEach { playlist ->
                    TextButton(onClick = { onPick(playlist) }, modifier = Modifier.fillMaxWidth()) {
                        Text(playlist.name)
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Numele listei noi") },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onCreate(name) }, enabled = name.isNotBlank()) { Text("Creează") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Renunță") } },
    )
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
private fun OverflowMenu(
    onAddFolder: () -> Unit,
    onRescan: () -> Unit,
    onDeleteList: (() -> Unit)?,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, "Meniu") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (onDeleteList != null) {
                DropdownMenuItem(
                    text = { Text("Șterge lista") },
                    onClick = {
                        open = false
                        onDeleteList()
                    },
                )
            }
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
private fun EmptyServer(onSettings: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Nicio melodie de pe server", textAlign = TextAlign.Center)
        Button(onClick = onSettings, modifier = Modifier.padding(top = 16.dp)) { Text("Configurează serverul") }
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


@Composable
private fun BrandLogo() {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Image(
            painterResource(R.drawable.logo_musmix), "Musmix player",
            Modifier.height(28.dp), contentScale = ContentScale.Fit, alignment = Alignment.CenterStart,
        )
        Image(
            painterResource(R.drawable.logo_player), null,
            Modifier.height(6.dp), contentScale = ContentScale.Fit, alignment = Alignment.CenterStart,
            colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onSurfaceVariant),
        )
    }
}
