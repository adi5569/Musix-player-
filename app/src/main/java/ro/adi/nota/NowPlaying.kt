package ro.adi.nota

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import androidx.media3.common.MediaItem
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.media3.common.Player
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.fillMaxHeight

/** Ecranul de redare, cu coada afișabilă peste copertă. */
@Composable
fun NowPlayingScreen(
    now: NowPlayingState,
    player: Player,
    favorite: Boolean,
    onFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onClose: () -> Unit,
) {
    var showQueue by rememberSaveable { mutableStateOf(false) }
    BackHandler { if (showQueue) showQueue = false else onClose() }
    val context = LocalContext.current
    val style = remember { Settings.get(context) }.playerStyle
    val centered = style != PlayerStyle.CLASSIC

    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
        if (remember { Settings.get(context) }.lava) LavaBackground(now.playing)
        if (style == PlayerStyle.IMMERSIVE) {
            // Coperta estompată ocupă tot fundalul, sub o umbră care păstrează textul lizibil.
            Artwork(
                now.uri,
                Modifier.fillMaxSize().blur(48.dp).alpha(0.5f),
                sizePx = 256,
                shape = RectangleShape,
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)))
                )
            )
        }
        Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "Închide") }
                TransmitButton()
                Text(
                    if (showQueue) "Coada de redare" else "Se redă",
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                IconToggleButton(checked = showQueue, onCheckedChange = { showQueue = it }) {
                    Icon(Icons.AutoMirrored.Rounded.QueueMusic, "Coada de redare")
                }
                PlayerMenu(onAddToPlaylist)
            }
            val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
            when {
                showQueue -> {
                    QueueList(now, player, Modifier.weight(1f).fillMaxWidth())
                    Controls(now, player)
                }
                landscape -> Row(Modifier.weight(1f).fillMaxWidth()) {
                    // În peisaj: coperta în stânga, titlul și comenzile în dreapta.
                    BoxWithConstraints(
                        Modifier.weight(1f).fillMaxHeight().padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) { PlayerCover(now, style, min(maxWidth, maxHeight)) }
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                        PlayerTitles(now, centered, favorite, onFavorite)
                        Controls(now, player)
                    }
                }
                else -> {
                    BoxWithConstraints(
                        Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) { PlayerCover(now, style, min(maxWidth, maxHeight)) }
                    PlayerTitles(now, centered, favorite, onFavorite)
                    Controls(now, player)
                }
            }
        }
        }
    }
}

@Composable
private fun PlayerCover(now: NowPlayingState, style: PlayerStyle, side: Dp) {
    // Coperta se micșorează ușor pe pauză și se schimbă lin între piese.
    val coverScale by animateFloatAsState(
        if (now.playing) 1f else 0.88f,
        animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow),
        label = "cover-scale",
    )
    if (style == PlayerStyle.VINYL) {
        VinylDisc(now, side)
    } else {
        Crossfade(targetState = now.uri, animationSpec = tween(350), label = "cover") { uri ->
            Artwork(
                uri,
                Modifier.size(side).graphicsLayer {
                    scaleX = coverScale
                    scaleY = coverScale
                }.then(if (style == PlayerStyle.IMMERSIVE) Modifier.shadow(24.dp, MaterialTheme.shapes.extraLarge) else Modifier),
                sizePx = 1024,
                shape = MaterialTheme.shapes.extraLarge,
            )
        }
    }
}

@Composable
private fun PlayerTitles(now: NowPlayingState, centered: Boolean, favorite: Boolean, onFavorite: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (centered) Spacer(Modifier.size(48.dp)) // echilibrează butonul de favorită
        Column(
            Modifier.weight(1f),
            horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        ) {
            Text(
                now.title,
                style = MaterialTheme.typography.headlineSmall,
                textAlign = if (centered) TextAlign.Center else TextAlign.Start,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOf(now.artist, now.album).filter { it.isNotBlank() }.joinToString(" • "),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = if (centered) TextAlign.Center else TextAlign.Start,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val pop = remember { Animatable(1f) }
        LaunchedEffect(favorite) {
            if (favorite) {
                pop.snapTo(0.5f)
                pop.animateTo(1f, spring(Spring.DampingRatioHighBouncy, Spring.StiffnessMedium))
            }
        }
        IconToggleButton(checked = favorite, onCheckedChange = { onFavorite() }) {
            Icon(
                if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                "Favorită",
                Modifier.graphicsLayer {
                    scaleX = pop.value
                    scaleY = pop.value
                },
            )
        }
    }
}

/** Disc de vinil care se rotește cât timp se redă; coperta e eticheta din mijloc. */
@Composable
private fun VinylDisc(now: NowPlayingState, side: Dp) {
    val angle = remember { Animatable(0f) }
    LaunchedEffect(now.playing) {
        if (now.playing) {
            while (true) angle.animateTo(angle.value + 360f, tween(10_000, easing = LinearEasing))
        }
    }
    val vinyl = Color(0xFF141414)
    Box(
        Modifier.size(side)
            .graphicsLayer { rotationZ = angle.value }
            .clip(CircleShape)
            .background(vinyl)
            .drawBehind {
                val radius = size.minDimension / 2f
                var ring = radius * 0.5f
                while (ring < radius) {
                    drawCircle(Color.White.copy(alpha = 0.06f), radius = ring, style = Stroke(width = 1.5f))
                    ring += radius * 0.035f
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(targetState = now.uri, animationSpec = tween(350), label = "vinyl-label") { uri ->
            Artwork(uri, Modifier.size(side * 0.4f), sizePx = 512, shape = CircleShape)
        }
        Box(Modifier.size(side * 0.05f).clip(CircleShape).background(vinyl))
    }
}

@Composable
private fun PlayerMenu(onAddToPlaylist: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, "Opțiuni de redare") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Adaugă în listă") },
                onClick = {
                    open = false
                    onAddToPlaylist()
                },
            )
            HorizontalDivider()
            listOf(15, 30, 45, 60).forEach { minutes ->
                DropdownMenuItem(
                    text = { Text("Oprire în $minutes min") },
                    onClick = {
                        open = false
                        SleepTimer.start(minutes)
                    },
                )
            }
            if (SleepTimer.endsAt > 0) {
                DropdownMenuItem(
                    text = { Text("Anulează temporizatorul") },
                    onClick = {
                        open = false
                        SleepTimer.cancel()
                    },
                )
            }
        }
    }
}

private data class QueueEntry(val key: String, val item: MediaItem)

@Composable
private fun QueueList(now: NowPlayingState, player: Player, modifier: Modifier) {
    val entries = remember(now.queueVersion) {
        val copies = HashMap<String, Int>()
        List(player.mediaItemCount) { player.getMediaItemAt(it) }.map { item ->
            val copy = (copies[item.mediaId] ?: 0) + 1
            copies[item.mediaId] = copy
            QueueEntry("$copy#${item.mediaId}", item)
        }
    }
    // Ordinea afișată; player-ul este mutat o singură dată, când se termină tragerea.
    val order = remember(entries) { entries.toMutableStateList() }
    var draggedKey by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    val rowHeight = with(LocalDensity.current) { 72.dp.toPx() }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (now.index - 2).coerceAtLeast(0))

    LazyColumn(modifier, state = listState) {
        itemsIndexed(order, key = { _, entry -> entry.key }) { i, entry ->
            val current = entries.indexOf(entry) == now.index
            val dragged = draggedKey == entry.key
            val title = entry.item.mediaMetadata.title?.toString().orEmpty()
            ListItem(
                headlineContent = {
                    Text(
                        title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (current) MaterialTheme.colorScheme.primary else Color.Unspecified,
                    )
                },
                supportingContent = { Text(entry.item.mediaMetadata.artist?.toString().orEmpty(), maxLines = 1) },
                leadingContent = { Artwork(entry.item.mediaId, Modifier.size(44.dp)) },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (current) Icon(Icons.Rounded.GraphicEq, "Se redă acum")
                        IconButton(onClick = { player.removeMediaItem(i) }) {
                            Icon(Icons.Rounded.Close, "Scoate: $title")
                        }
                        Box(
                            Modifier.size(48.dp).pointerInput(entry.key, entries) {
                                detectDragGestures(
                                    onDragStart = {
                                        draggedKey = entry.key
                                        offset = 0f
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        offset += amount.y
                                        var at = order.indexOf(entry)
                                        while (offset > rowHeight / 2 && at < order.lastIndex) {
                                            order.add(at + 1, order.removeAt(at))
                                            at++
                                            offset -= rowHeight
                                        }
                                        while (offset < -rowHeight / 2 && at > 0) {
                                            order.add(at - 1, order.removeAt(at))
                                            at--
                                            offset += rowHeight
                                        }
                                    },
                                    onDragEnd = {
                                        val from = entries.indexOf(entry)
                                        val to = order.indexOf(entry)
                                        draggedKey = null
                                        offset = 0f
                                        if (from != to) player.moveMediaItem(from, to)
                                    },
                                    onDragCancel = {
                                        draggedKey = null
                                        offset = 0f
                                    },
                                )
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.DragHandle, "Mută: $title")
                        }
                    }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier
                    .zIndex(if (dragged) 1f else 0f)
                    .graphicsLayer { translationY = if (draggedKey == entry.key) offset else 0f }
                    .clickable {
                        player.seekToDefaultPosition(i)
                        player.play()
                    },
            )
        }
    }
}

@Composable
private fun Controls(now: NowPlayingState, player: Player) {
    val position = rememberPosition(player)
    var drag by remember(now.uri) { mutableStateOf<Float?>(null) }
    val max = now.duration.coerceAtLeast(1).toFloat()
    val shown = (drag ?: position.value.toFloat()).coerceIn(0f, max)

    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
        // Se redesenează odată cu poziția, deci minutele rămase sunt la zi.
        if (SleepTimer.endsAt > 0) {
            Text(
                "Oprire automată în ${SleepTimer.minutesLeft()} min",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
        SeekBar(
            style = Settings.get(LocalContext.current).seekBar,
            value = shown,
            max = max,
            playing = now.playing,
            enabled = now.duration > 0,
            onChange = { drag = it },
            onFinished = {
                drag?.let { player.seekTo(it.toLong()) }
                drag = null
            },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatTime(shown.toLong()), style = MaterialTheme.typography.labelMedium)
            Text(formatTime(now.duration), style = MaterialTheme.typography.labelMedium)
        }
        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconToggleButton(checked = now.shuffle, onCheckedChange = { player.shuffleModeEnabled = it }) {
                Icon(Icons.Rounded.Shuffle, "Amestecare")
            }
            IconButton(onClick = { player.seekToPrevious() }) {
                Icon(Icons.Rounded.SkipPrevious, "Anterioara", Modifier.size(36.dp))
            }
            FilledIconButton(onClick = { togglePlayback(player) }, modifier = Modifier.size(72.dp)) {
                PlayPauseIcon(now.playing, Modifier.size(36.dp))
            }
            IconButton(onClick = { player.seekToNext() }) {
                Icon(Icons.Rounded.SkipNext, "Următoarea", Modifier.size(36.dp))
            }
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
