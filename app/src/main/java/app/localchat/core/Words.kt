package app.localchat.core

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import java.util.Locale
import org.json.JSONObject

/**
 * The app's texts in the person's language. The code has them in English; `assets/words/<language>.json`
 * has what each is in another. A text that isn't there is shown in English.
 */
object Words {
    /** The languages the app speaks, by their codes, each in its own words. */
    val LANGUAGES = listOf(
        "en" to "English", "de" to "Deutsch", "es" to "Español", "fr" to "Français", "it" to "Italiano", "pt-BR" to "Português (Brasil)",
        "sv" to "Svenska", "tr" to "Türkçe", "id" to "Bahasa Indonesia", "ko" to "한국어", "zh-CN" to "中文（简体）", "bn" to "বাংলা",
    )
    private const val ENGLISH = "en"
    private const val PREFS = "words"
    private const val CHOSEN = "language"

    @Volatile private var words = emptyMap<String, String>()

    /** Reads the words of the language that [context] is shown in, or of the one chosen in the app. */
    fun load(context: Context) {
        val language = chosen(context).ifEmpty { match(context.resources.configuration.locales) }
        words = if (language == ENGLISH) emptyMap() else context.assets.open("words/$language.json").bufferedReader().use { read(it.readText()) }
    }

    /** The language chosen for this app; "" when it follows the phone. */
    fun chosen(context: Context): String =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CHOSEN, "").orEmpty()
        else context.getSystemService(LocaleManager::class.java).applicationLocales.let { if (it.isEmpty) "" else match(it) }

    /** Shows the app in [language] ("" follows the phone). Android 13 and later draws the open screens again by itself; before that, [redraw] has to. */
    fun choose(context: Context, language: String, redraw: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(language)
            return
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(CHOSEN, language).apply()
        load(context)
        redraw()
    }

    /** The app's language that suits the first of [wanted] it speaks; English when it speaks none. */
    fun match(wanted: LocaleList): String = (0 until wanted.size()).firstNotNullOfOrNull { match(wanted[it]) } ?: ENGLISH

    /** The app's language for [locale], also from another country; null when it has none. Chinese in other than simplified letters is another language. */
    private fun match(locale: Locale) = LANGUAGES.map { it.first }.find { Locale.forLanguageTag(it).language == locale.language }
        .takeUnless { locale.language == "zh" && (locale.script == "Hant" || locale.script.isEmpty() && locale.country in setOf("TW", "HK", "MO")) }

    fun read(json: String): Map<String, String> = JSONObject(json).let { all -> all.keys().asSequence().associateWith(all::getString) }

    /** What [english] is in the language in use. */
    fun of(english: String) = words[english] ?: english
}

private val GAP = Regex("""\{(\d*)\}""")

/** [english] in the person's language, with [parts] in place of its {}, in order. A translation that needs another order numbers them: {2}, {1}. */
fun tr(english: String, vararg parts: Any?): String {
    if (parts.isEmpty()) return Words.of(english)
    var next = 0
    return GAP.replace(Words.of(english)) { gap -> (gap.groupValues[1].toIntOrNull()?.let { parts[it - 1] } ?: parts[next++]).toString() }
}
