@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package app.localchat.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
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

/**
 * One chat's browser page. It is private and has its own cookie jar (its own context id),
 * so chats never see each other's sign-ins. It draws off screen until someone opens the live view.
 * It opens an address on the person's home network, and sends a form, only once they allowed it.
 */
class Tab(context: Context, private val runtime: GeckoRuntime, chat: String, helper: WebExtension) {
    var title by mutableStateOf("")
        private set
    var address by mutableStateOf("")
        private set
    var loading by mutableStateOf(false)
        private set

    /** What the model did last, in plain words, for the live view. */
    var step by mutableStateOf("")
        private set

    val session = GeckoSession(GeckoSessionSettings.Builder().usePrivateMode(true).contextId("chat-$chat").build())

    private val size = context.resources.displayMetrics.let { it.widthPixels to it.heightPixels }
    private val offscreen = ImageReader.newInstance(size.first, size.second, PixelFormat.RGBA_8888, 2).apply {
        setOnImageAvailableListener({ it.acquireLatestImage()?.close() }, Handler(Looper.getMainLooper()))
    }
    private var display: GeckoDisplay? = null
    private var view: GeckoView? = null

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

    /** Home network hosts the person allowed; forgotten when the browser closes. */
    private val allowed = mutableSetOf<String>()

    /** The home network address a page or the model wanted, that nobody allowed yet. */
    private var refused: String? = null

    /** Addresses being looked up before they may load, and whether the model is acting now. */
    private var deciding = 0
    private var acting = false

    /** Whether the page asked for last couldn't be loaded. */
    private var unreachable = false

    init {
        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                loading = true
                leaving = page
                address = url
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
        }
        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            // Only web pages: no file:, intent:, about: or other app addresses.
            override fun onLoadRequest(session: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny> =
                if (isWeb(request.uri)) decide(request.uri, byPerson = request.hasUserGesture && !acting) { refused = request.uri } else GeckoResult.deny()

            // A page can't show a home address inside itself either.
            override fun onSubframeLoadRequest(session: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny> =
                if (isWeb(request.uri)) decide(request.uri) else GeckoResult.allow()

            // The engine shows a page of its own then, which the helper can't read.
            override fun onLoadError(session: GeckoSession, uri: String?, error: WebRequestError): GeckoResult<String>? {
                unreachable = true
                return null
            }

            // Pop-ups and new windows open in this same tab instead.
            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                if (isWeb(uri)) session.loadUri(uri)
                return null
            }
        }
        session.webExtensionController.setMessageDelegate(helper, object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) = connect(port, port.sender.isTopLevel)
        }, "browser")
        session.open(runtime)
        attachOffscreen()
    }

    /**
     * Carries out one of the model's browser tools and returns what happened and the page as text.
     * Problems come back as "error" text the model can act on. What only the person may allow isn't
     * done: it comes back as [ASK], and is tried again with their yes in [GRANTED]. When [MORE] steps
     * follow for the same page, it is described only if this one led elsewhere, which is [CHANGED] then.
     */
    suspend fun act(tool: String, args: JSONObject): JSONObject {
        if (!session.isOpen) session.open(runtime) // after a page crash
        args.optJSONObject(GRANTED)?.text(HOST)?.takeIf(String::isNotEmpty)?.let(allowed::add)
        if (tool == "browser_picture") return JSONObject().put("done", tr("Looked at a picture of the page")).put("screenshot", screenshot())
        val before = page
        refused = null
        acting = true
        val done = try {
            runCatching {
                when (tool) {
                    "browser_open" -> webAddress(args.text("url")).let { unreachable = false; session.loadUri(it); tr("Opened {}", it.toUri().host) }
                    "browser_back" -> tr("Went back").also { unreachable = false; session.goBack() }
                    "browser_look" -> tr("Looked at the page")
                    else -> ask(helper(args), tool.removePrefix("browser_"), args).let { it.optJSONObject(ASK)?.let(::waiting)?.let { ask -> return ask } ?: it.text("done") }
                }
            }.also { settle(moves = tool == "browser_open" || tool == "browser_back") }
        } finally {
            acting = false
        }
        refused?.let { return waiting(JSONObject().put("url", it).put("host", it.toUri().host)) }
        step = done.getOrElse { tr("Couldn't do that") }
        val said = JSONObject().putOpt("done", done.getOrNull()).putOpt("error", done.exceptionOrNull()?.message)
        if (args.optBoolean(MORE) && done.isSuccess && page != null && page === before && page !== leaving) return said
        return describe(said).put(CHANGED, args.optBoolean(MORE))
    }

    /** Shows the page in the live view; the off-screen copy pauses meanwhile. */
    fun show(on: GeckoView) {
        detachOffscreen()
        view = on.apply { setSession(this@Tab.session) }
    }

    /** Back to drawing off screen when the live view closes. */
    fun hide(from: GeckoView) {
        if (view !== from) return
        from.releaseSession()
        view = null
        if (session.isOpen) attachOffscreen()
    }

    fun close() {
        scope.cancel()
        view?.releaseSession()
        detachOffscreen()
        session.close()
        offscreen.close()
    }

    /** The result of a step that waits for the person to allow [ask]. */
    private fun waiting(ask: JSONObject): JSONObject {
        step = tr("Waiting for your answer in the chat")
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
            val home = host !in allowed && HomeNetwork.has(host)
            if (home && byPerson) allowed += host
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
            withTimeoutOrNull(10_000) { reply.await() } ?: error("The page doesn't answer.")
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
            return said.put("url", address).put("title", title).put("page", if (unreachable) "The page could not be loaded." else "This page can't be read as text.")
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
            runCatching { ask(now, "quiet", JSONObject()) }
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
            surfaceChanged(GeckoDisplay.SurfaceInfo.Builder(offscreen.surface).size(size.first, size.second).build())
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

        @WorkerThread
        private fun jpeg(shot: Bitmap): String = ByteArrayOutputStream().use { out ->
            shot.scale(540, 540 * shot.height / shot.width).compress(Bitmap.CompressFormat.JPEG, 70, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }

        private fun isWeb(uri: String) = uri.toUri().scheme in setOf("http", "https")

        /**
         * Adds https:// when the model leaves it out; anything but a web address is refused. A backslash
         * counts as a slash, as browsers read it, so everyone agrees on which host is meant.
         */
        private fun webAddress(text: String) = text.trim().replace('\\', '/').let { if ("://" in it) it else "https://$it" }.also {
            require(isWeb(it)) { tr("Only web addresses (http or https) can be opened.") }
        }
    }
}
