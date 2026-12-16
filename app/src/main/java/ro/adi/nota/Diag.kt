package ro.adi.nota

import android.content.Context
import android.os.SystemClock
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Jurnal scurt de diagnostic, păstrat pe telefon și afișat din Setări. Nu conține parole sau adrese de server. */
object Diag {
    private val lines = ArrayDeque<String>()
    private val clock = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val start = SystemClock.elapsedRealtime()

    @Synchronized
    fun log(message: String) {
        lines.addLast("${clock.format(Date())} $message")
        while (lines.size > 300) lines.removeFirst()
    }

    @Synchronized
    fun text(): String = lines.joinToString("\n").ifEmpty { "(gol)" }

    @Synchronized
    fun clear() = lines.clear()

    fun since() = SystemClock.elapsedRealtime() - start
}
