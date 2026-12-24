package app.localchat.browser

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import app.localchat.core.tr
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * The browser's door, in its own process (":browser"). The chat screen binds to it while any chat
 * has the browser open; when the last one lets go, every tab closes and the process ends, so the
 * engine is truly unloaded. Not exported: only this app can reach it.
 */
class BrowserService : Service() {
    private val scope = MainScope()
    private val messenger = Messenger(Handler(Looper.getMainLooper()) { message ->
        handle(message.what, Bundle(message.data), message.replyTo)
        true
    })

    override fun onBind(intent: Intent?) = messenger.binder

    override fun onUnbind(intent: Intent?): Boolean {
        Engine.shutdown()
        Handed.clear(this)
        stopSelf()
        Handler(Looper.getMainLooper()).post { Process.killProcess(Process.myPid()) }
        return false
    }

    private fun handle(what: Int, data: Bundle, replyTo: Messenger?) {
        val chat = data.getString(CHAT).orEmpty()
        when (what) {
            CLOSE -> Engine.close(chat)
            WORK -> Engine.tabs[chat]?.work(data.getBoolean(ON))
            ACT -> scope.launch {
                val tool = data.getString(TOOL).orEmpty()
                app = replyTo
                val result = runCatching {
                    // No tool just opens the chat's tab, so the live view has a page to show.
                    Engine.pages(this@BrowserService, chat).let { pages ->
                        data.getString(SEARCH)?.let { pages.search = SearchEngine.named(it) }
                        if (tool.isEmpty()) JSONObject().put("problems", JSONArray(Engine.problems)) else {
                            pages.begin(data.getString(STEP).orEmpty())
                            pages.act(tool, JSONObject(data.getString(ARGS) ?: "{}"))
                        }
                    }
                }.getOrElse { JSONObject().put("error", it.message ?: tr("The browser could not do that.")) }
                replyTo?.send(Message.obtain(null, ACT).apply {
                    this.data = Bundle().apply {
                        putInt(REQUEST, data.getInt(REQUEST))
                        putString(RESULT, result.toString())
                    }
                })
            }
        }
    }

    companion object {
        const val ACT = 1
        const val CLOSE = 2

        /** The model starts or ends its work in a tab ([ON]). */
        const val WORK = 3

        /** From the live view to the app: the person stopped the model, took a tab over ([ON]) or gave it back. */
        const val STOP = 4
        const val HOLD = 5
        const val ON = "on"

        /** From the live view to the app: a page offers a file, described in [ARGS]; the person wants it kept ([ON]) or not. */
        const val FILE = 6
        const val KEEP = 7

        /** From the live view to the app: the person closed the browser. */
        const val END = 8

        /** With [ACT]: what is about to be done, in plain words. */
        const val STEP = "step"

        /** With [ACT]: the name of the [SearchEngine] the person chose. */
        const val SEARCH = "search"
        const val CHAT = "chat"
        const val TOOL = "tool"
        const val ARGS = "args"
        const val REQUEST = "request"
        const val RESULT = "result"

        /** The way back to the app, for what the person does in the live view. */
        private var app: Messenger? = null

        /** Tells the app of [what] happened in the browser of [chat], with its [details]. */
        fun tell(what: Int, chat: String, on: Boolean = false, details: JSONObject = JSONObject()) {
            val _ = runCatching { app?.send(Message.obtain(null, what).apply { data = Bundle().apply { putString(CHAT, chat); putBoolean(ON, on); putString(ARGS, details.toString()) } }) }
        }
    }
}
