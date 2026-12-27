package app.localchat.chat

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.localchat.Feedback
import app.localchat.Session
import app.localchat.core.ServerConfig
import app.localchat.core.text
import app.localchat.talk.Speech
import app.localchat.talk.Spoken
import app.localchat.talk.TalkSettings
import app.localchat.talk.TalkStore
import app.localchat.talk.overOtherSound
import app.localchat.talk.play
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * How the app's chats speak and hear: with the voice the person chose for Talk, but never through
 * Talk's server. On-phone speech stays on the phone; server speech goes to the app's own server, with
 * its own models there when that is another one.
 */
fun chatSpeech(talk: TalkSettings, app: ServerConfig): TalkSettings = when {
    talk.onPhone || talk.serverUrl.trimEnd('/') == app.baseUrl.trimEnd('/') -> talk
    else -> talk.copy(serverStt = "", serverTts = "", serverVoice = "")
}.let { if (it.onPhone) it else it.copy(serverUrl = app.baseUrl, apiKey = app.apiKey, headers = app.headers, awayUrl = app.away) }

/** How a talk in one of the app's own chats is held: on the [app]'s server, with whoever that chat talks to, for as long as the person answers. */
fun chatTalk(talk: TalkSettings, app: ServerConfig) =
    chatSpeech(talk, app).copy(serverUrl = app.baseUrl, apiKey = app.apiKey, headers = app.headers, awayUrl = app.away, model = "", agentId = "", keepGoing = true)

/** Reads one answer at a time aloud; asking for the same one again, or for another, stops it. */
class ReadAloud(private val context: Context, private val session: Session, private val feedback: Feedback, private val scope: CoroutineScope) {
    /** The answer being read (or whose voice is loading); null when silent. */
    var reading by mutableStateOf<String?>(null); private set
    private var job: Job? = null

    fun toggle(answer: String) {
        val stop = reading == answer
        val last = job
        reading = answer.takeUnless { stop }
        job = feedback.attempt(within = scope) {
            last?.cancelAndJoin()
            if (!stop) read(answer)
        }
    }

    fun stop() {
        job?.cancel()
        reading = null
    }

    private suspend fun read(answer: String) {
        try {
            // Not stopped while it loads: a voice half loaded could never be let go.
            withContext(NonCancellable + Dispatchers.IO) { Speech.voice(context, chatSpeech(TalkStore.of(context).load(), session.config)) }.use { voice ->
                // The next piece is made while one is heard, so the voice doesn't pause between them.
                overOtherSound(context) { pieces(Spoken.text(answer)).asFlow().map(voice::speech).buffer(1).collect { play(it) } }
            }
        } finally {
            if (reading == answer) reading = null
        }
    }

    companion object {
        /** The most characters a voice is given at once: enough for a natural sentence, short enough to start soon. */
        private const val PIECE = 300

        /** [text] cut between sentences into pieces of up to about [PIECE] characters. */
        fun pieces(text: String): List<String> = text.split(Regex("(?<=[.!?…])\\s+")).filter(String::isNotBlank).fold(emptyList()) { pieces, sentence ->
            val last = pieces.lastOrNull()
            if (last != null && last.length + sentence.length < PIECE) pieces.dropLast(1) + "$last $sentence" else pieces + sentence
        }
    }
}
