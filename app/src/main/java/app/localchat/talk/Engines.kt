package app.localchat.talk

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Keeps speech to text and the voice loaded between talks, so a talk listens at once while they load
 * the first time. They are let go a few minutes after the last talk, unless always-listening keeps
 * them ready.
 */
object Engines {
    /** The two engines, each loading or loaded; one that failed to load is tried again next time. */
    class Loaded(val hearing: Deferred<Transcriber>, val speaking: Deferred<Voice?>) {
        @OptIn(ExperimentalCoroutinesApi::class)
        val failed get() = listOf(hearing, speaking).any { it.isCompleted && it.getCompletionExceptionOrNull() != null }
    }

    private const val KEEP_MS = 3 * 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var key: Any? = null
    private var loaded: Loaded? = null
    private var release: Job? = null

    /** The engines for Talk's [settings] (its server among them), loading in the background when they aren't yet. */
    @Synchronized
    fun get(context: Context, settings: TalkSettings): Loaded {
        release?.cancel()
        val wanted = listOf(settings.http, settings.onPhone, settings.readAloud, settings.phoneVoice, settings.speed, settings.serverStt, settings.serverTts, settings.serverVoice, settings.sources)
        loaded?.takeIf { key == wanted && !it.failed }?.let { return it }
        drop()
        val app = context.applicationContext
        return Loaded(
            scope.async { Speech.transcriber(app, settings) },
            scope.async { if (settings.readAloud) Speech.voice(app, settings) else null },
        ).also {
            loaded = it
            key = wanted
        }
    }

    /** A talk has ended: the engines go after a few minutes, or stay while [keep] (always listening). */
    @Synchronized
    fun idle(keep: Boolean) {
        release?.cancel()
        if (!keep) release = scope.launch { delay(KEEP_MS); synchronized(this@Engines) { drop() } }
    }

    /** Frees the engines' memory; ones still loading are freed once loaded. */
    private fun drop() {
        val gone = loaded ?: return
        loaded = null
        key = null
        scope.launch { val _ = runCatching { gone.hearing.await().close() } }
        scope.launch { val _ = runCatching { gone.speaking.await()?.close() } }
    }
}
