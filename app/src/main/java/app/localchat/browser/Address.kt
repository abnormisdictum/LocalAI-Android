package app.localchat.browser

import androidx.core.net.toUri
import app.localchat.core.tr
import java.net.URLEncoder

/** Web addresses as people and models write them. */
object Address {
    private const val SEARCH = "https://duckduckgo.com/?q="

    fun isWeb(uri: String) = uri.toUri().scheme in setOf("http", "https")

    /**
     * The full address of [text]: https:// when that is left out, or http:// for a number, since devices at
     * home seldom have more. Anything but a web address is refused. A backslash counts as a slash, as
     * browsers read it, so everyone agrees on which host is meant.
     */
    fun of(text: String): String = text.trim().replace('\\', '/').let { if ("://" in it) it else (if (number.containsMatchIn(it)) "http://" else "https://") + it }.also {
        require(isWeb(it)) { tr("Only web addresses (http or https) can be opened.") }
    }

    /** Where the address bar leads for [text]: the address it is, or a search for the words. */
    fun orSearch(text: String): String = text.trim().let { if (looksLike(it)) of(it) else search(it) }

    fun search(words: String) = SEARCH + URLEncoder.encode(words, "UTF-8")

    fun looksLike(text: String) = "://" in text || (text.none(Char::isWhitespace) && (name.containsMatchIn(text) || number.containsMatchIn(text)))

    private val name = Regex("""^([^/.:?#]+\.)+[^/.:?#\d][^/.:?#]*(:\d+)?([/?#]|$)""")
    private val number = Regex("""^(\d{1,3}(\.\d{1,3}){3}|\[[0-9a-fA-F:]+])(:\d+)?([/?#]|$)""")
}
