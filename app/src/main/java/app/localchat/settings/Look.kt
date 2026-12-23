package app.localchat.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.content.edit
import app.localchat.core.tr

/** The light or the dark look; [dark] is null for whichever the phone has. */
enum class Shade(private val words: String, val dark: Boolean?) {
    LIGHT("Light", false), DARK("Dark", true), PHONE("Same as the phone", null);

    val label get() = tr(words)
}

/** A main colour to choose, for the [light] and the [dark] look. */
enum class Accent(private val words: String, val light: Color, val dark: Color) {
    GREEN("Green", Color(0xFF3D6B5E), Color(0xFF8CC2B1)),
    CLAY("Clay", Color(0xFF8A5A44), Color(0xFFE5B9A2)),
    BLUE("Blue", Color(0xFF3E6A97), Color(0xFFA9C7EA)),
    PLUM("Plum", Color(0xFF7A4F7C), Color(0xFFDDB8DE)),
    GOLD("Gold", Color(0xFF7A6114), Color(0xFFE2C46D));

    val label get() = tr(words)
}

/** How the app looks on this phone, which the server never learns. There is one for the whole app ([of]). */
class Look private constructor(private val prefs: SharedPreferences) {
    var shade by mutableStateOf(saved(SHADE, Shade.entries) ?: Shade.PHONE); private set

    /** The main colour the person chose; null for the server's own, or the app's green when it has none. */
    var accent by mutableStateOf(saved(ACCENT, Accent.entries)); private set

    /** Whether the main colour is that of the phone's wallpaper instead, where Android offers it. */
    var wallpaper by mutableStateOf(prefs.getBoolean(WALLPAPER, false)); private set

    /** How large the words of chats are, as a multiple of the phone's own text size. */
    var text by mutableFloatStateOf(prefs.getFloat(TEXT, 1f)); private set

    fun choose(shade: Shade) {
        this.shade = shade
        prefs.edit { putString(SHADE, shade.name) }
    }

    fun choose(accent: Accent?) {
        this.accent = accent
        prefs.edit { putString(ACCENT, accent?.name) }
        useWallpaper(false)
    }

    fun useWallpaper(on: Boolean) {
        wallpaper = on
        prefs.edit { putBoolean(WALLPAPER, on) }
    }

    fun size(text: Float) {
        this.text = text
        prefs.edit { putFloat(TEXT, text) }
    }

    private fun <T : Enum<T>> saved(key: String, all: List<T>) = prefs.getString(key, null)?.let { name -> all.find { it.name == name } }

    companion object {
        @Volatile private var one: Look? = null

        fun of(context: Context): Look = one ?: synchronized(this) { one ?: Look(context.applicationContext.getSharedPreferences("look", Context.MODE_PRIVATE)).also { one = it } }

        private const val SHADE = "shade"
        private const val ACCENT = "accent"
        private const val WALLPAPER = "wallpaper"
        private const val TEXT = "text"
    }
}

/** Shows [content] in the text size chosen for chats. */
@Composable
fun Reading(content: @Composable () -> Unit) {
    val size = Look.of(LocalContext.current).text
    val phone = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides if (size == 1f) phone else Density(phone.density, phone.fontScale * size), content = content)
}
