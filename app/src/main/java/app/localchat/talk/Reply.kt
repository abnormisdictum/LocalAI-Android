package app.localchat.talk

import app.localchat.ChatEvent
import app.localchat.ChatFeed
import app.localchat.Chats
import app.localchat.Sent
import app.localchat.ServerConfig
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.withTimeoutOrNull

/** What a talk hears of a reply as it is written: its words, and where a piece of it ends. */
sealed interface ReplyPart {
    data class Words(val text: String) : ReplyPart

    /** The model finished a piece: it called a tool (and goes on after it) or ended its turn. The piece can be read aloud now. */
    data object PieceEnd : ReplyPart
}

/**
 * The reply to a message sent in a talk thread, in pieces. The reply is the turn that runs the
 * message: the next one to start or, when the thread was busy, the running turn once the server says
 * the message reached it. A turn the server starts by itself right after it (LocalAI's promise guard,
 * or a goal going on) belongs to the reply too: one starting within [followMs] of the last one's end
 * is followed as well. If the stream drops and the server can't replay what was missed, the words
 * so far are completed from the transcript.
 */
object Reply {
    /** How long after a turn ends a turn the server starts by itself is still waited for. */
    const val FOLLOW_MS = 2_000L

    /** How many drops in a row a reply waits through before it gives up. */
    private const val DROPS = 5

    fun to(config: ServerConfig, id: String, text: String): Flow<ReplyPart> =
        parts(ChatFeed.of(config, id), send = { Chats.send(config, id, text) }, transcript = { lastReply(config, id) })

    /** [to], from the chat's [events]; [send] sends the message, [transcript] reads the reply's words as the server keeps them. */
    fun parts(events: Flow<ChatEvent>, send: suspend () -> Sent, transcript: suspend () -> String, followMs: Long = FOLLOW_MS): Flow<ReplyPart> = flow {
        coroutineScope {
            val feed = events.produceIn(this)
            var sent: Sent? = null
            var mine = false
            var said = ""
            var failed: String? = null
            var endedAt: Long? = null // when the reply's last turn ended; null while one runs or none started
            try {
                while (true) {
                    val event = next(feed, endedAt?.let { followMs - (System.currentTimeMillis() - it) }) ?: break
                    when (event) {
                        is ChatEvent.Connected -> when {
                            sent == null -> sent = send() // only now, so no event of its reply is missed
                            mine && !event.caughtUp -> transcript().takeIf { it.startsWith(said) && it.length > said.length }?.let {
                                emit(ReplyPart.Words(it.drop(said.length)))
                                said = it
                            }
                        }
                        ChatEvent.TurnStart -> if (sent != null) {
                            mine = true
                            endedAt = null
                        }
                        is ChatEvent.Delivered -> mine = mine || sent?.pendingId?.let { it.isNotEmpty() && it in event.ids } == true
                        is ChatEvent.Text -> if (mine) {
                            said += event.text
                            emit(ReplyPart.Words(event.text))
                        }
                        is ChatEvent.Tool -> if (mine && !event.done) emit(ReplyPart.PieceEnd)
                        is ChatEvent.Failed -> if (mine) failed = event.text
                        ChatEvent.TurnEnd -> if (mine) {
                            emit(ReplyPart.PieceEnd)
                            mine = false
                            endedAt = System.currentTimeMillis()
                        }
                        is ChatEvent.Dropped -> if (event.times > DROPS) throw event.cause
                        else -> Unit
                    }
                }
            } finally {
                feed.cancel()
            }
            if (said.isEmpty()) failed?.let { error(it) }
        }
    }

    /** The next event; null once [waitMs] (when given) passes without a turn starting. */
    private suspend fun next(feed: ReceiveChannel<ChatEvent>, waitMs: Long?): ChatEvent? = when {
        waitMs == null -> feed.receive()
        waitMs <= 0 -> null
        else -> withTimeoutOrNull(waitMs) { feed.receive() }
    }

    /** The words of the chat's last reply, as the transcript keeps them. */
    private suspend fun lastReply(config: ServerConfig, id: String) =
        Chats.lines(config, id).takeLastWhile { it.role != "user" }.filter { it.role == "assistant" }.joinToString("") { it.text }
}
