@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package app.localchat.browser

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import app.localchat.core.tr
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

/**
 * The chat screen's line to the browser process. It binds only while some chat has the browser
 * open; letting go of the last one ends that process. Call it from the main thread.
 */
class BrowserLink(private val context: Context) {
    /** Hears what happens in the browser without the model: [BrowserService.STOP], [BrowserService.HOLD], [BrowserService.FILE] or [BrowserService.KEEP], in which tab, whether it is on, and its details. */
    var onNews: (what: Int, tab: String, on: Boolean, details: JSONObject) -> Unit = { _, _, _, _ -> }

    /** Where to search, as the person chose. */
    var search: () -> SearchEngine = { SearchEngine.DUCKDUCKGO }

    /** Hears that the browser's process died. */
    var onDied: () -> Unit = {}

    private var bound = false
    private var service = CompletableDeferred<Messenger>()
    private val waiting = mutableMapOf<Int, CompletableDeferred<JSONObject>>()
    private var lastId = 0

    private val replies = Messenger(Handler(Looper.getMainLooper()) { message ->
        val data = message.data
        if (message.what != BrowserService.ACT) onNews(message.what, data.getString(BrowserService.CHAT).orEmpty(), data.getBoolean(BrowserService.ON), JSONObject(data.getString(BrowserService.ARGS) ?: "{}"))
        else data.let { waiting.remove(it.getInt(BrowserService.REQUEST))?.complete(JSONObject(it.getString(BrowserService.RESULT) ?: "{}")) }
        true
    })

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service.complete(Messenger(binder))
        }

        // The browser process died (it restarts on its own); unfinished steps fail instead of hanging.
        override fun onServiceDisconnected(name: ComponentName?) {
            service = CompletableDeferred()
            waiting.values.forEach { it.complete(JSONObject().put("error", tr("The browser stopped unexpectedly."))) }
            waiting.clear()
            onDied()
        }
    }

    /** Opens the chat's tab (starting the engine if needed). */
    suspend fun open(chat: String) = act(chat, "", JSONObject())

    /** Runs one browser tool in the chat's tab and returns its result. */
    suspend fun act(chat: String, tool: String, args: JSONObject, step: String = ""): JSONObject {
        if (!bound) bound = context.bindService(Intent(context, BrowserService::class.java), connection, Context.BIND_AUTO_CREATE)
        val target = withTimeout(30_000) { service.await() }
        val id = ++lastId
        val answer = CompletableDeferred<JSONObject>().also { waiting[id] = it }
        target.send(message(BrowserService.ACT, chat).apply {
            data.putString(BrowserService.TOOL, tool)
            data.putString(BrowserService.ARGS, args.toString())
            data.putInt(BrowserService.REQUEST, id)
            data.putString(BrowserService.STEP, step)
            data.putString(BrowserService.SEARCH, search().name)
            replyTo = replies
        })
        return try {
            withTimeout(STEP_MS) { answer.await() }
        } finally {
            waiting.remove(id)
        }
    }

    /** Tells the chat's tab that the model starts to work, or is done. */
    fun work(chat: String, on: Boolean) = tell(message(BrowserService.WORK, chat).apply { data.putBoolean(BrowserService.ON, on) })

    private fun tell(message: Message) {
        if (service.isCompleted) { val _ = runCatching { service.getCompleted().send(message) } }
    }

    /** Closes the chat's tab; with [last], lets go of the browser so its process ends. */
    fun close(chat: String, last: Boolean) {
        tell(message(BrowserService.CLOSE, chat))
        if (last && bound) {
            context.unbindService(connection)
            bound = false
            service = CompletableDeferred()
        }
    }

    private fun message(what: Int, chat: String) = Message.obtain(null, what).apply { data = Bundle().apply { putString(BrowserService.CHAT, chat) } }

    private companion object {
        /** The longest one step may take; the person may have to answer the page meanwhile. */
        const val STEP_MS = 600_000L
    }
}
