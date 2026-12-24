package app.localchat.browser

import android.content.Context
import android.graphics.PixelFormat
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.webkit.URLUtil
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import app.localchat.core.tr
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebResponse

/** A file a page wants to give, until the person said whether they want it. */
class Offer(val name: String, val size: Long, val host: String, private val response: WebResponse) {
    var answered by mutableStateOf(false)

    fun open() = checkNotNull(response.body) { "The file is empty." }

    fun drop() {
        val _ = runCatching { response.body?.close() }
    }
}

/**
 * One chat's browser: up to [MOST] pages that share their sign-ins, one of which is in front. The
 * model works in that one. What holds for the chat as a whole is kept here: what the person allowed,
 * whose turn it is, and the file that waits for an answer.
 */
class Pages(private val context: Context, private val runtime: GeckoRuntime, val chat: String, private val helper: WebExtension) {
    val size = context.resources.displayMetrics.let { it.widthPixels to it.heightPixels }

    /** Where the page in front is drawn while nobody looks at it. */
    private val offscreen = ImageReader.newInstance(size.first, size.second, PixelFormat.RGBA_8888, 2).apply {
        setOnImageAvailableListener({ it.acquireLatestImage()?.close() }, Handler(Looper.getMainLooper()))
    }
    val surface get() = offscreen.surface!!

    private val pages = mutableStateListOf<Tab>()
    val all: List<Tab> get() = pages
    var current by mutableStateOf(add())
        private set

    /** What the model does or did last, in plain words, for the live view, and how many steps it took so far. */
    var step by mutableStateOf("")
        private set
    var steps by mutableIntStateOf(0)
        private set

    /** Since when the model works on an answer (by the phone's running clock); null while it doesn't. */
    var workingSince by mutableStateOf<Long?>(null)
        private set

    /** Whether the person took over: the model waits until they give the page back. */
    var held by mutableStateOf(false)
        private set

    var offer by mutableStateOf<Offer?>(null)
        private set

    /** Home network hosts the person allowed; forgotten when the browser closes. */
    val allowed = mutableSetOf<String>()

    /** Where words typed in the address bar are looked up. */
    var search = SearchEngine.DUCKDUCKGO

    init {
        current.front(true)
    }

    /** Carries out one of the model's tools: on the pages themselves, or in the one in front. See [Tab.act]. */
    suspend fun act(tool: String, args: JSONObject): JSONObject {
        when (tool) {
            KEEP -> return keep(args)
            "browser_page" -> return runCatching { turnTo(args) }.getOrElse { JSONObject().put("error", it.message) }
            "browser_open" -> if (args.optBoolean("new_page")) runCatching { open() }.onFailure { return JSONObject().put("error", it.message) }
        }
        val page = current
        val result = page.act(tool, args)
        // A step can open another page, which is the one to go on with.
        return listed(if (current === page || result.has(Tab.ASK)) result else current.arrive(JSONObject().putOpt("done", result.opt("done")).putOpt("error", result.opt("error"))))
    }

    /** Brings the page the model names to the front, or closes it. */
    private suspend fun turnTo(args: JSONObject): JSONObject {
        val page = requireNotNull(pages.getOrNull(args.optInt("page") - 1)) { "There is no such page." }
        val name = page.title.ifBlank { page.address }
        val closes = args.optBoolean("close")
        if (closes) close(page) else show(page)
        return listed(current.arrive(JSONObject().put("done", if (closes) tr("Closed “{}”", name) else tr("Turned to “{}”", name))))
    }

    /** Adds which pages are open to [result], when there are several. */
    private fun listed(result: JSONObject) = result.apply {
        if (pages.size > 1) put("open_pages", JSONArray(pages.mapIndexed { index, page -> "${index + 1}${if (page === current) " (this one)" else ""}: ${page.title.ifBlank { page.address }}" }))
    }

    /** A new page in front. */
    fun open(): Tab {
        check(pages.size < MOST) { tr("Only {} pages can be open in one chat. Close one first.", MOST) }
        return add().also(::show)
    }

    /** The page for a window that a page opens itself, which the engine starts; null when there are enough. */
    fun window(): Tab? = if (pages.size < MOST) add(started = false).also(::show) else null

    private fun add(started: Boolean = true) = Tab(runtime, this, helper, started).also(pages::add)

    fun show(page: Tab) {
        if (page === current) return
        current.front(false)
        current = page
        page.front(true)
    }

    /** Closes [page]; there is always one left, if only an empty one. */
    fun close(page: Tab) {
        if (page === current) pages.getOrNull(pages.indexOf(page) - 1)?.let(::show) ?: pages.firstOrNull { it !== page }?.let(::show) ?: show(add())
        pages.remove(page)
        page.close()
    }

    /** The model starts to work on an answer, or is done with it. */
    fun work(on: Boolean) {
        workingSince = if (on) SystemClock.elapsedRealtime() else null
        if (on) steps = 0 else hold(false)
    }

    /** The model's next step, as it begins. */
    fun begin(step: String) {
        if (step.isEmpty()) return
        this.step = step
        steps++
    }

    /** A step didn't work out, or waits for the person: [words] say so, and [again] that it will be begun anew. */
    fun note(words: String, again: Boolean = false) {
        step = words
        if (again) steps--
    }

    /** The person takes the page over, or gives it back. */
    fun hold(on: Boolean) {
        held = on
    }

    /** A page offers the file in [response]. The person is asked in the chat, and here while they look; one at a time. */
    fun offered(response: WebResponse) {
        val header = { name: String -> response.headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value }
        val found = Offer(
            URLUtil.guessFileName(response.uri, header("Content-Disposition"), header("Content-Type")), header("Content-Length")?.toLongOrNull() ?: 0,
            response.uri.removePrefix("blob:").toUri().host.orEmpty(), response,
        )
        if (offer != null) return found.drop()
        offer = found
        BrowserService.tell(BrowserService.FILE, chat, details = JSONObject().put("name", found.name).put("size", found.size).put("host", found.host))
    }

    /** Fetches the offered file, now that the person wants it, for the app to put on their server; or drops it. */
    private suspend fun keep(args: JSONObject): JSONObject {
        val wanted = offer ?: return JSONObject().put("error", tr("The file is no longer there."))
        offer = null
        if (!args.optBoolean("keep")) return JSONObject().also { wanted.drop() }
        return runCatching { JSONObject().put("path", Handed.keep(context, wanted.name, args.optLong("limit"), wanted::open).path) }
            .getOrElse { JSONObject().put("error", it.message ?: tr("The file couldn't be fetched.")) }
    }

    fun close() {
        offer?.drop()
        pages.forEach(Tab::close)
        pages.clear()
        offscreen.close()
    }

    companion object {
        /** How many pages one chat may have open; each costs memory. */
        const val MOST = 4

        /** The app's own order, never the model's: fetch the offered file or drop it. */
        const val KEEP = "keep"
    }
}
