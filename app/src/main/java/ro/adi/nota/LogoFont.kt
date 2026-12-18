package ro.adi.nota

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontFamily
import java.io.File

/**
 * Fontul logoului. Nu e inclus în aplicație: îl alegi tu de pe telefon (un fișier .ttf sau .otf),
 * iar aplicația păstrează o copie privată. Așa nu se redistribuie fonturi cu licență proprie.
 */
object LogoFont {
    var family by mutableStateOf<FontFamily?>(null)
        private set

    private fun file(context: Context) = File(context.filesDir, "logo_font.ttf")

    fun load(context: Context) {
        family = runCatching {
            val f = file(context)
            if (f.exists()) Typeface.Builder(f).build()?.let { FontFamily(it) } else null
        }.getOrNull()
    }

    /** Copiază fontul ales și îl încarcă; întoarce false dacă fișierul nu e un font valid. */
    fun import(context: Context, uri: Uri): Boolean {
        val temp = File(context.filesDir, "logo_font.tmp")
        val ok = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { input.copyTo(it) }
            } ?: return false
            Typeface.Builder(temp).build() != null
        }.getOrDefault(false)
        if (!ok) {
            temp.delete()
            return false
        }
        file(context).delete()
        temp.renameTo(file(context))
        load(context)
        return family != null
    }

    fun clear(context: Context) {
        file(context).delete()
        family = null
    }
}
