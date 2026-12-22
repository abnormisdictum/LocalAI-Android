package app.localchat.create

import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.net.toUri
import app.localchat.MainActivity
import app.localchat.R
import app.localchat.chat.VoiceRecorder
import app.localchat.chat.stamp
import app.localchat.core.LastingService
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.tr
import app.localchat.talk.Mic
import java.io.File
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/** Recording a meeting: whether one is going on ([since], 0 when not), and what was recorded and not yet written down. */
object Meeting {
    private val start = MutableStateFlow(0L)
    val since: StateFlow<Long> get() = start

    /** Recordings wait here until the server has them, however often the app is closed meanwhile. */
    private fun folder(context: Context) = File(context.filesDir, "meetings").apply { mkdirs() }

    fun waiting(context: Context): List<File> = if (start.value > 0) emptyList() else folder(context).listFiles().orEmpty().filter { it.length() > 0 }.sortedByDescending(File::lastModified)

    /** Callers check the microphone permission first. */
    fun record(context: Context) = LastingService.run(context, MeetingService::class.java, wanted = true)

    fun finish(context: Context) = LastingService.run(context, MeetingService::class.java, wanted = false)

    internal fun recording(context: Context) = File(folder(context), "Meeting ${stamp()}.m4a")

    internal fun changed(since: Long) {
        start.value = since
    }

    /** Deletes the recording at [address], when it is one of these: the server keeps it now. */
    fun sent(context: Context, address: String) {
        val file = address.toUri().path?.let(::File) ?: return
        if (file.parentFile == folder(context)) file.delete()
    }
}

/** Records with the screen off, until told to stop. */
class MeetingService : LastingService(5, R.drawable.ic_notification, Triple("meeting", tr("Recording a meeting"), tr("Stays while the app records a meeting. Silent."))) {
    private var recorder: VoiceRecorder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) stopSelf()
        else if (recorder == null && show(
                notification(
                    tr("Recording a meeting"), tr("Tell everyone that you record."),
                    Intent(this, MainActivity::class.java).setAction(MainActivity.OPEN).putExtra(MainActivity.PAGE, Page(Place.MAKE, Order(Craft.WRITE).json()).write()), tr("Stop") to action(STOP),
                ),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0,
            )
        ) scope.launch {
            Mic.use {
                try {
                    recorder = VoiceRecorder(this@MeetingService, Meeting.recording(this@MeetingService))
                    Meeting.changed(System.currentTimeMillis())
                    awaitCancellation()
                } finally {
                    recorder?.finish()
                    Meeting.changed(0)
                }
            }
        }
        return START_NOT_STICKY
    }

    private companion object {
        const val STOP = "stop"
    }
}
