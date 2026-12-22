package app.localchat.create

import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import androidx.compose.foundation.layout.size
import app.localchat.MainActivity
import app.localchat.R
import app.localchat.chat.pending
import app.localchat.core.Errors
import app.localchat.core.Http
import app.localchat.core.LastingService
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.tr
import app.localchat.inbox.Alerts
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** An [order] being made since [started]: [made] once it is done, or why it isn't ([failed]). */
data class Making(val id: String, val order: Order, val server: Http, val started: Long = System.currentTimeMillis(), val made: List<String> = emptyList(), val failed: Throwable? = null) {
    val going get() = made.isEmpty() && failed == null
}

/** What is being made, and was since the app started. The work itself goes on in [WorkshopService], so the person can leave the app. */
object Workshop {
    private val all = MutableStateFlow(emptyList<Making>())
    val makings: StateFlow<List<Making>> get() = all

    fun start(context: Context, http: Http, order: Order): String {
        val making = Making(UUID.randomUUID().toString(), order.seeded(), http)
        all.update { it + making }
        LastingService.run(context, WorkshopService::class.java, wanted = true)
        return making.id
    }

    /** Stops [id]: the connection closes, which tells the server that nobody waits for it any more. */
    fun stop(id: String) = change(id) { null }

    fun change(id: String, next: (Making) -> Making?) = all.update { list -> list.mapNotNull { if (it.id == id) next(it) else it } }
}

/** Waits for the server to make what was ordered, one connection each, and tells when it is ready. */
class WorkshopService : LastingService(4, R.drawable.ic_notification, Triple("making", tr("Being made"), tr("Stays while your server makes a picture, video or sound for you. Silent."))) {
    private val jobs = mutableMapOf<String, Job>()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!say(Workshop.makings.value.filter(Making::going))) return START_NOT_STICKY
        if (jobs.isEmpty()) scope.launch {
            Workshop.makings.collect { all ->
                val going = all.filter(Making::going)
                (jobs.keys - going.map(Making::id).toSet()).forEach { jobs.remove(it)?.cancel() }
                going.filter { it.id !in jobs }.forEach { jobs[it.id] = scope.launch { make(it) } }
                if (going.isEmpty()) stopSelf() else say(going)
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun make(making: Making) {
        val work = File(cacheDir, "workshop/${making.id}").apply { mkdirs() }
        // The phone may sleep while it waits; the answer wakes it, and it must stay awake until all of it is kept.
        val awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "localai:making").apply { acquire(AWAKE_MS) }
        try {
            val made = Studio.make(making.server, making.order, work) { address -> contentResolver.pending(Uri.parse(address)).upload(contentResolver) }
            making.order.files.values.forEach { Meeting.sent(this, it) }
            Workshop.change(making.id) { it.copy(made = made) }
            Alerts.of(this).made(making.order.title(), made.first())
        } catch (stopped: CancellationException) {
            throw stopped
        } catch (failure: Exception) {
            Workshop.change(making.id) { it.copy(failed = failure) }
            Alerts.of(this).made(making.order.title(), null, Errors.plain(failure))
        } finally {
            work.deleteRecursively()
            if (awake.isHeld) awake.release()
        }
    }

    private fun say(going: List<Making>) = show(
        notification(
            if (going.size == 1) tr("Making “{}”", going.single().order.title()) else tr("Making {} things", going.size),
            tr("Your server is at work. You can leave the app."),
            Intent(this, MainActivity::class.java).setAction(MainActivity.OPEN).putExtra(MainActivity.PAGE, Page(Place.CREATE).write()),
        ),
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
    )

    private companion object {
        /** The longest one creation keeps the phone awake. */
        const val AWAKE_MS = 30 * 60 * 1000L
    }
}
