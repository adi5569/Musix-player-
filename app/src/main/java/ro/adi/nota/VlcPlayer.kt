@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package ro.adi.nota

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer

private val TRACKER_MODULES = setOf("mod", "xm", "s3m", "it")

private val COMMANDS = Player.Commands.Builder().addAll(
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
    Player.COMMAND_SET_SHUFFLE_MODE,
    Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
    Player.COMMAND_GET_TIMELINE,
    Player.COMMAND_GET_METADATA,
).build()

/** Un Player Media3 care folosește libVLC ca motor de decodare. */
class VlcPlayer(private val context: Context) : SimpleBasePlayer(Looper.getMainLooper()) {

    private val vlc = LibVLC(
        context,
        arrayListOf(
            "--no-video",
            "--audio-resampler=soxr", // reeșantionare de calitate, ex. 44,1 -> 48 kHz
            "--file-caching=1000", // buffer de o secundă, contra întreruperilor
        ),
    )
    private val mp = MediaPlayer(vlc)
    private val handler = Handler(Looper.getMainLooper())

    private var queue: List<MediaItem> = emptyList()
    private var unshuffled: List<MediaItem> = emptyList()
    private var index = 0
    private var wantPlay = false
    private var repeat = Player.REPEAT_MODE_OFF
    private var shuffled = false
    private var stopped = true
    private var ended = false
    private var started = false
    private var pendingSeek = 0L
    private var lengthMs = 0L
    private var failures = 0
    private var file: ParcelFileDescriptor? = null
    private var resumeOnFocus = false

    private val audio = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
        )
        .setOnAudioFocusChangeListener { onFocusChange(it) }
        .build()

    private val wakeLock = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nota:playback")
        .apply { setReferenceCounted(false) }

    // Pauză automată când scoți căștile.
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            resumeOnFocus = false
            pausePlayback()
            invalidateState()
        }
    }

    init {
        mp.setEventListener(MediaPlayer.EventListener { onVlcEvent(it) })
        ContextCompat.registerReceiver(
            context, noisy,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun getState(): SimpleBasePlayer.State {
        val builder = SimpleBasePlayer.State.Builder()
            .setAvailableCommands(COMMANDS)
            .setPlayWhenReady(wantPlay, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setRepeatMode(repeat)
            .setShuffleModeEnabled(shuffled)
        if (queue.isEmpty()) return builder.setPlaybackState(Player.STATE_IDLE).build()

        val playlist = queue.mapIndexed { i, item ->
            val known = item.requestMetadata.extras?.getLong("duration") ?: 0L
            val duration = if (i == index && lengthMs > 0) lengthMs else known
            SimpleBasePlayer.MediaItemData.Builder(item.mediaId)
                .setMediaItem(item)
                .setIsSeekable(true)
                .setDurationUs(if (duration > 0) duration * 1000 else C.TIME_UNSET)
                .build()
        }
        return builder
            .setPlaylist(playlist)
            .setCurrentMediaItemIndex(index)
            .setContentPositionMs { position() }
            .setPlaybackState(
                when {
                    stopped -> Player.STATE_IDLE
                    ended -> Player.STATE_ENDED
                    else -> Player.STATE_READY
                }
            )
            .build()
    }

    override fun handleSetMediaItems(
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<*> {
        unshuffled = mediaItems.toList()
        queue = unshuffled
        stopped = false
        failures = 0
        if (queue.isEmpty()) {
            closeCurrent()
            index = 0
            return done()
        }
        var start = if (startIndex == C.INDEX_UNSET) 0 else startIndex.coerceIn(0, queue.lastIndex)
        if (shuffled) {
            queue = shuffledFrom(queue, start)
            start = 0
        }
        load(start, if (startPositionMs == C.TIME_UNSET) 0L else startPositionMs)
        return done()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        stopped = false
        if (file == null && queue.isNotEmpty()) load(index)
        return done()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        resumeOnFocus = false
        if (playWhenReady) startPlayback() else pausePlayback()
        return done()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        if (mediaItemIndex !in queue.indices) return done()
        val target = if (positionMs == C.TIME_UNSET) 0L else positionMs
        stopped = false
        when {
            mediaItemIndex != index || ended || file == null -> load(mediaItemIndex, target)
            started -> mp.setTime(target)
            else -> pendingSeek = target
        }
        return done()
    }

    override fun handleSetRepeatMode(repeatMode: Int): ListenableFuture<*> {
        repeat = repeatMode
        return done()
    }

    override fun handleSetShuffleModeEnabled(shuffleModeEnabled: Boolean): ListenableFuture<*> {
        if (shuffleModeEnabled != shuffled && queue.isNotEmpty()) {
            val current = queue[index].mediaId
            if (shuffleModeEnabled) {
                queue = shuffledFrom(queue, index)
                index = 0
            } else {
                queue = unshuffled
                index = queue.indexOfFirst { it.mediaId == current }.coerceAtLeast(0)
            }
        }
        shuffled = shuffleModeEnabled
        return done()
    }

    override fun handleStop(): ListenableFuture<*> {
        pausePlayback()
        closeCurrent()
        audio.abandonAudioFocusRequest(focus)
        stopped = true
        return done()
    }

    override fun handleRelease(): ListenableFuture<*> {
        handler.removeCallbacksAndMessages(null)
        pausePlayback()
        closeCurrent()
        audio.abandonAudioFocusRequest(focus)
        context.unregisterReceiver(noisy)
        mp.setEventListener(null)
        mp.release()
        vlc.release()
        return done()
    }

    private fun done(): ListenableFuture<*> = Futures.immediateVoidFuture()

    private fun position(): Long = when {
        ended -> lengthMs
        !started -> pendingSeek
        else -> mp.time.coerceAtLeast(0L)
    }

    private fun shuffledFrom(list: List<MediaItem>, first: Int) =
        listOf(list[first]) + list.filterIndexed { i, _ -> i != first }.shuffled()

    private fun load(i: Int, positionMs: Long = 0L) {
        closeCurrent()
        index = i
        pendingSeek = positionMs
        val item = queue[i]
        try {
            val opened = context.contentResolver.openFileDescriptor(item.localConfiguration!!.uri, "r")!!
            file = opened
            val media = Media(vlc, opened.fileDescriptor)
            val name = item.requestMetadata.extras?.getString("file").orEmpty()
            if (name.substringAfterLast('.').lowercase() in TRACKER_MODULES) media.addOption(":demux=mod")
            mp.media = media
            media.release()
            if (wantPlay) mp.play()
        } catch (e: Exception) {
            handler.post { skipBroken(i) }
        }
    }

    private fun closeCurrent() {
        mp.stop()
        runCatching { file?.close() }
        file = null
        started = false
        ended = false
        lengthMs = 0L
        pendingSeek = 0L
    }

    private fun startPlayback() {
        wantPlay = true
        if (queue.isEmpty()) return
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            wantPlay = false
            return
        }
        wakeLock.acquire()
        if (ended || file == null) load(index) else mp.play()
    }

    private fun pausePlayback() {
        wantPlay = false
        if (mp.isPlaying) mp.pause()
        if (wakeLock.isHeld) wakeLock.release()
    }

    private fun onFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnFocus = false
                pausePlayback()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                resumeOnFocus = wantPlay || resumeOnFocus
                pausePlayback()
            }
            AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnFocus) {
                resumeOnFocus = false
                startPlayback()
            }
        }
        invalidateState()
    }

    private fun onVlcEvent(event: MediaPlayer.Event) {
        when (event.type) {
            MediaPlayer.Event.Playing -> {
                started = true
                failures = 0
                if (pendingSeek > 0) {
                    mp.setTime(pendingSeek)
                    pendingSeek = 0L
                }
                if (!wantPlay) mp.pause()
            }
            MediaPlayer.Event.LengthChanged -> lengthMs = mp.length
            MediaPlayer.Event.Paused -> Unit
            MediaPlayer.Event.EndReached -> onTrackEnded()
            MediaPlayer.Event.EncounteredError -> skipBroken(index)
            else -> return
        }
        invalidateState()
    }

    private fun onTrackEnded() {
        when {
            repeat == Player.REPEAT_MODE_ONE -> load(index)
            index < queue.lastIndex -> load(index + 1)
            repeat == Player.REPEAT_MODE_ALL -> load(0)
            else -> {
                pausePlayback()
                ended = true
            }
        }
    }

    private fun skipBroken(i: Int) {
        if (i != index || i !in queue.indices) return
        val title = queue[i].mediaMetadata.title
        Toast.makeText(context, "Nu pot reda: $title", Toast.LENGTH_SHORT).show()
        failures++
        if (failures < queue.size && index < queue.lastIndex) {
            load(index + 1)
        } else {
            failures = 0
            pausePlayback()
            closeCurrent()
            stopped = true
        }
        invalidateState()
    }
}
