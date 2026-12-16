package ro.adi.nota

import android.content.ComponentName
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.delay

/** Tot ce afișează interfața despre redare, mai puțin poziția (vezi rememberPosition). */
@Immutable
data class NowPlayingState(
    val uri: String? = null,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val playing: Boolean = false,
    val duration: Long = 0,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val index: Int = 0,
    val queueVersion: Int = 0,
)

@Composable
fun rememberController(): MediaController? {
    val context = LocalContext.current
    var controller by remember { mutableStateOf<MediaController?>(null) }
    DisposableEffect(context) {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val asked = Diag.since()
        Diag.log("UI: cer conectarea la serviciul de redare")
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener(
            {
                if (!future.isCancelled) controller = runCatching { future.get() }.getOrNull()
                Diag.log("UI: conectat la serviciu după ${Diag.since() - asked} ms (anulat: ${future.isCancelled})")
            },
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
fun rememberNowPlaying(player: Player?): NowPlayingState {
    var state by remember { mutableStateOf(NowPlayingState()) }
    DisposableEffect(player) {
        var queueVersion = state.queueVersion + 1
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (events.contains(Player.EVENT_TIMELINE_CHANGED)) queueVersion++
                state = player.snapshot(queueVersion)
            }
        }
        if (player != null) {
            player.addListener(listener)
            state = player.snapshot(queueVersion)
        }
        onDispose { player?.removeListener(listener) }
    }
    return state
}

private fun Player.snapshot(queueVersion: Int): NowPlayingState {
    val item = currentMediaItem
    return NowPlayingState(
        uri = item?.mediaId,
        title = item?.mediaMetadata?.title?.toString().orEmpty(),
        artist = item?.mediaMetadata?.artist?.toString().orEmpty(),
        album = item?.mediaMetadata?.albumTitle?.toString().orEmpty(),
        playing = playWhenReady && playbackState == Player.STATE_READY,
        duration = duration.coerceAtLeast(0),
        shuffle = shuffleModeEnabled,
        repeat = repeatMode,
        index = currentMediaItemIndex,
        queueVersion = queueVersion,
    )
}

/** Poziția curentă, actualizată des. Citește .value doar unde se desenează progresul. */
@Composable
fun rememberPosition(player: Player): State<Long> = produceState(0L, player) {
    while (true) {
        value = player.currentPosition.coerceAtLeast(0)
        delay(300)
    }
}

fun togglePlayback(player: Player) {
    if (player.playWhenReady && player.playbackState == Player.STATE_READY) {
        player.pause()
    } else {
        if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
        player.prepare()
        player.play()
    }
}

fun formatTime(ms: Long): String = "%d:%02d".format(ms / 60000, ms / 1000 % 60)
