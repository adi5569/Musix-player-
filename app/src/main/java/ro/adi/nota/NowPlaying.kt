package ro.adi.nota

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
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
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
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

/**
 * Ecranul de redare. În portret, coada e un panou tras de jos în sus: închis arată doar un mâner,
 * iar deschis ia locul comenzilor, lăsând sus doar o bară mică cu melodia curentă.
 */
@Composable
fun NowPlayingScreen(
    now: NowPlayingState,
    player: Player,
    favorite: Boolean,
    onFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onClose: () -> Unit,
    onOpenArtist: () -> Unit = {},
    onOpenAlbum: () -> Unit = {},
) {
    var showQueue by rememberSaveable { mutableStateOf(false) } // doar în peisaj
    var showFormat by rememberSaveable { mutableStateOf(false) }
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val style = remember { Settings.get(context) }.playerStyle
    val centered = style != PlayerStyle.CLASSIC
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    // 0 = coada închisă, 1 = deschisă. Se schimbă direct la tragere și animat la eliberare.
    val scope = rememberCoroutineScope()
    var sheet by rememberSaveable { mutableFloatStateOf(0f) }
    var settling by remember { mutableStateOf<Job?>(null) }
    fun settle(target: Float) {
        settling?.cancel()
        settling = scope.launch {
            animate(sheet, target, animationSpec = spring(dampingRatio = 0.85f, stiffness = 380f)) { v, _ -> sheet = v }
        }
    }
    BackHandler {
        when {
            landscape && showQueue -> showQueue = false
            !landscape && sheet > 0.02f -> settle(0f)
            else -> onClose()
        }
    }

    Surface(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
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
        if (landscape) {
            Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
                PlayerTopBar(
                    title = if (showQueue) "Coada de redare" else "Se redă",
                    queueOpen = showQueue,
                    onQueue = { showQueue = it },
                    onClose = onClose,
                    onAddToPlaylist = onAddToPlaylist,
                    onFormat = { showFormat = true },
                    lyricsOn = showLyrics,
                    onLyrics = { showLyrics = !showLyrics },
                )
                if (showQueue) {
                    QueueList(now, player, Modifier.weight(1f).fillMaxWidth())
                    Controls(now, player)
                } else Row(Modifier.weight(1f).fillMaxWidth()) {
                    // În peisaj: coperta în stânga, titlul și comenzile în dreapta.
                    if (showLyrics) LyricsPanel(now, player, Modifier.weight(1f).fillMaxHeight()) { showLyrics = false }
                    else BoxWithConstraints(
                        Modifier.weight(1f).fillMaxHeight().padding(16.dp).clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null,
                        ) { showLyrics = true },
                        contentAlignment = Alignment.Center,
                    ) { PlayerCover(now, style, min(maxWidth, maxHeight)) }
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                        PlayerTitles(now, centered, favorite, onFavorite, onOpenArtist, onOpenAlbum)
                        Controls(now, player)
                    }
                }
            }
        } else {
            val density = LocalDensity.current
            val peek = 60.dp
            val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val statusInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            val collapsedY = maxHeight - peek - navInset
            val expandedY = statusInset + 76.dp
            val collapsedPx = with(density) { collapsedY.toPx() }
            val expandedPx = with(density) { expandedY.toPx() }
            val travel = (collapsedPx - expandedPx).coerceAtLeast(1f)

            // Panoul se trage și din interior: sus în listă, tragerea în jos îl închide.
            val connection = remember(travel) {
                object : NestedScrollConnection {
                    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                        if (available.y < 0f && sheet < 1f) {
                            settling?.cancel()
                            sheet = (sheet - available.y / travel).coerceIn(0f, 1f)
                            return Offset(0f, available.y)
                        }
                        return Offset.Zero
                    }

                    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                        if (available.y > 0f && sheet > 0f) {
                            settling?.cancel()
                            sheet = (sheet - available.y / travel).coerceIn(0f, 1f)
                            return Offset(0f, available.y)
                        }
                        return Offset.Zero
                    }

                    override suspend fun onPreFling(available: Velocity): Velocity {
                        if (sheet > 0.001f && sheet < 0.999f) {
                            settle(if (available.y < -300f) 1f else if (available.y > 300f) 0f else if (sheet > 0.5f) 1f else 0f)
                            return available
                        }
                        return Velocity.Zero
                    }
                }
            }

            if (sheet < 0.98f) {
                Column(
                    Modifier.statusBarsPadding().navigationBarsPadding().padding(bottom = peek).graphicsLayer {
                        alpha = (1f - sheet * 1.6f).coerceIn(0f, 1f)
                        translationY = -sheet * 48.dp.toPx()
                    }
                ) {
                    PlayerTopBar(
                        title = "Se redă",
                        queueOpen = sheet > 0.5f,
                        onQueue = { settle(if (it) 1f else 0f) },
                        onClose = onClose,
                        onAddToPlaylist = onAddToPlaylist,
                        onFormat = { showFormat = true },
                        lyricsOn = showLyrics,
                        onLyrics = { showLyrics = !showLyrics },
                        queueButton = false,
                    )
                    if (showLyrics) LyricsPanel(now, player, Modifier.weight(1f).fillMaxWidth()) { showLyrics = false }
                    else BoxWithConstraints(
                        Modifier.weight(1f).fillMaxWidth().padding(24.dp).clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null,
                        ) { showLyrics = true },
                        contentAlignment = Alignment.Center,
                    ) { PlayerCover(now, style, min(maxWidth, maxHeight)) }
                    PlayerTitles(now, centered, favorite, onFavorite, onOpenArtist, onOpenAlbum)
                    Controls(now, player)
                }
            }
            if (sheet > 0.02f) {
                QueueHeader(
                    now, player,
                    Modifier.statusBarsPadding().height(76.dp).graphicsLayer {
                        alpha = ((sheet - 0.3f) / 0.7f).coerceIn(0f, 1f)
                    },
                    onCollapse = { settle(0f) },
                )
            }
            Surface(
                Modifier
                    .fillMaxWidth()
                    .height(maxHeight - expandedY)
                    .offset { IntOffset(0, (collapsedPx + (expandedPx - collapsedPx) * sheet).roundToInt()) }
                    .nestedScroll(connection),
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                // Panoul face parte din fundal: fără culoare proprie, doar textul și piesele rămân.
                color = Color.Transparent,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
            ) {
                Column {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .height(peek)
                            .draggable(
                                orientation = Orientation.Vertical,
                                state = rememberDraggableState { delta ->
                                    settling?.cancel()
                                    sheet = (sheet - delta / travel).coerceIn(0f, 1f)
                                },
                                onDragStopped = { velocity ->
                                    settle(if (velocity < -500f) 1f else if (velocity > 500f) 0f else if (sheet > 0.5f) 1f else 0f)
                                },
                            )
                            .clickable { settle(if (sheet > 0.5f) 0f else 1f) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.padding(top = 10.dp).size(width = 36.dp, height = 4.dp)
                                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(2.dp))
                        )
                        Row(
                            Modifier.fillMaxWidth().weight(1f).padding(horizontal = 20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Coada de redare", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            Text(
                                "${player.mediaItemCount} piese",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    QueueList(now, player, Modifier.weight(1f).fillMaxWidth().navigationBarsPadding())
                }
            }
        }
        }
    }
    if (showFormat) AudioFormatDialog(now.uri, now.title, now.duration) { showFormat = false }
}

@Composable
private fun PlayerTopBar(
    title: String,
    queueOpen: Boolean,
    onQueue: (Boolean) -> Unit,
    onClose: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onFormat: () -> Unit,
    lyricsOn: Boolean = false,
    onLyrics: () -> Unit = {},
    queueButton: Boolean = true,
) {
    Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "Închide") }
        // În portret coada se deschide din panoul de jos, deci butonul ei dispare, iar Transmite ia locul lui.
        if (queueButton) TransmitButton() else Spacer(Modifier.width(48.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        if (queueButton) {
            IconToggleButton(checked = queueOpen, onCheckedChange = onQueue) {
                Icon(Icons.AutoMirrored.Rounded.QueueMusic, "Coada de redare")
            }
        } else TransmitButton()
        PlayerMenu(onAddToPlaylist, onFormat, lyricsOn, onLyrics)
    }
}

/** Bara mică din care se vede melodia curentă cât timp coada e deschisă. */
@Composable
private fun QueueHeader(now: NowPlayingState, player: Player, modifier: Modifier, onCollapse: () -> Unit) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Artwork(now.uri, Modifier.size(52.dp))
        Column(Modifier.weight(1f)) {
            Text(now.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                now.artist,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = { if (now.playing) player.pause() else player.play() }) {
            Icon(if (now.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (now.playing) "Pauză" else "Redă")
        }
        IconButton(onClick = onCollapse) { Icon(Icons.Rounded.KeyboardArrowDown, "Închide coada") }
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlayerTitles(
    now: NowPlayingState,
    centered: Boolean,
    favorite: Boolean,
    onFavorite: () -> Unit,
    onOpenArtist: () -> Unit,
    onOpenAlbum: () -> Unit,
) {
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
            var showArtist by remember { mutableStateOf(false) }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = if (centered) Arrangement.Center else Arrangement.Start,
            ) {
                if (now.artist.isNotBlank()) {
                    Text(
                        now.artist,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).clip(RoundedCornerShape(6.dp))
                            .combinedClickable(onClick = { showArtist = true }, onLongClick = onOpenArtist),
                    )
                }
                if (now.album.isNotBlank()) {
                    Text(
                        (if (now.artist.isNotBlank()) " • " else "") + now.album,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).clip(RoundedCornerShape(6.dp))
                            .combinedClickable(onClick = {}, onLongClick = onOpenAlbum),
                    )
                }
            }
            if (showArtist) ArtistInfoSheet(now.artist) { showArtist = false }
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
private fun PlayerMenu(onAddToPlaylist: () -> Unit, onFormat: () -> Unit, lyricsOn: Boolean, onLyrics: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, "Opțiuni de redare") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(if (lyricsOn) "Ascunde versurile" else "Versuri") },
                onClick = {
                    open = false
                    onLyrics()
                },
            )
            DropdownMenuItem(
                text = { Text("Adaugă în listă") },
                onClick = {
                    open = false
                    onAddToPlaylist()
                },
            )
            DropdownMenuItem(
                text = { Text("Detalii format audio") },
                onClick = {
                    open = false
                    onFormat()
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
