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
    private var bound = false
    private var service = CompletableDeferred<Messenger>()
    private val waiting = mutableMapOf<Int, CompletableDeferred<JSONObject>>()
    private var lastId = 0

    private val replies = Messenger(Handler(Looper.getMainLooper()) { message ->
        message.data.let { waiting.remove(it.getInt(BrowserService.REQUEST))?.complete(JSONObject(it.getString(BrowserService.RESULT) ?: "{}")) }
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
        }
    }

    /** Opens the chat's tab (starting the engine if needed). */
    suspend fun open(chat: String) = act(chat, "", JSONObject())

    /** Runs one browser tool in the chat's tab and returns its result. */
    suspend fun act(chat: String, tool: String, args: JSONObject): JSONObject {
        if (!bound) bound = context.bindService(Intent(context, BrowserService::class.java), connection, Context.BIND_AUTO_CREATE)
        val target = withTimeout(30_000) { service.await() }
        val id = ++lastId
        val answer = CompletableDeferred<JSONObject>().also { waiting[id] = it }
        target.send(message(BrowserService.ACT, chat).apply {
            data.putString(BrowserService.TOOL, tool)
            data.putString(BrowserService.ARGS, args.toString())
            data.putInt(BrowserService.REQUEST, id)
            replyTo = replies
        })
        return try {
            withTimeout(90_000) { answer.await() }
        } finally {
            waiting.remove(id)
        }
    }

    /** Closes the chat's tab; with [last], lets go of the browser so its process ends. */
    fun close(chat: String, last: Boolean) {
        if (service.isCompleted) runCatching { service.getCompleted().send(message(BrowserService.CLOSE, chat)) }
        if (last && bound) {
            context.unbindService(connection)
            bound = false
            service = CompletableDeferred()
        }
    }

    private fun message(what: Int, chat: String) = Message.obtain(null, what).apply { data = Bundle().apply { putString(BrowserService.CHAT, chat) } }
}
