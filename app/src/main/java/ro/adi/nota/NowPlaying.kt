package ro.adi.nota

import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.Slider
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

/** Ecranul de redare, cu coada afișabilă peste copertă. */
@Composable
fun NowPlayingScreen(now: NowPlayingState, player: Player, onClose: () -> Unit) {
    var showQueue by rememberSaveable { mutableStateOf(false) }
    BackHandler { if (showQueue) showQueue = false else onClose() }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "Închide") }
                Text(
                    if (showQueue) "Coada de redare" else "Se redă",
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                IconToggleButton(checked = showQueue, onCheckedChange = { showQueue = it }) {
                    Icon(Icons.AutoMirrored.Rounded.QueueMusic, "Coada de redare")
                }
            }
            if (showQueue) {
                QueueList(now, player, Modifier.weight(1f).fillMaxWidth())
            } else {
                BoxWithConstraints(
                    Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Artwork(
                        now.uri,
                        Modifier.size(min(maxWidth, maxHeight)),
                        sizePx = 1024,
                        shape = MaterialTheme.shapes.extraLarge,
                    )
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                    Text(
                        now.title,
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        listOf(now.artist, now.album).filter { it.isNotBlank() }.joinToString(" • "),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Controls(now, player)
        }
    }
}

@Composable
private fun QueueList(now: NowPlayingState, player: Player, modifier: Modifier) {
    val items = remember(now.queueVersion) { List(player.mediaItemCount) { player.getMediaItemAt(it) } }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (now.index - 2).coerceAtLeast(0))
    LazyColumn(modifier, state = listState) {
        items(items.size) { i ->
            val item = items[i]
            val current = i == now.index
            ListItem(
                headlineContent = {
                    Text(
                        item.mediaMetadata.title?.toString().orEmpty(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (current) MaterialTheme.colorScheme.primary else Color.Unspecified,
                    )
                },
                supportingContent = { Text(item.mediaMetadata.artist?.toString().orEmpty(), maxLines = 1) },
                leadingContent = { Artwork(item.mediaId, Modifier.size(44.dp)) },
                trailingContent = { if (current) Icon(Icons.Rounded.GraphicEq, "Se redă acum") },
                modifier = Modifier.clickable {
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
        Slider(
            value = shown,
            onValueChange = { drag = it },
            onValueChangeFinished = {
                drag?.let { player.seekTo(it.toLong()) }
                drag = null
            },
            valueRange = 0f..max,
            enabled = now.duration > 0,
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
                Icon(
                    if (now.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    "Redare/pauză",
                    Modifier.size(36.dp),
                )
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
