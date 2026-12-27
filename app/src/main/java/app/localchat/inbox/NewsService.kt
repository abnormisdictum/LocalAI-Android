package app.localchat.inbox

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.PowerManager
import app.localchat.MainActivity
import app.localchat.R
import app.localchat.chat.Chat
import app.localchat.chat.ChatEvent
import app.localchat.chat.ChatFeed
import app.localchat.chat.Chats
import app.localchat.core.Errors
import app.localchat.core.Http
import app.localchat.core.LastingService
import app.localchat.core.Route
import app.localchat.core.ServerConfig
import app.localchat.core.ServerError
import app.localchat.core.optional
import app.localchat.core.tr
import app.localchat.settings.Settings
import app.localchat.talk.TalkStore
import app.localchat.talk.calls
import java.io.IOException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.json.JSONException

/**
 * Keeps one connection to the server's inbox open while the app is away, so the server's news arrives
 * the moment it happens: no polling, and no push service in between. Android asks for a permanent
 * notification in return, which says whether the connection stands. Replies the person left are
 * followed the same way, each on its chat's own stream, until they are done.
 */
class NewsService : LastingService(3, R.drawable.ic_notification, Triple("connection", tr("Connection to your server"), tr("Stays while notifications are on, so your server can reach this phone at once. Silent."))) {
    private val alerts by lazy { Alerts.of(this) }

    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { MailFeed.online.trySend(Unit) }
    }

    /** Keeps the phone awake just while an event is read and shown. */
    private val awake by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "localai:news").apply { setReferenceCounted(false) } }
    private var running = false
    private var state = tr("Connecting")

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!show()) return START_NOT_STICKY
        if (intent?.action == OFF) return START_NOT_STICKY.also { alerts.turn(false) }
        if (!running) {
            running = true
            Route.watch(this)
            getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(network)
            val config = Settings(this).load()
            scope.launch { inbox(config) }
            scope.launch { alerts.awaited.collectLatest { chats -> coroutineScope { chats.forEach { launch { reply(Http(config), it) } } } } }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        if (running) getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(network)
        if (awake.isHeld) awake.release()
        super.onDestroy()
    }

    private suspend fun inbox(config: ServerConfig): Unit = MailFeed.of(config).collect { signal ->
        when (signal) {
            MailSignal.Reading -> awake.acquire(AWAKE_MS)
            is MailSignal.Now -> {
                say(tr("Connected to your server"))
                alerts.arrived(signal.mail, calls(config, signal.mail))
                awake.release()
            }
            is MailSignal.Down -> {
                say(tr("Not connected.") + " " + Errors.plain(signal.why))
                awake.release()
            }
        }
    }

    /** What in [mail] an agent wants to talk about. When the server can't say, it is told as any other news. */
    private suspend fun calls(config: ServerConfig, mail: Mail): Map<News, Chat> = try {
        optional(emptyMap()) { Http(config).calls(alerts.unheard(mail), TalkStore.of(this).callers(TalkStore.server(config))) }
    } catch (_: IOException) {
        emptyMap()
    } catch (_: JSONException) {
        emptyMap()
    }

    /** Follows chat [id] until its reply is done, then shows it. */
    private suspend fun reply(http: Http, id: String) {
        while (true) {
            try {
                return ChatFeed.of(http, id).collect { event ->
                    if (event is ChatEvent.TurnEnd || event is ChatEvent.Connected) {
                        awake.acquire(AWAKE_MS)
                        val chat = Chats.get(http, id)
                        // Connected: the reply may have ended before anyone listened.
                        if (event is ChatEvent.TurnEnd || !chat.running) alerts.replied(chat, Chats.lines(http, id))
                    }
                }
            } catch (failure: IOException) {
                if (failure is ServerError && failure.code in 400..499) return alerts.forget(id) // the chat is gone, or not this person's any more
                delay(RETRY_MS) // the network went just as the reply was read
            }
        }
    }

    private fun say(state: String) {
        if (state == this.state) return
        this.state = state
        show()
    }

    /** Says how the connection stands; false when Android won't allow it. */
    private fun show() = show(
        notification(state, tr("Kept open so news and replies arrive at once."), Intent(this, MainActivity::class.java).setAction(MainActivity.OPEN), tr("Turn off") to action(OFF)),
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
    )

    /** Android tells that the phone has started, or that the app was updated: the connection opens again. */
    class Starter : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) sync(context)
        }
    }

    companion object {
        private const val OFF = "off"

        /** The longest one event may keep the phone awake. */
        private const val AWAKE_MS = 15_000L
        private const val RETRY_MS = 5_000L

        /** Opens or closes the connection, as the person's choice and Android's permission say. */
        fun sync(context: Context) {
            val alerts = Alerts.of(context)
            val wanted = alerts.on && alerts.allowed && Settings(context).load().baseUrl.isNotBlank()
            run(context, NewsService::class.java, wanted)
        }

        /** Connects afresh, to another server or with another key. */
        fun restart(context: Context) {
            run(context, NewsService::class.java, wanted = false)
            sync(context)
        }
    }
}
