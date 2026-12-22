package app.localchat.talk

import android.Manifest
import android.app.AlarmManager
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
import app.localchat.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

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
                TalkStore.of(this).update { it.copy(alwaysListen = false) }
                stopSelf()
                return START_NOT_STICKY
            }
            PAUSE -> pauseUntil(System.currentTimeMillis() + TalkStore.PAUSE_MS)
            LISTEN -> pauseUntil(0)
            else -> if (state == null) become { run() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        Engines.idle(keep = false)
        super.onDestroy()
    }

    /** Pauses until [time] (0: listens now). It is kept on the phone, so it ends on time also when Android ends the service, or the phone restarts, meanwhile. */
    private fun pauseUntil(time: Long) {
        TalkStore.of(this).pausedUntil = time
        become { run() }
    }

    /** Waits out a pause, if there is one, then listens. */
    private suspend fun run() {
        val until = TalkStore.of(this).pausedUntil
        val alarms = getSystemService(AlarmManager::class.java)
        if (until > 0) {
            if (!show(notification("Paused until ${clock(until)}", paused = true))) return
            Engines.idle(keep = false)
            // A sleeping phone stops the wait below; the alarm wakes it and says to listen.
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, until, action(LISTEN))
            delay(until - System.currentTimeMillis())
        }
        alarms.cancel(action(LISTEN))
        listen()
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
        val settings = TalkStore.of(this).load()
        if (!show(notification("Listening for “${settings.wakePhrase}”"))) return
        val models = VoiceModels.folder(this, Stage.WAKE)
        val pieces = WakePhrase.pieces(settings.wakePhrase, WakePhrase.scores(models.bytes("bpe.model"))) ?: return stopSelf()
        // Speech to text and the voice stay loaded while listening, so a talk starts at once.
        Engines.get(this, settings)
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

    /** Opens a talk each time the phrase is heard; it is heard once, however long the talk takes to open. A locked phone stays silent unless the person chose otherwise. */
    private suspend fun hearPhrase(wake: WakeWord) {
        var quietUntil = 0L
        microphone().collect { frame ->
            if (wake.heard(frame) && SystemClock.elapsedRealtime() > quietUntil) {
                quietUntil = SystemClock.elapsedRealtime() + OPENING_MS
                if (!isLocked(this) || TalkStore.of(this).load().onLockScreen) AssistantService.talk()
            }
        }
    }

    /** Puts the service in the foreground with [notification]; false (and stopped) when Android won't allow it now. */
    private fun show(notification: Notification): Boolean = runCatching {
        ServiceCompat.startForeground(this, ID, notification, if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
    }.onFailure { stopSelf() }.isSuccess

    private fun notification(title: String, paused: Boolean = false): Notification {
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
            .setContentText(if (paused) "The microphone is off. Listening starts again by itself." else "Heard only on this phone. Nothing is sent until you say the phrase.")
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, TalkSettingsActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .addAction(0, if (paused) "Listen now" else "Pause for an hour", action(if (paused) LISTEN else PAUSE))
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
        private const val LISTEN = "listen"

        /** How long to wait before trying the microphone again when it couldn't be had. */
        private const val RETRY_MS = 30_000L

        /** After the phrase is heard, how long the talk may take to open before the phrase counts again. */
        private const val OPENING_MS = 3_000L

        /**
         * Starts or stops listening to match the settings: it runs only when always listening is on,
         * the microphone is allowed and the app is the phone's assistant (which opens the talk).
         */
        fun sync(context: Context) {
            val wanted = TalkStore.of(context).load().alwaysListen &&
                context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED &&
                AssistantService.isDefault(context)
            val intent = Intent(context, WakeService::class.java)
            // Android may refuse to start it from the background (after a restart); it then starts the next time the app or a talk opens.
            if (wanted) runCatching { context.startForegroundService(intent) } else context.stopService(intent)
        }

        /** Ends a pause; from the app's own screen. */
        fun listenNow(context: Context) {
            runCatching { context.startForegroundService(Intent(context, WakeService::class.java).setAction(LISTEN)) }
        }

        /** A moment of the phone's clock as people read it, such as 15:40. */
        fun clock(time: Long): String = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

        /** Starts listening again with changed settings (the phrase, its model, the sensitivity). */
        fun restart(context: Context) {
            context.stopService(Intent(context, WakeService::class.java))
            sync(context)
        }
    }
}
