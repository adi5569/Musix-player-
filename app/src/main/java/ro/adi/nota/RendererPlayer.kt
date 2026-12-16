@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package ro.adi.nota

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.Executors

private val REMOTE_COMMANDS = Player.Commands.Builder().addAll(
    Player.COMMAND_PLAY_PAUSE,
    Player.COMMAND_PREPARE,
    Player.COMMAND_STOP,
    Player.COMMAND_RELEASE,
    Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
    Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
    Player.COMMAND_SEEK_TO_MEDIA_ITEM,
    Player.COMMAND_SEEK_TO_NEXT,
    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
    Player.COMMAND_SEEK_TO_PREVIOUS,
    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
    Player.COMMAND_SET_MEDIA_ITEM,
    Player.COMMAND_CHANGE_MEDIA_ITEMS,
    Player.COMMAND_SET_REPEAT_MODE,
    Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
    Player.COMMAND_GET_TIMELINE,
    Player.COMMAND_GET_METADATA,
).build()

/**
 * Un Player Media3 care comandă un dispozitiv din rețea (DLNA sau Roku): telefonul ține coada,
 * dispozitivul redă piesa curentă, iar aici aflăm poziția și când se termină.
 * Toate câmpurile se ating doar pe firul principal; rețeaua se folosește pe un fir separat.
 */
class RendererPlayer(
    private val context: Context,
    private val renderer: Renderer,
    val info: RendererInfo,
) : SimpleBasePlayer(Looper.getMainLooper()) {

    /** Apelat când dispozitivul nu mai răspunde; serviciul readuce atunci redarea pe telefon. */
    var onLost: (() -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()

    private var queue: List<MediaItem> = emptyList()
    private var index = 0
    private var wantPlay = false
    private var repeat = Player.REPEAT_MODE_OFF
    private var stopped = true
    private var ended = false
    private var released = false

    private var loaded = false // dispozitivul a primit piesa curentă
    private var sawPlaying = false
    private var loadedAt = 0L
    private var commandAt = 0L
    private var generation = 0
    private var misses = 0

    private var position = 0L
    private var duration = 0L
    private var positionAt = 0L
    private var deviceState = RState.STOPPED

    private val poll = object : Runnable {
        override fun run() {
            if (released) return
            if (loaded) {
                val gen = generation
                io.execute {
                    val status = try {
                        renderer.status()
                    } catch (e: Exception) {
                        null
                    }
                    main.post { onStatus(gen, status) }
                }
            }
            main.postDelayed(this, 1000)
        }
    }

    init {
        main.postDelayed(poll, 1000)
    }

    override fun getState(): SimpleBasePlayer.State {
        val builder = SimpleBasePlayer.State.Builder()
            .setAvailableCommands(REMOTE_COMMANDS)
            .setPlayWhenReady(wantPlay, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setRepeatMode(repeat)
        if (queue.isEmpty()) return builder.setPlaybackState(Player.STATE_IDLE).build()

        val copies = HashMap<String, Int>()
        val playlist = queue.mapIndexed { i, item ->
            val copy = (copies[item.mediaId] ?: 0) + 1
            copies[item.mediaId] = copy
            val known = item.requestMetadata.extras?.getLong("duration") ?: 0L
            val length = if (i == index && duration > 0) duration else known
            SimpleBasePlayer.MediaItemData.Builder("$copy#${item.mediaId}")
                .setMediaItem(item)
                .setIsSeekable(renderer.canSeek)
                .setDurationUs(if (length > 0) length * 1000 else C.TIME_UNSET)
                .build()
        }
        return builder
            .setPlaylist(playlist)
            .setCurrentMediaItemIndex(index)
            .setContentPositionMs { currentPosition() }
            .setPlaybackState(
                when {
                    stopped -> Player.STATE_IDLE
                    ended -> Player.STATE_ENDED
                    loaded && deviceState == RState.LOADING -> Player.STATE_BUFFERING
                    else -> Player.STATE_READY
                }
            )
            .build()
    }

    private fun currentPosition(): Long {
        val moving = if (loaded && deviceState == RState.PLAYING && wantPlay) SystemClock.elapsedRealtime() - positionAt else 0L
        val value = position + moving
        return if (duration > 0) value.coerceAtMost(duration) else value
    }

    /** Rulează o comandă către dispozitiv pe firul de rețea. */
    private fun device(block: () -> Unit) {
        io.execute {
            try {
                block()
            } catch (e: Exception) {
                main.post { failed(describeError(e)) }
            }
        }
    }

    private fun failed(reason: String) {
        if (released) return
        Toast.makeText(context, "Dispozitivul a refuzat comanda: $reason", Toast.LENGTH_LONG).show()
        wantPlay = false
        invalidateState()
    }

    private fun trackOf(item: MediaItem): TrackInfo {
        val config = item.localConfiguration
        return TrackInfo(
            url = config?.uri.toString(),
            mime = config?.mimeType ?: "audio/mpeg",
            title = item.mediaMetadata.title?.toString().orEmpty(),
            artist = item.mediaMetadata.artist?.toString().orEmpty(),
            album = item.mediaMetadata.albumTitle?.toString().orEmpty(),
            art = item.mediaMetadata.artworkUri?.toString(),
        )
    }

    /** Pregătește piesa; ajunge pe dispozitiv doar dacă s-a cerut redarea. */
    private fun load(i: Int, startMs: Long = 0L) {
        index = i
        ended = false
        stopped = false
        position = startMs
        positionAt = SystemClock.elapsedRealtime()
        duration = 0
        sawPlaying = false
        loaded = false
        deviceState = RState.STOPPED
        generation++
        if (wantPlay) send(startMs)
    }

    private fun send(startMs: Long) {
        loaded = true
        loadedAt = SystemClock.elapsedRealtime()
        commandAt = loadedAt
        deviceState = RState.LOADING
        val track = trackOf(queue[index])
        val seekable = renderer.canSeek
        device {
            renderer.load(track)
            if (startMs > 2000 && seekable) {
                // Salt abia după ce a pornit piesa, altfel multe aparate îl ignoră.
                repeat(8) {
                    Thread.sleep(500)
                    if (renderer.status()?.state == RState.PLAYING) {
                        renderer.seek(startMs)
                        return@device
                    }
                }
            }
        }
    }

    private fun onStatus(gen: Int, status: RStatus?) {
        if (released || gen != generation || !loaded) return
        if (status == null) {
            if (++misses >= 6) {
                misses = 0
                Toast.makeText(context, "Dispozitivul nu răspunde. Revin pe telefon.", Toast.LENGTH_LONG).show()
                onLost?.invoke()
            }
            return
        }
        misses = 0
        val now = SystemClock.elapsedRealtime()
        deviceState = status.state
        if (status.state != RState.LOADING || status.positionMs > 0) position = status.positionMs
        if (status.durationMs > 0) duration = status.durationMs
        positionAt = now
        // Telecomanda dispozitivului poate porni sau opri piesa: reflectăm și aici, dar nu imediat după o comandă a noastră.
        val settled = now - commandAt > 2500
        when (status.state) {
            RState.PLAYING -> {
                sawPlaying = true
                if (settled) wantPlay = true
            }
            RState.PAUSED -> {
                sawPlaying = true
                if (settled) wantPlay = false
            }
            RState.STOPPED -> when {
                sawPlaying -> onTrackEnded()
                now - loadedAt > 20_000 -> {
                    Toast.makeText(context, "Dispozitivul nu poate reda această piesă", Toast.LENGTH_LONG).show()
                    wantPlay = false
                    loaded = false
                }
            }
            RState.LOADING -> Unit
        }
        invalidateState()
    }

    private fun onTrackEnded() {
        when {
            repeat == Player.REPEAT_MODE_ONE -> load(index)
            index < queue.lastIndex -> load(index + 1)
            repeat == Player.REPEAT_MODE_ALL -> load(0)
            else -> {
                wantPlay = false
                ended = true
                loaded = false
                position = duration
            }
        }
    }

    override fun handleSetMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        queue = mediaItems.toList()
        if (queue.isEmpty()) {
            stopDevice()
            index = 0
            stopped = true
            return done()
        }
        val start = if (startIndex == C.INDEX_UNSET) 0 else startIndex.coerceIn(0, queue.lastIndex)
        load(start, if (startPositionMs == C.TIME_UNSET) 0L else startPositionMs)
        return done()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        stopped = false
        return done()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        commandAt = SystemClock.elapsedRealtime()
        wantPlay = playWhenReady
        when {
            queue.isEmpty() -> Unit
            playWhenReady && ended -> load(0)
            playWhenReady && !loaded -> send(position)
            playWhenReady -> device { renderer.resume() }
            loaded -> device { renderer.pause() }
        }
        return done()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        if (mediaItemIndex !in queue.indices) return done()
        val target = if (positionMs == C.TIME_UNSET) 0L else positionMs
        when {
            mediaItemIndex != index || ended || !loaded -> {
                if (mediaItemIndex == index && !renderer.canSeek && !ended) return done()
                load(mediaItemIndex, if (renderer.canSeek) target else 0L)
            }
            renderer.canSeek -> {
                commandAt = SystemClock.elapsedRealtime()
                position = target
                positionAt = commandAt
                device { renderer.seek(target) }
            }
        }
        return done()
    }

    override fun handleSetRepeatMode(repeatMode: Int): ListenableFuture<*> {
        repeat = repeatMode
        return done()
    }

    override fun handleAddMediaItems(at: Int, mediaItems: List<MediaItem>): ListenableFuture<*> {
        if (mediaItems.isEmpty()) return done()
        val wasEmpty = queue.isEmpty()
        val target = at.coerceIn(0, queue.size)
        queue = queue.toMutableList().apply { addAll(target, mediaItems) }
        if (!wasEmpty && target <= index) index += mediaItems.size
        if (wasEmpty) {
            stopped = false
            load(0)
        }
        return done()
    }

    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> {
        val from = fromIndex.coerceIn(0, queue.size)
        val to = toIndex.coerceIn(from, queue.size)
        if (from == to) return done()
        val currentRemoved = index in from until to
        queue = queue.toMutableList().apply { subList(from, to).clear() }
        when {
            queue.isEmpty() -> {
                stopDevice()
                index = 0
                stopped = true
            }
            currentRemoved -> load(from.coerceAtMost(queue.lastIndex))
            index >= to -> index -= to - from
        }
        return done()
    }

    override fun handleMoveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int): ListenableFuture<*> {
        if (fromIndex !in queue.indices || toIndex <= fromIndex) return done()
        val current = queue[index]
        val items = queue.toMutableList()
        val range = items.subList(fromIndex, toIndex.coerceAtMost(items.size))
        val moved = range.toList()
        range.clear()
        items.addAll(newIndex.coerceIn(0, items.size), moved)
        queue = items
        index = items.indexOfFirst { it === current }
        return done()
    }

    override fun handleStop(): ListenableFuture<*> {
        stopDevice()
        stopped = true
        return done()
    }

    override fun handleRelease(): ListenableFuture<*> {
        released = true
        main.removeCallbacksAndMessages(null)
        stopDevice()
        io.shutdown() // comenzile deja trimise se termină, apoi firul se oprește
        return done()
    }

    private fun stopDevice() {
        wantPlay = false
        val wasLoaded = loaded
        loaded = false
        generation++
        if (wasLoaded) {
            runCatching { io.execute { runCatching { renderer.stop() } } }
        }
    }

    private fun done(): ListenableFuture<*> = Futures.immediateVoidFuture()
}
