package ro.adi.nota

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.Player

/** Pune pauză după un timp ales. Folosește player-ul serviciului, deci merge și cu aplicația închisă. */
object SleepTimer {
    private val handler = Handler(Looper.getMainLooper())
    private var player: Player? = null

    /** Momentul opririi (SystemClock.elapsedRealtime), sau 0 dacă nu e activ. */
    var endsAt by mutableLongStateOf(0L)
        private set

    private val stop = Runnable {
        player?.pause()
        endsAt = 0L
    }

    fun attach(target: Player) {
        player = target
    }

    fun detach() {
        cancel()
        player = null
    }

    fun start(minutes: Int) {
        cancel()
        val millis = minutes * 60_000L
        endsAt = SystemClock.elapsedRealtime() + millis
        handler.postDelayed(stop, millis)
    }

    fun cancel() {
        handler.removeCallbacks(stop)
        endsAt = 0L
    }

    fun minutesLeft(): Int = ((endsAt - SystemClock.elapsedRealtime() + 59_999) / 60_000).toInt()
}
