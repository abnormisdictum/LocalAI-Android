package app.localchat.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * Work that goes on while the app is away. Android asks for a permanent notification in return: a
 * silent one, in the channel [channel] (its id, name and what it is for). The work runs in [scope]; a
 * failure nobody expected ends the service rather than the app.
 */
abstract class LastingService(private val id: Int, @param:DrawableRes private val icon: Int, private val channel: Triple<String, String, String>) : Service() {
    protected val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, _ -> stopSelf() })

    override fun onBind(intent: Intent?) = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /** Puts the service in the foreground as Android's [type], under [notification]; false (and stopped) when Android won't allow it now. */
    protected fun show(notification: Notification, type: Int): Boolean =
        runCatching { ServiceCompat.startForeground(this, id, notification, type) }.onFailure { stopSelf() }.isSuccess

    /** The permanent notification: [title] and [text], leading to [page], with [actions]; [more] adds to it. */
    protected fun notification(title: String, text: String, page: Intent, vararg actions: Pair<String, PendingIntent>, more: NotificationCompat.Builder.() -> Unit = {}): Notification {
        val (key, name, purpose) = channel
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(key, name, NotificationManager.IMPORTANCE_MIN).apply {
                description = purpose
                setShowBadge(false)
            },
        )
        return NotificationCompat.Builder(this, key)
            .setSmallIcon(icon)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(PendingIntent.getActivity(this, id, page, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .apply { actions.forEach { (label, action) -> addAction(0, label, action) } }
            .apply(more)
            .build()
    }

    /** Tells this service to do [name], from a notification. */
    protected fun action(name: String): PendingIntent = PendingIntent.getService(this, name.hashCode(), Intent(this, javaClass).setAction(name), PendingIntent.FLAG_IMMUTABLE)

    companion object {
        /** Starts [service] when it is [wanted], and stops it otherwise. Android may refuse a start from the background: it then starts the next time the app opens. */
        fun run(context: Context, service: Class<out LastingService>, wanted: Boolean, action: String? = null) {
            val intent = Intent(context, service).setAction(action)
            if (wanted) { val _ = runCatching { context.startForegroundService(intent) } } else context.stopService(intent)
        }
    }
}
