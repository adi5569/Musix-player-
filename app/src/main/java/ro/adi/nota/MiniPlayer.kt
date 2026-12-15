@file:OptIn(ExperimentalMaterial3Api::class)

package ro.adi.nota

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue

/** Cât spațiu lasă listele liber jos, ca ultimul rând să treacă de pastila plutitoare. */
val LocalBottomInset = compositionLocalOf { 0.dp }

@Composable
fun MiniPlayer(now: NowPlayingState, player: Player, style: MiniPlayerStyle, onOpen: () -> Unit) {
    when (style) {
        MiniPlayerStyle.PILL -> PillMiniPlayer(now, player, onOpen)
        MiniPlayerStyle.BAR -> BarMiniPlayer(now, player, onOpen)
    }
}

/** Capsulă plutitoare; progresul este inelul din jurul butonului de redare. */
@Composable
private fun PillMiniPlayer(now: NowPlayingState, player: Player, onOpen: () -> Unit) {
    val position = rememberPosition(player)
    val progress by animateFloatAsState(
        progressOf(position.value, now.duration),
        animationSpec = tween(900, easing = LinearEasing),
        label = "progress",
    )
    Surface(
        onClick = onOpen,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        shadowElevation = 6.dp,
        modifier = Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth(),
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(now.uri, Modifier.size(48.dp), shape = CircleShape)
            Titles(now)
            Box(contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.size(48.dp),
                    strokeWidth = 3.dp,
                    trackColor = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.15f),
                )
                PlayButton(now, player)
            }
            NextButton(player)
        }
    }
}

@Composable
private fun BarMiniPlayer(now: NowPlayingState, player: Player, onOpen: () -> Unit) {
    val position = rememberPosition(player)
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
    ) {
        Column(Modifier.navigationBarsPadding()) {
            LinearProgressIndicator(
                progress = { progressOf(position.value, now.duration) },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                drawStopIndicator = {},
            )
            Row(
                Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(now.uri, Modifier.size(48.dp))
                Titles(now)
                PlayButton(now, player)
                NextButton(player)
            }
        }
    }
}

private fun progressOf(position: Long, duration: Long): Float =
    if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f

@Composable
private fun RowScope.Titles(now: NowPlayingState) {
    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
        Text(now.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(now.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Pictograma de redare/pauză, cu tranziție lină între cele două stări. */
@Composable
fun PlayPauseIcon(playing: Boolean, modifier: Modifier = Modifier) {
    Crossfade(targetState = playing, animationSpec = tween(180), label = "play-pause") { isPlaying ->
        Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Redare/pauză", modifier)
    }
}

@Composable
private fun PlayButton(now: NowPlayingState, player: Player) {
    IconButton(onClick = { togglePlayback(player) }) { PlayPauseIcon(now.playing) }
}

@Composable
private fun NextButton(player: Player) {
    IconButton(onClick = { player.seekToNext() }) { Icon(Icons.Rounded.SkipNext, "Următoarea") }
}
