package app.localchat.updates

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.IntentCompat
import app.localchat.core.tr
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Has Android replace this app with a newer version of it. When that works, Android ends the app; [state] tells of anything else. */
object Installer {
    /** [busy] while Android works; [why] says what went wrong the last time. */
    data class State(val busy: Boolean = false, val why: String = "")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val now = MutableStateFlow(State())
    val state: StateFlow<State> get() = now

    fun install(context: Context, apk: File) {
        if (!now.compareAndSet(now.value.copy(busy = false), State(busy = true))) return
        val app = context.applicationContext
        scope.launch {
            val installer = app.packageManager.packageInstaller
            try {
                installer.mySessions.forEach { installer.abandonSession(it.sessionId) } // left from a try that never ended
                installer.openSession(installer.createSession(wish(app, apk))).use { session ->
                    session.openWrite("app", 0, apk.length()).use { to ->
                        apk.inputStream().use { it.copyTo(to) }
                        session.fsync(to)
                    }
                    session.commit(answer(app))
                }
            } catch (problem: IOException) {
                now.value = State(why = failed(problem.message))
            } catch (problem: SecurityException) {
                now.value = State(why = failed(problem.message))
            }
        }
    }

    /** From Android 12 on, the person's tap in the app is enough; before that Android asks once more. */
    private fun wish(app: Context, apk: File) = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
        setAppPackageName(app.packageName)
        setSize(apk.length())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
    }

    /** Where Android sends how it goes. Android fills it in, so it can't be immutable; only [UpdateReceiver] gets it. */
    private fun answer(app: Context) = PendingIntent.getBroadcast(
        app, 0, Intent(app, UpdateReceiver::class.java).setAction(UpdateReceiver.ANSWER),
        PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0,
    ).intentSender

    /** What Android says of the installation. */
    fun answered(context: Context, answer: Intent) {
        val message = answer.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        now.value = when (answer.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> State().also {
                IntentCompat.getParcelableExtra(answer, Intent.EXTRA_INTENT, Intent::class.java)?.let { ask -> context.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> State() // the person said no
            PackageInstaller.STATUS_FAILURE_STORAGE -> State(why = tr("There is not enough free space on this phone."))
            else -> State(why = failed(message))
        }
    }

    private fun failed(message: String?) = tr("Android refused the update: {}", message ?: tr("Something went wrong."))
}

/** Hears from Android how an installation goes, and that the app was replaced by a newer version. Not open to other apps. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ANSWER -> Installer.answered(context, intent)
            Intent.ACTION_MY_PACKAGE_REPLACED -> Updates(context).arrived()?.let(UpdateNotes(context)::updated)
        }
    }

    companion object {
        const val ANSWER = "app.localchat.action.INSTALL_ANSWER"
    }
}
