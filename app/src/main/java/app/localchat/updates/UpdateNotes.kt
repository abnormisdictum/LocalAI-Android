package app.localchat.updates

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import app.localchat.MainActivity
import app.localchat.R
import app.localchat.core.tr

/** The notifications about the app's own updates: there is one at a time. */
class UpdateNotes(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    /** [release] can be installed: at once, or after reading what is new. */
    fun ready(release: Release) = post(
        tr("Version {} is ready", release.version), tr("Updating takes a few seconds and closes the app."), UpdateActivity.intent(context),
        tr("Update") to UpdateActivity.intent(context, install = true), tr("What's new") to UpdateActivity.intent(context),
    )

    /** Android closed the app to replace it, so this is how the person sees that it worked, and the way back. */
    fun updated(version: String) = post(tr("Updated to {}", version), tr("Tap to open the app again."), Intent(context, MainActivity::class.java))

    fun cancel() = manager.cancel(ID)

    private fun post(title: String, text: String, tap: Intent, vararg buttons: Pair<String, Intent>) {
        manager.createNotificationChannel(NotificationChannel(CHANNEL, tr("App updates"), NotificationManager.IMPORTANCE_DEFAULT))
        manager.notify(
            ID,
            NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notification).setContentTitle(title).setContentText(text)
                .setContentIntent(open(tap)).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .apply { buttons.forEach { (label, intent) -> addAction(NotificationCompat.Action.Builder(0, label, open(intent)).setAuthenticationRequired(true).build()) } }
                .build(),
        )
    }

    private fun open(intent: Intent) = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private companion object {
        const val CHANNEL = "app_updates"
        const val ID = 7
    }
}
