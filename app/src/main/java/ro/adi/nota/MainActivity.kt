package ro.adi.nota

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        watchMainThread()
        setContent {
            MusixTheme { App() }
        }
    }

    /** În primele 40 de secunde notează în jurnal blocajele firului principal mai lungi de 300 ms. */
    private fun watchMainThread() {
        val handler = Handler(Looper.getMainLooper())
        val begin = SystemClock.elapsedRealtime()
        var last = begin
        val tick = object : Runnable {
            override fun run() {
                val now = SystemClock.elapsedRealtime()
                if (now - last > 300) Diag.log("UI blocat ${now - last - 100} ms (la ${now - begin} ms după deschidere)")
                last = now
                if (now - begin < 40_000) handler.postDelayed(this, 100)
            }
        }
        handler.postDelayed(tick, 100)
    }
}
