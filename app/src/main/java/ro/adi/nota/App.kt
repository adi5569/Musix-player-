@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package ro.adi.nota

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

data class Playback(
    val uri: String? = null,
    val title: String = "",
    val artist: String = "",
    val playing: Boolean = false,
    val position: Long = 0,
    val duration: Long = 0,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
)

@Composable
fun App() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("nota", Context.MODE_PRIVATE) }
    var folders by remember { mutableStateOf(prefs.getStringSet("folders", emptySet()).orEmpty().toSet()) }
    var refresh by remember { mutableIntStateOf(0) }
    var tracks by remember { mutableStateOf(emptyList<Track>()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var showPlayer by remember { mutableStateOf(false) }
    val controller = rememberController()
    val now = rememberPlayback(controller)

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

    LaunchedEffect(Unit) { askPermission.launch(permission) }
    LaunchedEffect(folders, refresh) {
        loading = true
        tracks = withContext(Dispatchers.IO) { scanLibrary(context, folders) }
        loading = false
    }

    val visible = remember(tracks, query) {
        tracks.filter { it.title.contains(query, true) || it.artist.contains(query, true) }
    }

    fun play(start: Int) {
        val player = controller ?: return
        player.setMediaItems(visible.map { it.toMediaItem() }, start, 0L)
        player.prepare()
        player.play()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Musix player") },
                actions = {
                    IconButton(onClick = { refresh++ }) { Icon(Icons.Rounded.Refresh, "Rescanează") }
                    IconButton(onClick = { pickFolder.launch(null) }) {
                        Icon(Icons.Rounded.CreateNewFolder, "Adaugă folder")
                    }
                },
            )
        },
        floatingActionButton = {
            if (visible.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = {
                        controller?.shuffleModeEnabled = true
                        play(visible.indices.random())
                    },
                    icon = { Icon(Icons.Rounded.Shuffle, null) },
                    text = { Text("Amestecă tot") },
                )
            }
        },
        bottomBar = {
            if (controller != null && now.uri != null) {
                MiniPlayer(now, controller) { showPlayer = true }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Caută melodie sau artist") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                singleLine = true,
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (!loading && tracks.isEmpty()) {
                Text(
                    "Nicio melodie găsită. Permite accesul la muzică sau adaugă un folder (sus, dreapta).",
                    Modifier.padding(24.dp),
                )
            }
            LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                itemsIndexed(visible, key = { _, t -> t.uri }) { i, track ->
                    val selected = track.uri == now.uri
                    ListItem(
                        headlineContent = {
                            Text(
                                track.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = if (selected) MaterialTheme.colorScheme.primary else Color.Unspecified,
                            )
                        },
                        supportingContent = {
                            Text(
                                track.artist.ifBlank { track.fileName.substringAfterLast('.').uppercase() },
                                maxLines = 1,
                            )
                        },
                        leadingContent = { Icon(Icons.Rounded.MusicNote, null) },
                        modifier = Modifier.clickable { play(i) },
                    )
                }
            }
        }
    }

    if (showPlayer && controller != null) {
        ModalBottomSheet(
            onDismissRequest = { showPlayer = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            NowPlaying(now, controller)
        }
    }
}

@Composable
private fun rememberController(): MediaController? {
    val context = LocalContext.current
    var controller by remember { mutableStateOf<MediaController?>(null) }
    DisposableEffect(context) {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener(
            { if (!future.isCancelled) controller = runCatching { future.get() }.getOrNull() },
            ContextCompat.getMainExecutor(context),
        )
        onDispose {
            controller = null
            MediaController.releaseFuture(future)
        }
    }
    return controller
}

@Composable
private fun rememberPlayback(player: MediaController?): Playback {
    var state by remember { mutableStateOf(Playback()) }
    LaunchedEffect(player) {
        while (player != null) {
            val item = player.currentMediaItem
            state = Playback(
                uri = item?.mediaId,
                title = item?.mediaMetadata?.title?.toString().orEmpty(),
                artist = item?.mediaMetadata?.artist?.toString().orEmpty(),
                playing = player.playWhenReady && player.playbackState == Player.STATE_READY,
                position = player.currentPosition.coerceAtLeast(0),
                duration = player.duration.coerceAtLeast(0),
                shuffle = player.shuffleModeEnabled,
                repeat = player.repeatMode,
            )
            delay(300)
        }
    }
    return state
}

private fun toggle(player: Player) {
    if (player.playWhenReady && player.playbackState == Player.STATE_READY) {
        player.pause()
    } else {
        if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
        player.prepare()
        player.play()
    }
}

@Composable
private fun MiniPlayer(now: Playback, player: Player, onOpen: () -> Unit) {
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Column(Modifier.navigationBarsPadding()) {
            LinearProgressIndicator(
                progress = { if (now.duration > 0) now.position.toFloat() / now.duration else 0f },
                modifier = Modifier.fillMaxWidth(),
            )
            ListItem(
                headlineContent = { Text(now.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = { Text(now.artist, maxLines = 1) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                trailingContent = {
                    Row {
                        IconButton(onClick = { toggle(player) }) {
                            Icon(if (now.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Redare/pauză")
                        }
                        IconButton(onClick = { player.seekToNext() }) {
                            Icon(Icons.Rounded.SkipNext, "Următoarea")
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun NowPlaying(now: Playback, player: Player) {
    val context = LocalContext.current
    val art by produceState<ImageBitmap?>(null, now.uri) {
        value = withContext(Dispatchers.IO) { loadArt(context, now.uri) }
    }
    var drag by remember(now.uri) { mutableStateOf<Float?>(null) }
    val max = now.duration.coerceAtLeast(1).toFloat()

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth().aspectRatio(1f),
        ) {
            val bitmap = art
            if (bitmap != null) {
                Image(bitmap, "Copertă", contentScale = ContentScale.Crop)
            } else {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.MusicNote, null, Modifier.size(96.dp))
                }
            }
        }
        Text(now.title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(now.artist, style = MaterialTheme.typography.bodyLarge)
        Slider(
            value = (drag ?: now.position.toFloat()).coerceIn(0f, max),
            onValueChange = { drag = it },
            onValueChangeFinished = {
                drag?.let { player.seekTo(it.toLong()) }
                drag = null
            },
            valueRange = 0f..max,
            enabled = now.duration > 0,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(time(drag?.toLong() ?: now.position))
            Text(time(now.duration))
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconToggleButton(checked = now.shuffle, onCheckedChange = { player.shuffleModeEnabled = it }) {
                Icon(Icons.Rounded.Shuffle, "Amestecare")
            }
            IconButton(onClick = { player.seekToPrevious() }) { Icon(Icons.Rounded.SkipPrevious, "Anterioara") }
            FilledIconButton(onClick = { toggle(player) }, modifier = Modifier.size(72.dp)) {
                Icon(
                    if (now.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    "Redare/pauză",
                    Modifier.size(36.dp),
                )
            }
            IconButton(onClick = { player.seekToNext() }) { Icon(Icons.Rounded.SkipNext, "Următoarea") }
            IconToggleButton(
                checked = now.repeat != Player.REPEAT_MODE_OFF,
                onCheckedChange = {
                    player.repeatMode = when (now.repeat) {
                        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                        else -> Player.REPEAT_MODE_OFF
                    }
                },
            ) {
                Icon(
                    if (now.repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    "Repetare",
                )
            }
        }
    }
}

private fun time(ms: Long): String = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

private fun loadArt(context: Context, uri: String?): ImageBitmap? = uri?.let {
    runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, Uri.parse(it))
            retriever.embeddedPicture?.let { bytes ->
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }
        } finally {
            retriever.release()
        }
    }.getOrNull()
}
