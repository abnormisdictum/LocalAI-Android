package app.localchat.inbox

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.RemoteInput
import app.localchat.chat.Chats
import app.localchat.core.Http
import app.localchat.core.ServerError
import app.localchat.core.tr
import app.localchat.phone.Widget
import app.localchat.settings.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** The buttons of the app's notifications: they answer, mark read or reply without opening the app. Only the app itself can call it. */
class AlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alerts = Alerts.of(context)
        val tag = intent.data?.schemeSpecificPart ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                withTimeout(LONGEST_MS) { act(Http(Settings(context).load()), alerts, tag, intent) }
            } catch (failure: Exception) {
                val answered = failure is ServerError && failure.code == 409
                alerts.result(tag, if (answered) tr("Already answered") else tr("That didn't reach your server"), if (answered) tr("Someone answered first, or it timed out.") else tr("Open the app to try again."))
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun act(http: Http, alerts: Alerts, tag: String, intent: Intent) {
        when (intent.action) {
            ANSWER -> {
                http.answer(Call(intent.getStringExtra(METHOD)!!, intent.getStringExtra(PATH)!!, intent.getStringExtra(JSON)!!))
                alerts.cancel(tag)
                Widget.refresh(alerts.context)
            }
            READ -> {
                http.readNews(intent.getLongExtra(ITEM, 0))
                alerts.cancel(tag)
            }
            DISMISS -> alerts.cancel(tag)
            REPLY -> {
                val words = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(WORDS)?.toString()?.trim().orEmpty()
                val chat = intent.getStringExtra(CHAT)!!
                if (words.isNotEmpty()) Chats.send(http, chat, words)
                alerts.result(tag, if (words.isEmpty()) tr("Nothing was sent") else tr("Sent"), words) // Android shows the reply as on its way until the notification changes
                if (words.isNotEmpty()) alerts.await(alerts.awaited.value + chat)
            }
        }
    }

    companion object {
        /** The field a reply is typed in. */
        const val WORDS = "words"
        private const val ANSWER = "answer"
        private const val READ = "read"
        private const val REPLY = "reply"
        private const val DISMISS = "dismiss"
        private const val METHOD = "method"
        private const val PATH = "path"
        private const val JSON = "json"
        private const val ITEM = "item"
        private const val CHAT = "chat"

        /** Android gives a receiver about ten seconds. */
        private const val LONGEST_MS = 9_000L

        fun answer(context: Context, tag: String, call: Call) =
            button(context, tag, ANSWER, call.path.hashCode()) { putExtra(METHOD, call.method).putExtra(PATH, call.path).putExtra(JSON, call.json) }

        fun read(context: Context, tag: String, item: Long) = button(context, tag, READ) { putExtra(ITEM, item) }

        /** Takes the notification away and leaves what it tells of unread. */
        fun dismiss(context: Context, tag: String) = button(context, tag, DISMISS) { this }

        /** Android puts the typed words into this one, so it can't be fixed; it names this class, so nothing else can get it. */
        fun reply(context: Context, tag: String, chat: String) =
            button(context, tag, REPLY, flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0) { putExtra(CHAT, chat) }

        private fun button(context: Context, tag: String, action: String, code: Int = 0, flags: Int = PendingIntent.FLAG_IMMUTABLE, fill: Intent.() -> Intent) =
            PendingIntent.getBroadcast(context, code, Intent(context, AlertReceiver::class.java).setAction(action).setData(Uri.fromParts("alert", tag, null)).fill(), flags or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
