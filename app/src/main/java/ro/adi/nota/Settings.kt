package ro.adi.nota

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateOf
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

const val SETTINGS_PREFS = "settings"

enum class ThemeMode(val label: String) { SYSTEM("Sistem"), LIGHT("Luminoasă"), DARK("Întunecată") }

enum class MiniPlayerStyle(val label: String) { PILL("Pastilă"), BAR("Bară") }

/** Culoarea de accent când Material You e oprit; portocaliul e cel de la început. */
enum class Accent(val label: String, val hue: Float?) {
    ORANGE("Portocaliu", null), BLUE("Albastru", 215f), TEAL("Turcoaz", 175f), GREEN("Verde", 135f),
    PINK("Roz", 330f), VIOLET("Violet", 270f), RED("Roșu", 5f)
}

enum class PlayerStyle(val label: String) { CLASSIC("Clasic"), VINYL("Vinil"), IMMERSIVE("Imersiv") }

enum class SeekBarStyle(val label: String) { STANDARD("Standard"), WAVY("Ondulată"), THIN("Subțire") }

enum class NotificationArt(val label: String) {
    COVER("Copertă"), BLUR("Estompată"), GRADIENT("Gradient"), NONE("Fără imagine")
}

enum class NotificationButtons(val label: String) {
    MODES("Amestecare și repetare"), FAVORITE("Favorită și închidere"), NONE("Niciunul")
}

enum class LyricsSize(val label: String, val sp: Int) { SMALL("Mici", 20), MEDIUM("Medii", 26), LARGE("Mari", 32) }

enum class LyricsAlign(val label: String) { CENTER("Centrat"), START("Stânga") }

enum class LibrarySource(val label: String) { LOCAL("Local"), SERVER("Server"), COMBINED("Combinat") }

enum class StartTab(val label: String) { ALBUMS("Albume"), ARTISTS("Artiști"), SONGS("Melodii"), LISTS("Liste") }

/** Setările aplicației. O singură instanță, folosită și de ecran, și de serviciul de redare. */
class Settings private constructor(context: Context) {
    private val prefs = context.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE)

    var source by choice("source", LibrarySource.COMBINED)
    var theme by choice("theme", ThemeMode.SYSTEM)
    var pureBlack by flag("pureBlack", false)
    var dynamicColor by flag("dynamicColor", true)
    var coverColors by flag("coverColors", true)
    var miniPlayer by choice("miniPlayer", MiniPlayerStyle.PILL)
    var playerStyle by choice("playerStyle", PlayerStyle.CLASSIC)
    var lava by flag("lava", true)
    var ambient by flag("ambient", true)
    var accent by choice("accent", Accent.ORANGE)
    var resumeQueue by flag("resumeQueue", true)
    var seekBar by choice("seekBar", SeekBarStyle.STANDARD)
    var notificationArt by choice("notificationArt", NotificationArt.COVER)
    var notificationButtons by choice("notificationButtons", NotificationButtons.MODES)
    var pauseOnUnplug by flag("pauseOnUnplug", true)
    var hideShort by flag("hideShort", false)
    var startTab by choice("startTab", StartTab.ALBUMS)
    var lyricsAuto by flag("lyricsAuto", true)
    var lyricsSize by choice("lyricsSize", LyricsSize.MEDIUM)
    var lyricsAlign by choice("lyricsAlign", LyricsAlign.CENTER)
    var lyricsBlur by flag("lyricsBlur", true)
    var lyricsOffset by number("lyricsOffset", 0)

    private fun flag(key: String, default: Boolean) =
        Stored(prefs.getBoolean(key, default)) { putBoolean(key, it) }

    private fun number(key: String, default: Int) =
        Stored(prefs.getInt(key, default)) { putInt(key, it) }

    private inline fun <reified T : Enum<T>> choice(key: String, default: T): Stored<T> {
        val saved = prefs.getString(key, null)
        return Stored(enumValues<T>().firstOrNull { it.name == saved } ?: default) { putString(key, it.name) }
    }

    /** Valoare observabilă de Compose și salvată la fiecare schimbare. */
    private inner class Stored<T>(
        initial: T,
        private val write: SharedPreferences.Editor.(T) -> Unit,
    ) : ReadWriteProperty<Any?, T> {
        private val state = mutableStateOf(initial)

        override fun getValue(thisRef: Any?, property: KProperty<*>): T = state.value

        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
            state.value = value
            val editor = prefs.edit()
            editor.write(value)
            editor.apply()
        }
    }

    companion object {
        @Volatile private var instance: Settings? = null

        fun get(context: Context): Settings = instance ?: synchronized(this) {
            instance ?: Settings(context.applicationContext).also { instance = it }
        }
    }
}
