@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package ro.adi.nota

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.widget.Toast
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.SessionAvailabilityListener
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import android.os.Handler
import android.os.Looper

private const val CMD_SHUFFLE = "ro.adi.nota.SHUFFLE"
private const val CMD_REPEAT = "ro.adi.nota.REPEAT"
private const val CMD_FAVORITE = "ro.adi.nota.FAVORITE"
private const val CMD_CLOSE = "ro.adi.nota.CLOSE"

/** Ține redarea în fundal și oferă controalele din notificare și ecranul blocat. */
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private var player: VlcPlayer? = null
    private var cast: CastPlayer? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            remember(player, events)
            if (events.containsAny(
                    Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                    Player.EVENT_REPEAT_MODE_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                )
            ) updateButtons()
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            session?.player?.let { savePosition(it) }
            handler.postDelayed(this, 15_000)
        }
    }

    private fun savePosition(player: Player) {
        if (player.mediaItemCount > 0) QueueStore.savePosition(this, player.currentMediaItemIndex, player.currentPosition)
    }

    /** Păstrează coada și poziția, ca la următoarea pornire să se poată relua. */
    private fun remember(player: Player, events: Player.Events) {
        if (player !== session?.player || !Settings.get(this).resumeQueue) return
        if (events.contains(Player.EVENT_TIMELINE_CHANGED)) {
            QueueStore.saveQueue(this, List(player.mediaItemCount) { player.getMediaItemAt(it) })
        }
        if (events.containsAny(
                Player.EVENT_MEDIA_ITEM_TRANSITION,
                Player.EVENT_PLAY_WHEN_READY_CHANGED,
                Player.EVENT_IS_PLAYING_CHANGED,
            )
        ) {
            savePosition(player)
            handler.removeCallbacks(tick)
            if (player.isPlaying) handler.postDelayed(tick, 15_000)
        }
    }

    // SharedPreferences ține ascultătorii doar slab, deci îl păstrăm aici.
    private val onPrefs = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "notificationArt") player?.refreshArtwork()
        updateButtons()
    }

    private fun watchedPrefs() = listOf(SETTINGS_PREFS, "userdata").map { getSharedPreferences(it, Context.MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val player = VlcPlayer(this)
        this.player = player
        SleepTimer.attach(player)
        session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .setBitmapLoader(ArtworkBitmapLoader(this))
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                ): MediaSession.ConnectionResult {
                    val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                    listOf(CMD_SHUFFLE, CMD_REPEAT, CMD_FAVORITE, CMD_CLOSE).forEach {
                        commands.add(SessionCommand(it, Bundle.EMPTY))
                    }
                    return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailableSessionCommands(commands.build())
                        .build()
                }

                override fun onCustomCommand(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    customCommand: SessionCommand,
                    args: Bundle,
                ): ListenableFuture<SessionResult> {
                    onButton(customCommand.customAction)
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }

                override fun onAddMediaItems(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    mediaItems: MutableList<MediaItem>,
                ): ListenableFuture<MutableList<MediaItem>> {
                    val items = mediaItems.map { it.buildUpon().setUri(it.requestMetadata.mediaUri).build() }
                    // În timpul transmiterii, Chromecastul are nevoie de adrese de rețea, nu de fișiere locale.
                    val casting = mediaSession.player === cast
                    return Futures.immediateFuture(
                        items.map { if (casting) CastBridge.expose(this@PlaybackService, it) else it }.toMutableList()
                    )
                }
            })
            .build()

        if (Settings.get(this).resumeQueue) {
            QueueStore.restore(this)?.let {
                player.setMediaItems(it.items, it.index, it.positionMs)
                player.prepare()
                player.playWhenReady = false
            }
        }
        player.addListener(listener)
        setUpCast()
        watchedPrefs().forEach { it.registerOnSharedPreferenceChangeListener(onPrefs) }
        updateButtons()
    }

    /** Cu Google Play Services, sesiunea poate trece pe Chromecast și înapoi. */
    private fun setUpCast() {
        val context = CastBridge.init(this) ?: return
        val target = CastPlayer(context)
        cast = target
        target.addListener(listener)
        target.setSessionAvailabilityListener(object : SessionAvailabilityListener {
            override fun onCastSessionAvailable() = switchToCast()
            override fun onCastSessionUnavailable() = switchToPhone()
        })
        if (target.isCastSessionAvailable) switchToCast()
    }

    private fun switchToCast() {
        val session = session ?: return
        val phone = player ?: return
        val remote = cast ?: return
        if (session.player === remote) return
        if (CastServer.hostAddress(this) == null) {
            Toast.makeText(this, "Conectează-te la Wi-Fi ca să transmiți", Toast.LENGTH_LONG).show()
            CastBridge.endSession()
            return
        }
        val items = List(phone.mediaItemCount) { phone.getMediaItemAt(it) }
        val index = phone.currentMediaItemIndex
        val position = phone.currentPosition
        val playing = phone.playWhenReady
        val repeat = phone.repeatMode
        phone.pause()
        phone.stop()
        session.setPlayer(remote)
        SleepTimer.attach(remote)
        remote.shuffleModeEnabled = false // ordinea din coadă e deja cea amestecată
        remote.repeatMode = repeat
        if (items.isNotEmpty()) {
            remote.setMediaItems(items.map { CastBridge.expose(this, it) }, index, position)
            remote.prepare()
            remote.playWhenReady = playing
        }
        updateButtons()
    }

    private fun switchToPhone() {
        val session = session ?: return
        val phone = player ?: return
        val remote = cast ?: return
        if (session.player !== remote) return
        val items = List(remote.mediaItemCount) { remote.getMediaItemAt(it) }
        val index = remote.currentMediaItemIndex
        val position = remote.currentPosition
        val repeat = remote.repeatMode
        session.setPlayer(phone)
        SleepTimer.attach(phone)
        phone.repeatMode = repeat
        if (items.isNotEmpty()) {
            // Revine în pauză: muzica nu pornește singură pe difuzorul telefonului.
            phone.setMediaItems(items.map { CastBridge.original(it) }, index, position)
            phone.prepare()
            phone.playWhenReady = false
        }
        CastBridge.release()
        updateButtons()
    }

    private fun onButton(action: String) {
        val player = session?.player ?: return
        when (action) {
            CMD_SHUFFLE -> player.shuffleModeEnabled = !player.shuffleModeEnabled
            CMD_REPEAT -> player.repeatMode = when (player.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
            CMD_FAVORITE -> player.currentMediaItem?.let { UserData.get(this).toggleFavorite(it.mediaId) }
            CMD_CLOSE -> {
                player.stop()
                player.clearMediaItems()
                CastBridge.endSession()
                stopSelf()
            }
        }
    }

    /** Cele două butoane suplimentare din notificare, după stilul ales în setări. */
    private fun updateButtons() {
        val session = session ?: return
        val player = session.player
        val buttons = when (Settings.get(this).notificationButtons) {
            NotificationButtons.MODES -> listOf(
                button(
                    CMD_SHUFFLE,
                    if (player.shuffleModeEnabled) "Amestecare: pornită" else "Amestecare: oprită",
                    if (player.shuffleModeEnabled) R.drawable.ic_shuffle else R.drawable.ic_shuffle_off,
                ),
                button(
                    CMD_REPEAT,
                    when (player.repeatMode) {
                        Player.REPEAT_MODE_ALL -> "Repetare: toate"
                        Player.REPEAT_MODE_ONE -> "Repetare: una"
                        else -> "Repetare: oprită"
                    },
                    when (player.repeatMode) {
                        Player.REPEAT_MODE_ALL -> R.drawable.ic_repeat
                        Player.REPEAT_MODE_ONE -> R.drawable.ic_repeat_one
                        else -> R.drawable.ic_repeat_off
                    },
                ),
            )

            NotificationButtons.FAVORITE -> {
                val favorite = player.currentMediaItem?.mediaId in UserData.get(this).favorites
                listOf(
                    button(
                        CMD_FAVORITE,
                        if (favorite) "Scoate de la favorite" else "Adaugă la favorite",
                        if (favorite) R.drawable.ic_favorite else R.drawable.ic_favorite_border,
                    ),
                    button(CMD_CLOSE, "Închide", R.drawable.ic_close),
                )
            }

            NotificationButtons.NONE -> emptyList()
        }
        session.setCustomLayout(buttons)
    }

    private fun button(action: String, label: String, icon: Int): CommandButton = CommandButton.Builder()
        .setDisplayName(label)
        .setIconResId(icon)
        .setSessionCommand(SessionCommand(action, Bundle.EMPTY))
        .build()

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player ?: return
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        watchedPrefs().forEach { it.unregisterOnSharedPreferenceChangeListener(onPrefs) }
        SleepTimer.detach()
        handler.removeCallbacks(tick)
        session?.player?.let { if (Settings.get(this).resumeQueue) savePosition(it) }
        cast?.setSessionAvailabilityListener(null)
        session?.release()
        cast?.release()
        player?.release()
        CastBridge.release()
        session = null
        cast = null
        player = null
        super.onDestroy()
    }
}
