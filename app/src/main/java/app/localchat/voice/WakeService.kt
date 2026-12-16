package app.localchat.voice

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import app.localchat.MainActivity
import app.localchat.R
import app.localchat.Settings
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Always listening: hears the wake phrase on this phone and opens a talk. Nothing leaves the phone
 * until the phrase is heard. Android requires a notification while the microphone is in use in the
 * background; it is kept on the quietest channel (no sound, no dot, folded at the bottom).
 */
class WakeService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var listening: Job? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            OFF -> {
                Settings(this).let { it.saveVoice(it.loadVoice().copy(alwaysListen = false)) }
                stopSelf()
                return START_NOT_STICKY
            }
            PAUSE -> pause()
            else -> if (listening == null) listen()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        Engines.idle(keep = false)
        super.onDestroy()
    }

    /** Listens until stopped, stepping aside while a talk has the microphone. */
    private fun listen() {
        val phrase = Settings(this).loadVoice().wakePhrase
        if (!show(notification("Listening for “$phrase”"))) return
        listening = scope.launch {
            val settings = Settings(this@WakeService).loadVoice()
            val models = VoiceModels.folder(this@WakeService, Stage.WAKE)
            val pieces = WakePhrase.pieces(settings.wakePhrase, WakePhrase.scores(models.bytes("bpe.model"))) ?: return@launch stopSelf()
            // Speech to text and the voice stay loaded while listening, so a talk starts at once.
            Engines.get(this@WakeService, Settings(this@WakeService).load(), settings)
            Engines.idle(keep = true)
            WakeWord(models, WakePhrase.keyword(pieces, settings.sensitivity)).use { wake ->
                talkOpen.collectLatest { talking ->
                    if (!talking) microphone().collect { frame -> if (wake.heard(frame)) AssistantService.talk() }
                }
            }
        }
    }

    /** Stops listening for an hour, then starts again by itself. */
    private fun pause() {
        listening?.cancel()
        listening = null
        val until = LocalTime.now().plusHours(1).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
        show(notification("Paused until $until"))
        scope.launch {
            delay(3_600_000)
            listen()
        }
    }

    /** Puts the service in the foreground with [notification]; false (and stopped) when Android won't allow it now. */
    private fun show(notification: Notification): Boolean = runCatching {
        ServiceCompat.startForeground(this, ID, notification, if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
    }.onFailure { stopSelf() }.isSuccess

    private fun notification(title: String): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Always listening", NotificationManager.IMPORTANCE_MIN).apply {
                description = "Shown while the app listens for your wake phrase. Silent, and never a dot on the app icon."
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
            },
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_listening)
            .setContentTitle(title)
            .setContentText("Heard only on this phone. Nothing is sent until you say the phrase.")
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .addAction(0, "Pause for an hour", action(PAUSE))
            .addAction(0, "Turn off", action(OFF))
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .build()
    }

    private fun action(name: String) =
        PendingIntent.getService(this, name.hashCode(), Intent(this, WakeService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE)

    companion object {
        private const val ID = 1
        private const val CHANNEL = "listening"
        private const val PAUSE = "pause"
        private const val OFF = "off"

        /**
         * Starts or stops listening to match the settings: it runs only when always listening is on,
         * the microphone is allowed and the app is the phone's assistant (which opens the talk).
         */
        fun sync(context: Context) {
            val wanted = Settings(context).loadVoice().alwaysListen &&
                context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED &&
                AssistantService.isDefault(context)
            val intent = Intent(context, WakeService::class.java)
            // Android may refuse to start it from the background (after a restart); it then starts the next time the app or a talk opens.
            if (wanted) runCatching { context.startForegroundService(intent) } else context.stopService(intent)
        }

        /** Starts listening again with changed settings (the phrase, its model, the sensitivity). */
        fun restart(context: Context) {
            context.stopService(Intent(context, WakeService::class.java))
            sync(context)
        }
    }
}
