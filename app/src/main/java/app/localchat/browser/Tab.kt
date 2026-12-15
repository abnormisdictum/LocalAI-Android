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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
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
import java.io.ByteArrayOutputStream

/**
 * One chat's browser page. It is private and has its own cookie jar (its own context id),
 * so chats never see each other's sign-ins. It draws off screen until someone opens the live view.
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
    private var page = CompletableDeferred<WebExtension.Port>()
    private val replies = mutableMapOf<Int, CompletableDeferred<JSONObject>>()
    private var lastId = 0

    init {
        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                loading = true
                address = url
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                loading = false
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
                if (isWeb(request.uri)) GeckoResult.allow() else GeckoResult.deny()

            // Pop-ups and new windows open in this same tab instead.
            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                if (isWeb(uri)) session.loadUri(uri)
                return null
            }
        }
        session.webExtensionController.setMessageDelegate(helper, object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) = connect(port)
        }, "browser")
        session.open(runtime)
        attachOffscreen()
    }

    /**
     * Carries out one of the model's browser tools and returns what happened, the page as text,
     * and a small screenshot. Problems come back as "error" text the model can act on.
     */
    suspend fun act(tool: String, args: JSONObject): JSONObject {
        if (!session.isOpen) session.open(runtime) // after a page crash
        val done = runCatching {
            when (tool) {
                "browser_open" -> webAddress(args.optString("url")).let { session.loadUri(it); "Opened ${it.toUri().host}" }
                "browser_back" -> "Went back".also { session.goBack() }
                "browser_look" -> "Looked at the page"
                else -> ask(tool.removePrefix("browser_"), args).optString("done")
            }
        }
        step = done.getOrElse { "Couldn't do that" }
        settle()
        val result = runCatching { ask("look", JSONObject()) }.getOrElse { JSONObject().put("url", address).put("title", title) }
        done.exceptionOrNull()?.let { result.put("error", it.message) } ?: result.put("done", done.getOrThrow())
        return result.put("screenshot", screenshot())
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
        view?.releaseSession()
        detachOffscreen()
        session.close()
        offscreen.close()
    }

    private fun connect(port: WebExtension.Port) {
        port.setDelegate(object : WebExtension.PortDelegate {
            override fun onPortMessage(message: Any, port: WebExtension.Port) {
                (message as? JSONObject)?.let { replies.remove(it.optInt("id"))?.complete(it) }
            }

            override fun onDisconnect(port: WebExtension.Port) {
                if (page.isCompleted && page.getCompleted() === port) page = CompletableDeferred()
            }
        })
        if (page.isCompleted) page = CompletableDeferred()
        page.complete(port)
    }

    /** Sends one command to the helper inside the page and waits for its answer. */
    private suspend fun ask(action: String, args: JSONObject): JSONObject {
        val port = withTimeout(15_000) { page.await() }
        val id = ++lastId
        val reply = CompletableDeferred<JSONObject>().also { replies[id] = it }
        port.postMessage(JSONObject().put("id", id).put("action", action).put("args", args))
        val answer = try {
            withTimeout(15_000) { reply.await() }
        } finally {
            replies.remove(id)
        }
        if (!answer.optBoolean("ok")) error(answer.optString("error"))
        return answer.optJSONObject("result") ?: JSONObject()
    }

    /** Gives the page a moment to react, then waits (up to 15 s) for any loading to finish. */
    private suspend fun settle() {
        delay(600)
        withTimeoutOrNull(15_000) { while (loading) delay(200) }
    }

    /** The page as a small JPEG (base64), the way a person would see it. */
    private suspend fun screenshot(): String = runCatching {
        val shot = capture().await()
        withContext(Dispatchers.Default) { jpeg(shot) }
    }.getOrDefault("")

    @UiThread
    private fun capture() = view?.capturePixels() ?: display?.capturePixels() ?: error("Nothing is drawn yet")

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

    private companion object {
        @WorkerThread
        fun jpeg(shot: Bitmap): String = ByteArrayOutputStream().use { out ->
            shot.scale(540, 540 * shot.height / shot.width).compress(Bitmap.CompressFormat.JPEG, 70, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }

        fun isWeb(uri: String) = uri.toUri().scheme in setOf("http", "https")

        /** Adds https:// when the model leaves it out; anything but a web address is refused. */
        fun webAddress(text: String) = text.trim().let { if ("://" in it) it else "https://$it" }.also {
            require(isWeb(it)) { "Only web addresses (http or https) can be opened." }
        }
    }
}
