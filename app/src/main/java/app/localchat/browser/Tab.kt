@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package app.localchat.browser

import android.graphics.Bitmap
import android.util.Base64
import androidx.annotation.UiThread
import androidx.annotation.WorkerThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.graphics.scale
import androidx.core.net.toUri
import app.localchat.core.text
import app.localchat.core.tr
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoDisplay
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebResponse

/**
 * One page of a chat's browser. It is private and has the chat's own cookie jar (its context id),
 * so chats never see each other's sign-ins. In front it draws off screen until someone opens the live
 * view; behind another page it rests. It opens an address on the person's home network, and sends a
 * form, only once they allowed it. One that isn't [started] is a new window, which the engine starts.
 */
class Tab(private val runtime: GeckoRuntime, private val pages: Pages, helper: WebExtension, started: Boolean) {
    var title by mutableStateOf("")
        private set
    var address by mutableStateOf("")
        private set
    var loading by mutableStateOf(false)
        private set

    var canGoBack by mutableStateOf(false)
        private set
    var canGoForward by mutableStateOf(false)
        private set

    /** Whether the page, such as a video, wants the whole screen. */
    var fullScreen by mutableStateOf(false)
        private set

    val session = GeckoSession(GeckoSessionSettings.Builder().usePrivateMode(true).contextId("chat-${pages.chat}").build())

    private var display: GeckoDisplay? = null
    private var view: GeckoView? = null
    private var inFront = false

    /** What the page asks the person. */
    val prompts = Prompts { view != null }

    /** The helper inside the page, once the page is there to read; and those inside its frames. */
    private var page: WebExtension.Port? = null

    /** The helper of a page that is about to be replaced, while the next one is on its way. */
    private var leaving: WebExtension.Port? = null
    private val frames = linkedSetOf<WebExtension.Port>()

    /** Which helper gave the last description's elements their numbers, by the first of its numbers. */
    private var numbers = emptyMap<Int, WebExtension.Port>()

    /** What is asked of each helper and not yet answered. */
    private val replies = mutableMapOf<Int, Pair<WebExtension.Port, CompletableDeferred<JSONObject>>>()
    private var lastId = 0

    private val scope = MainScope()

    /** The home network address a page or the model wanted, that nobody allowed yet. */
    private var refused: String? = null

    /** Addresses being looked up before they may load, and whether the model is acting now. */
    private var deciding = 0
    private var acting = false

    /** Whether the page asked for last couldn't be loaded. */
    private var unreachable = false

    /** The address of the paper document that was offered to be kept, so that it is offered once. */
    private var paper = ""

    init {
        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                loading = true
                leaving = page
            }

            // What still loads then, pictures and ads, isn't waited for: see settle.
            override fun onPageStop(session: GeckoSession, success: Boolean) {
                loading = false
                leaving = null
            }
        }
        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                this@Tab.title = title.orEmpty()
            }

            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
                this@Tab.fullScreen = fullScreen
            }

            // The page's own process ended, on a fault or for want of memory; the next address starts it again.
            override fun onCrash(session: GeckoSession) = gone()

            override fun onKill(session: GeckoSession) = gone()

            // Something to keep rather than to show.
            override fun onExternalResponse(session: GeckoSession, response: WebResponse) = pages.offered(response)

            override fun onCloseRequest(session: GeckoSession) = pages.close(this@Tab)
        }
        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(session: GeckoSession, url: String?, perms: List<GeckoSession.PermissionDelegate.ContentPermission>, hasUserGesture: Boolean) {
                address = url?.takeIf(Address::isWeb).orEmpty()
            }

            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                this@Tab.canGoBack = canGoBack
            }

            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
                this@Tab.canGoForward = canGoForward
            }

            // Only web pages: no file:, intent:, about: or other app addresses.
            override fun onLoadRequest(session: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny> =
                if (Address.isWeb(request.uri)) decide(request.uri, byPerson = request.hasUserGesture && !acting) { refused = request.uri } else GeckoResult.deny()

            // A page can't show a home address inside itself either.
            override fun onSubframeLoadRequest(session: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny> =
                if (Address.isWeb(request.uri)) decide(request.uri) else GeckoResult.allow()

            // The engine shows a page of its own then, which the helper can't read.
            override fun onLoadError(session: GeckoSession, uri: String?, error: WebRequestError): GeckoResult<String>? {
                unreachable = true
                return null
            }

            // A new window is another page of this chat; with enough of them open, it opens in this one.
            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                pages.window()?.let { return GeckoResult.fromValue(it.session) }
                if (Address.isWeb(uri)) session.loadUri(uri)
                return null
            }
        }
        session.promptDelegate = prompts
        session.webExtensionController.setMessageDelegate(helper, object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) = connect(port, port.sender.isTopLevel)
        }, "browser")
        if (started) session.open(runtime)
    }

    /**
     * Carries out one of the model's browser tools and returns what happened and the page as text.
     * Problems come back as "error" text the model can act on. What only the person may allow isn't
     * done: it comes back as [ASK], and is tried again with their yes in [GRANTED]. When [MORE] steps
     * follow for the same page, it is described only if this one led elsewhere, which is [CHANGED] then.
     */
    suspend fun act(tool: String, args: JSONObject): JSONObject {
        reopen()
        args.optJSONObject(GRANTED)?.text(HOST)?.takeIf(String::isNotEmpty)?.let(pages.allowed::add)
        if (tool == "browser_picture") return JSONObject().put("done", tr("Looked at a picture of the page")).put("screenshot", screenshot())
        val before = page
        refused = null
        acting = true
        val done = try {
            runCatching {
                when (tool) {
                    "browser_open" -> Address.of(args.text("url")).let { unreachable = false; session.loadUri(it); tr("Opened {}", it.toUri().host) }
                    "browser_search" -> pages.search.search(args.text("query"), light = true).let { unreachable = false; session.loadUri(it); tr("Searched for “{}”", args.text("query")) }
                    "browser_back" -> tr("Went back").also { unreachable = false; session.goBack() }
                    "browser_look" -> tr("Looked at the page")
                    "browser_read" -> tr("Read the text")
                    else -> ask(helper(args), tool.removePrefix("browser_"), args).let { it.optJSONObject(ASK)?.let(::waiting)?.let { ask -> return ask } ?: it.text("done") }
                }
            }.also { settle(moves = tool in MOVES) }
        } finally {
            acting = false
        }
        refused?.let { return waiting(JSONObject().put("url", it).put("host", it.toUri().host)) }
        done.onFailure { pages.note(tr("Couldn't do that")) }
        val said = JSONObject().putOpt("done", done.getOrNull()).putOpt("error", done.exceptionOrNull()?.message)
        prompts.unanswered().takeIf(List<String>::isNotEmpty)?.let { said.put("page_asked", JSONArray(it)) }
        if (tool == "browser_read" && done.isSuccess) return article(said, args)
        if (args.optBoolean(MORE) && done.isSuccess && page != null && page === before && page !== leaving) return said
        return describe(said).put(CHANGED, args.optBoolean(MORE))
    }

    /** Adds the page to [said] after it opened or came to the front some other way than by a step in it. */
    suspend fun arrive(said: JSONObject): JSONObject {
        settle(moves = page == null)
        refused?.let { refused = null; return waiting(JSONObject().put("url", it).put("host", it.toUri().host)) }
        return describe(said).put(CHANGED, true)
    }

    /** Adds the words of the page's main text to [said], from the letter the model asks for on. */
    private suspend fun article(said: JSONObject, args: JSONObject): JSONObject {
        val text = runCatching { ask(page, "article", args) }.getOrElse { return describe(said) }
        text.keys().forEach { said.put(it, text.get(it)) }
        return said
    }

    /** Goes where the person asked, in the address bar; an address at home that they type is allowed. */
    fun go(text: String) {
        scope.launch {
            val uri = runCatching { Address.orSearch(text, pages.search) }.getOrElse { return@launch }
            uri.toUri().host?.let { if (HomeNetwork.has(it)) pages.allowed += it }
            reopen()
            session.loadUri(uri)
        }
    }

    fun reload() {
        if (session.isOpen) session.reload() else go(address)
    }

    /** After the page's process ended, a new one. */
    private fun reopen() {
        if (session.isOpen) return
        session.open(runtime)
        if (inFront && view == null && display == null) attachOffscreen()
    }

    private fun gone() {
        page = null
        leaving = null
        loading = false
        fullScreen = false
        frames.clear()
        numbers = emptyMap()
        replies.values.forEach { it.second.complete(JSONObject().put("error", "The page stopped working. Open it again.")) }
    }

    /** Comes to the front, or goes behind another page and rests. */
    fun front(on: Boolean) {
        inFront = on
        session.setActive(on)
        if (!on) detachOffscreen() else if (view == null && display == null) attachOffscreen()
    }

    /** Shows the page in the live view; the off-screen copy pauses meanwhile. */
    fun show(on: GeckoView) {
        if (view === on) return
        detachOffscreen()
        view = on.apply { setSession(this@Tab.session) }
    }

    /** Back to drawing off screen when the live view closes. */
    fun hide(from: GeckoView) {
        if (view !== from) return
        prompts.dismiss()
        from.releaseSession()
        view = null
        if (inFront && session.isOpen) attachOffscreen()
    }

    fun close() {
        prompts.dismiss()
        scope.cancel()
        view?.releaseSession()
        detachOffscreen()
        session.close()
    }

    /** The result of a step that waits for the person to allow [ask]. */
    private fun waiting(ask: JSONObject): JSONObject {
        pages.note(tr("Waiting for your answer in the chat"), again = true)
        return JSONObject().put(ASK, ask)
    }

    /**
     * Whether [uri] may load: an address on the home network only when its host was allowed, which
     * the person also does by tapping a link to it themselves ([byPerson]). Otherwise [onRefused] hears of it.
     */
    private fun decide(uri: String, byPerson: Boolean = false, onRefused: () -> Unit = {}) = GeckoResult<AllowOrDeny>().also { result ->
        deciding++
        scope.launch {
            val host = uri.toUri().host.orEmpty()
            val home = host !in pages.allowed && HomeNetwork.has(host)
            if (home && byPerson) pages.allowed += host
            val load = !home || byPerson
            if (!load) onRefused()
            result.complete(if (load) AllowOrDeny.ALLOW else AllowOrDeny.DENY)
            delay(300) // until the page starts loading
            deciding--
        }
    }

    private fun connect(port: WebExtension.Port, top: Boolean) {
        port.setDelegate(object : WebExtension.PortDelegate {
            override fun onPortMessage(message: Any, port: WebExtension.Port) {
                (message as? JSONObject)?.let { replies.remove(it.optInt("id"))?.second?.complete(it) }
            }

            override fun onDisconnect(port: WebExtension.Port) {
                if (page === port) page = null
                frames -= port
                numbers = numbers.filterValues { it !== port }
                // The page left before it answered: nobody waits for it any longer.
                replies.values.filter { it.first === port }.forEach { it.second.complete(JSONObject().put("error", "The page changed meanwhile.")) }
            }
        })
        if (top) page = port else frames += port
    }

    /** The helper that numbered the element [args] name, or the page's own. */
    private fun helper(args: JSONObject): WebExtension.Port? {
        val element = args.optInt("element", args.optJSONArray("fields")?.optJSONObject(0)?.optInt("element") ?: 0)
        return numbers.entries.lastOrNull { it.key <= element }?.value ?: page
    }

    /** Sends one command to a [helper] and waits for its answer. */
    private suspend fun ask(helper: WebExtension.Port?, action: String, args: JSONObject): JSONObject {
        checkNotNull(helper) { "There is no page that can be read here. Open another one." }
        val id = ++lastId
        val reply = CompletableDeferred<JSONObject>()
        replies[id] = helper to reply
        helper.postMessage(JSONObject().put("id", id).put("action", action).put("args", args))
        val answer = try {
            // A page that asks the person something stands still until they answer.
            var answer = withTimeoutOrNull(10_000) { reply.await() }
            while (answer == null && prompts.open != null) answer = withTimeoutOrNull(1_000) { reply.await() }
            answer ?: error("The page doesn't answer.")
        } finally {
            replies.remove(id)
        }
        if (!answer.optBoolean("ok")) error(answer.text("error"))
        return answer.optJSONObject("result") ?: JSONObject()
    }

    /** Adds the page as text to [said]: its own from where it is scrolled to, then that of its frames, all numbered in one row. */
    private suspend fun describe(said: JSONObject): JSONObject {
        val top = page
        val look = runCatching { ask(top, "look", JSONObject()) }.getOrElse {
            return said.put("url", address).put("title", title).put("page", if (unreachable) "The page could not be loaded." else if (isPaper()) PAPER else "This page can't be read as text.")
        }
        val owners = linkedMapOf(1 to top!!)
        var next = 1 + look.optInt("count")
        look.remove("count")
        val inside = frames.toList().take(MOST_FRAMES).mapNotNull { frame ->
            val part = runCatching { ask(frame, "frame", JSONObject().put("from", next).put("most", 2_000)) }.getOrNull()?.takeIf { it.text("page").isNotEmpty() } ?: return@mapNotNull null
            owners[next] = frame
            next += part.optInt("count")
            "\n\nInside the page, from ${part.text("host")}:\n${part.text("page")}"
        }
        numbers = owners
        look.keys().forEach { said.put(it, look.get(it)) }
        return said.put("page", look.text("page") + inside.joinToString(""))
    }

    /** Whether this is a PDF, which the engine shows but the helper can't read. It is offered as a file then. */
    private suspend fun isPaper(): Boolean {
        if (runCatching { session.isPdfJs().await() }.getOrDefault(false) != true) return false
        if (paper != address) runCatching { session.pdfFileSaver.save().await() }.onSuccess { paper = address; pages.offered(it) }
        return true
    }

    /**
     * Waits (up to 15 s) until there is a page to read that has stopped changing. A page that is being
     * left doesn't count; pictures and ads that still load don't matter. [moves] says that a new page is
     * expected.
     */
    private suspend fun settle(moves: Boolean) = withTimeoutOrNull(15_000) {
        if (moves) withTimeoutOrNull(1_000) { until { loading || deciding > 0 } }
        while (true) {
            until(::ready)
            val now = page ?: break
            val _ = runCatching { ask(now, "quiet", JSONObject()) }
            if (page === now && ready()) break
        }
    }

    /** Whether nothing newer than what can be read now is on its way. */
    private fun ready() = deciding == 0 && (!loading || (page != null && page !== leaving))

    private suspend fun until(met: () -> Boolean) {
        while (!met()) delay(20)
    }

    /** The page as a small JPEG (base64), the way a person would see it. */
    private suspend fun screenshot(): String = runCatching {
        val shot = capture().await()
        withContext(Dispatchers.Default) { jpeg(shot) }
    }.getOrDefault("")

    @UiThread
    private fun capture() = view?.capturePixels() ?: display?.capturePixels() ?: error(tr("Nothing is drawn yet"))

    private fun attachOffscreen() {
        display = session.acquireDisplay().apply {
            surfaceChanged(GeckoDisplay.SurfaceInfo.Builder(pages.surface).size(pages.size.first, pages.size.second).build())
        }
    }

    private fun detachOffscreen() {
        display?.let {
            it.surfaceDestroyed()
            session.releaseDisplay(it)
        }
        display = null
    }

    companion object {
        /** In a result: what the person must allow first. */
        const val ASK = "ask"

        /** In a step's arguments: what the person allowed. One home network [HOST], one filled-in [FORM], or all [FORMS]. */
        const val GRANTED = "granted"
        const val HOST = "host"
        const val FORM = "form"
        const val FORMS = "forms"

        /** In a step's arguments: more steps follow for the same page. */
        const val MORE = "more"

        /** In a result: the page is another one, so the steps that were to follow no longer fit. */
        const val CHANGED = "changed"

        private const val MOST_FRAMES = 5

        /** The steps that lead to another page. */
        private val MOVES = setOf("browser_open", "browser_search", "browser_back")
        private const val PAPER = "This is a PDF. The user is asked whether to keep it; if they do, its text comes as \"file\"."

        @WorkerThread
        private fun jpeg(shot: Bitmap): String = ByteArrayOutputStream().use { out ->
            shot.scale(540, 540 * shot.height / shot.width).compress(Bitmap.CompressFormat.JPEG, 70, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }
    }
}
