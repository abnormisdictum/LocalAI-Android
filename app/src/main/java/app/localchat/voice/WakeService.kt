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
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import app.localchat.MainActivity
import app.localchat.R
import app.localchat.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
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
    /** A failure no step below expected (a model file that can't be read) ends listening rather than the app. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, _ -> stopSelf() })

    /** What the service does now: listening, or paused until a time. Starting one ends the other. */
    private var state: Job? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            OFF -> {
                Settings(this).let { it.saveVoice(it.loadVoice().copy(alwaysListen = false)) }
                stopSelf()
                return START_NOT_STICKY
            }
            PAUSE -> become { pause() }
            else -> if (state == null) become { listen() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        Engines.idle(keep = false)
        super.onDestroy()
    }

    /** Ends what the service did and does [next] instead. */
    private fun become(next: suspend () -> Unit) {
        state?.cancel()
        state = scope.launch { next() }
    }

    /**
     * Listens until stopped, stepping aside while a talk or the speech service has the microphone.
     * When the microphone can't be had (another app records, a call), it tries again a little later.
     */
    private suspend fun listen() {
        val settings = Settings(this).loadVoice()
        if (!show(notification("Listening for “${settings.wakePhrase}”"))) return
        val models = VoiceModels.folder(this, Stage.WAKE)
        val pieces = WakePhrase.pieces(settings.wakePhrase, WakePhrase.scores(models.bytes("bpe.model"))) ?: return stopSelf()
        // Speech to text and the voice stay loaded while listening, so a talk starts at once.
        Engines.get(this, Settings(this).load(), settings)
        Engines.idle(keep = true)
        WakeWord(models, WakePhrase.keyword(pieces, settings.sensitivity)).use { wake ->
            while (true) {
                try {
                    Mic.busy.collectLatest { busy -> if (!busy) hearPhrase(wake) }
                } catch (failure: CancellationException) {
                    throw failure
                } catch (_: Exception) {
                    delay(RETRY_MS)
                }
            }
        }
    }

    /** Opens a talk each time the phrase is heard; it is heard once, however long the talk takes to open. */
    private suspend fun hearPhrase(wake: WakeWord) {
        var quietUntil = 0L
        microphone().collect { frame ->
            if (wake.heard(frame) && SystemClock.elapsedRealtime() > quietUntil) {
                quietUntil = SystemClock.elapsedRealtime() + OPENING_MS
                AssistantService.talk()
            }
        }
    }

    /** Stops listening for an hour, then starts again by itself. */
    private suspend fun pause() {
        val until = LocalTime.now().plusHours(1).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
        show(notification("Paused until $until"))
        delay(3_600_000)
        listen()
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

        /** How long to wait before trying the microphone again when it couldn't be had. */
        private const val RETRY_MS = 30_000L

        /** After the phrase is heard, how long the talk may take to open before the phrase counts again. */
        private const val OPENING_MS = 3_000L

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
