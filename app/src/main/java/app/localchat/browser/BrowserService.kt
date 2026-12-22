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
        stopSelf()
        Handler(Looper.getMainLooper()).post { Process.killProcess(Process.myPid()) }
        return false
    }

    private fun handle(what: Int, data: Bundle, replyTo: Messenger?) {
        val chat = data.getString(CHAT).orEmpty()
        when (what) {
            CLOSE -> Engine.close(chat)
            ACT -> scope.launch {
                val tool = data.getString(TOOL).orEmpty()
                val result = runCatching {
                    // No tool just opens the chat's tab, so the live view has a page to show.
                    Engine.tab(this@BrowserService, chat).let { tab ->
                        if (tool.isEmpty()) JSONObject().put("problems", JSONArray(Engine.problems)) else tab.act(tool, JSONObject(data.getString(ARGS) ?: "{}"))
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
        const val CHAT = "chat"
        const val TOOL = "tool"
        const val ARGS = "args"
        const val REQUEST = "request"
        const val RESULT = "result"
    }
}
