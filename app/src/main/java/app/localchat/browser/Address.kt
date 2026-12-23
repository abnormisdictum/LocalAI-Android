package app.localchat.browser

import androidx.core.net.toUri
import app.localchat.core.tr
import java.net.URLEncoder

/** Where to search the web. [light] is a plainer page of the same results, which a model reads faster. */
enum class SearchEngine(val label: String, private val address: String, private val light: String = address) {
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q=", "https://html.duckduckgo.com/html/?q="),
    STARTPAGE("Startpage", "https://www.startpage.com/do/search?query="),
    BRAVE("Brave", "https://search.brave.com/search?q="),
    GOOGLE("Google", "https://www.google.com/search?q="),
    BING("Bing", "https://www.bing.com/search?q=");

    fun search(words: String, light: Boolean = false) = (if (light) this.light else address) + URLEncoder.encode(words, "UTF-8")

    companion object {
        fun named(name: String?) = entries.firstOrNull { it.name == name } ?: DUCKDUCKGO
    }
}

/** Web addresses as people and models write them. */
object Address {
    fun isWeb(uri: String) = uri.toUri().scheme in setOf("http", "https")

    /**
     * The full address of [text]: https:// when that is left out, or http:// for a number, since devices at
     * home seldom have more. Anything but a web address is refused. A backslash counts as a slash, as
     * browsers read it, so everyone agrees on which host is meant.
     */
    fun of(text: String): String = text.trim().replace('\\', '/').let { if ("://" in it) it else (if (number.containsMatchIn(it)) "http://" else "https://") + it }.also {
        require(isWeb(it)) { tr("Only web addresses (http or https) can be opened.") }
    }

    /** Where the address bar leads for [text]: the address it is, or a search for the words with [engine]. */
    fun orSearch(text: String, engine: SearchEngine): String = text.trim().let { if (looksLike(it)) of(it) else engine.search(it) }

    fun looksLike(text: String) = "://" in text || (text.none(Char::isWhitespace) && (name.containsMatchIn(text) || number.containsMatchIn(text)))

    private val name = Regex("""^([^/.:?#]+\.)+[^/.:?#\d][^/.:?#]*(:\d+)?([/?#]|$)""")
    private val number = Regex("""^(\d{1,3}(\.\d{1,3}){3}|\[[0-9a-fA-F:]+])(:\d+)?([/?#]|$)""")
}
