package app.localchat.ui

import android.app.Application
import android.content.ComponentName
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import app.localchat.browser.BrowserService
import org.json.JSONObject
import org.robolectric.Shadows.shadowOf

/** Stands in for the browser's process: notes each step it is asked for and answers with [act]. */
class FakeBrowser(app: Application, private val act: (tool: String, args: JSONObject) -> JSONObject) {
    val steps = mutableListOf<Pair<String, JSONObject>>()

    private val door = Messenger(Handler(Looper.getMainLooper()) { message ->
        val data = Bundle(message.data)
        if (message.what == BrowserService.ACT) {
            val tool = data.getString(BrowserService.TOOL).orEmpty()
            val args = JSONObject(data.getString(BrowserService.ARGS) ?: "{}")
            steps += tool to args
            val result = if (tool.isEmpty()) JSONObject() else act(tool, args)
            message.replyTo.send(Message.obtain(null, BrowserService.ACT).apply {
                this.data = Bundle().apply {
                    putInt(BrowserService.REQUEST, data.getInt(BrowserService.REQUEST))
                    putString(BrowserService.RESULT, result.toString())
                }
            })
        }
        true
    })

    init {
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(app, BrowserService::class.java), door.binder)
    }
}
