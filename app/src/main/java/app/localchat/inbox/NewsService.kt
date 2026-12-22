package app.localchat.inbox

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import app.localchat.MainActivity
import app.localchat.R
import app.localchat.chat.ChatEvent
import app.localchat.chat.ChatFeed
import app.localchat.chat.Chats
import app.localchat.core.Errors
import app.localchat.core.Http
import app.localchat.core.ServerConfig
import app.localchat.core.ServerError
import app.localchat.settings.Settings
import java.io.IOException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Keeps one connection to the server's inbox open while the app is away, so the server's news arrives
 * the moment it happens: no polling, and no push service in between. Android asks for a permanent
 * notification in return, which says whether the connection stands. Replies the person left are
 * followed the same way, each on its chat's own stream, until they are done.
 */
class NewsService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> stopSelf() })
    private val alerts by lazy { Alerts.of(this) }

    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { MailFeed.online.trySend(Unit) }
    }

    /** Keeps the phone awake just while an event is read and shown. */
    private val awake by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "localai:news").apply { setReferenceCounted(false) } }
    private var running = false
    private var state = "Connecting"

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!show()) return START_NOT_STICKY
        if (intent?.action == OFF) return START_NOT_STICKY.also { alerts.turn(false) }
        if (!running) {
            running = true
            getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(network)
            val config = Settings(this).load()
            scope.launch { inbox(config) }
            scope.launch { alerts.awaited.collectLatest { chats -> coroutineScope { chats.forEach { launch { reply(Http(config), it) } } } } }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        if (running) getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(network)
        scope.cancel()
        if (awake.isHeld) awake.release()
        super.onDestroy()
    }

    private suspend fun inbox(config: ServerConfig): Unit = MailFeed.of(config).collect { signal ->
        when (signal) {
            MailSignal.Reading -> awake.acquire(AWAKE_MS)
            is MailSignal.Now -> {
                show("Connected to your server")
                alerts.arrived(signal.mail)
                awake.release()
            }
            is MailSignal.Down -> {
                show("Not connected. " + Errors.plain(signal.why))
                awake.release()
            }
        }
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

    private fun show(state: String) {
        if (state == this.state) return
        this.state = state
        show()
    }

    /** Puts the service in the foreground, saying its [state]; false (and stopped) when Android won't allow it now. */
    private fun show(): Boolean = runCatching {
        ServiceCompat.startForeground(this, ID, notification(), if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
    }.onFailure { stopSelf() }.isSuccess

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Connection to your server", NotificationManager.IMPORTANCE_MIN).apply {
                description = "Stays while notifications are on, so your server can reach this phone at once. Silent."
                setShowBadge(false)
            },
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(state)
            .setContentText("Kept open so news and replies arrive at once.")
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).setAction(MainActivity.OPEN), PendingIntent.FLAG_IMMUTABLE))
            .addAction(0, "Turn off", PendingIntent.getService(this, 0, Intent(this, NewsService::class.java).setAction(OFF), PendingIntent.FLAG_IMMUTABLE))
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .build()
    }

    /** Android tells that the phone has started, or that the app was updated: the connection opens again. */
    class Starter : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) sync(context)
        }
    }

    companion object {
        private const val ID = 3
        private const val OFF = "off"
        private const val CHANNEL = "connection"

        /** The longest one event may keep the phone awake. */
        private const val AWAKE_MS = 15_000L
        private const val RETRY_MS = 5_000L

        /** Opens or closes the connection, as the person's choice and Android's permission say. */
        fun sync(context: Context) {
            val intent = Intent(context, NewsService::class.java)
            val alerts = Alerts.of(context)
            val wanted = alerts.on && alerts.allowed && Settings(context).load().baseUrl.isNotBlank()
            // Android may refuse to start it from the background; it then starts the next time the app opens.
            if (wanted) runCatching { context.startForegroundService(intent) } else context.stopService(intent)
        }

        /** Connects afresh, to another server or with another key. */
        fun restart(context: Context) {
            context.stopService(Intent(context, NewsService::class.java))
            sync(context)
        }
    }
}
