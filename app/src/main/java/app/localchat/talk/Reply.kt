package app.localchat.talk

import app.localchat.Api
import app.localchat.ChatEvent
import app.localchat.ChatFeed
import app.localchat.Chats
import app.localchat.Json
import app.localchat.Sent
import app.localchat.ServerConfig
import app.localchat.ToolCall
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** What a talk hears of a reply as it is written: its words, where a piece of it ends, and what the model does meanwhile. */
sealed interface ReplyPart {
    data class Words(val text: String) : ReplyPart

    /** The model finished a piece: it called a tool (and goes on after it) or ended a turn. The piece can be read aloud now. */
    data object PieceEnd : ReplyPart

    /** What the model does from now on; null when its turn is over. */
    data class Now(val doing: Doing?) : ReplyPart
}

/**
 * The reply to a message sent in a talk thread, in pieces, until it is really done. The reply starts
 * with the turn that runs the message: the next one to start or, when the thread was busy, the running
 * turn once the server says the message reached it. Turns LocalAI starts by itself after it belong to
 * the reply too, however long they take to come: one starting within [FOLLOW_MS] of the last one's
 * end (a goal going on, the promise check), or later while the thread's sub-agents still work (their
 * results start a turn when they finish), for up to [WORK_MS]. If the stream drops and the server can't
 * replay what was missed, the words so far are completed from the transcript.
 */
object Reply {
    /** How long after a turn ends a turn the server starts by itself is still waited for. */
    const val FOLLOW_MS = 2_000L

    /** How long a reply waits, at most, for sub-agents that still work. */
    const val WORK_MS = 10 * 60_000L

    /** How often, while waiting for sub-agents, whether they still work is asked again. */
    private const val CHECK_MS = 15_000L

    /** How many drops in a row a reply waits through before it gives up. */
    private const val DROPS = 5

    fun to(config: ServerConfig, id: String, text: String): Flow<ReplyPart> = parts(
        ChatFeed.of(config, id),
        send = { Chats.send(config, id, text) },
        transcript = { lastReply(config, id) },
        working = { working(config, id) },
    )

    /**
     * What the thread says next without a message: after the person answered something it waited
     * on (a command allowed, a sub-agent's question answered), the work goes on and its words come here.
     */
    fun after(config: ServerConfig, id: String): Flow<ReplyPart> = parts(
        ChatFeed.of(config, id),
        send = null,
        transcript = { lastReply(config, id) },
        working = { working(config, id) },
    )

    /**
     * [to], from the chat's [events]; [send] sends the message ([after] when null: what comes is the
     * reply already), [transcript] reads the reply's words as the server keeps them, [working] tells
     * whether the thread still works (a turn runs, or a sub-agent).
     */
    fun parts(
        events: Flow<ChatEvent>,
        send: (suspend () -> Sent)?,
        transcript: suspend () -> String,
        working: suspend () -> Boolean,
        followMs: Long = FOLLOW_MS,
        checkMs: Long = CHECK_MS,
        workMs: Long = WORK_MS,
    ): Flow<ReplyPart> = flow {
        coroutineScope {
            val feed = events.produceIn(this)
            var sent: Sent? = null
            var mine = false
            var said = ""
            var failed: String? = null
            var endedAt: Long? = null // when the reply's last turn ended; null while one runs or none started
            var waitMs = followMs // how long to wait now for the next turn after one ended
            try {
                while (true) {
                    val ended = endedAt
                    val event = if (ended == null) feed.receive() else next(feed, waitMs - (System.currentTimeMillis() - ended))
                    if (event == null) {
                        // No turn came soon: wait on only while sub-agents still work, and not for ever.
                        if (ended == null || System.currentTimeMillis() - ended > workMs || !working()) break
                        emit(ReplyPart.Now(Doing.StillWorking))
                        waitMs = System.currentTimeMillis() - ended + checkMs
                        continue
                    }
                    when (event) {
                        is ChatEvent.Connected -> {
                            emit(ReplyPart.Now(if (ended == null) Doing.Thinking else null))
                            when {
                                sent == null && send == null -> {
                                    sent = Sent(started = false)
                                    mine = true
                                    endedAt = System.currentTimeMillis() - followMs // nothing to wait for unless the thread works
                                }
                                sent == null -> sent = send?.invoke() // only now, so no event of its reply is missed
                                mine && !event.caughtUp -> transcript().takeIf { it.startsWith(said) && it.length > said.length }?.let {
                                    emit(ReplyPart.Words(it.drop(said.length)))
                                    said = it
                                }
                            }
                        }
                        is ChatEvent.TurnStart -> if (sent != null) {
                            mine = true
                            endedAt = null
                            emit(ReplyPart.Now(Doing.Thinking))
                        }
                        is ChatEvent.Delivered -> mine = mine || sent?.pendingId?.let { it.isNotEmpty() && it in event.ids } == true
                        is ChatEvent.Text -> if (mine) {
                            said += event.text
                            emit(ReplyPart.Words(event.text))
                        }
                        is ChatEvent.Reasoning -> if (mine) emit(ReplyPart.Now(Doing.Thinking))
                        is ChatEvent.Tool -> if (mine) {
                            if (!event.done) emit(ReplyPart.PieceEnd)
                            emit(ReplyPart.Now(if (event.done) Doing.Thinking else Doing.Using(ToolCall.of(event.line.text).name)))
                        }
                        is ChatEvent.Failed -> if (mine) failed = event.text
                        ChatEvent.TurnEnd -> if (mine) {
                            emit(ReplyPart.PieceEnd)
                            emit(ReplyPart.Now(null))
                            mine = false
                            endedAt = System.currentTimeMillis()
                            waitMs = followMs
                        }
                        is ChatEvent.Dropped -> {
                            if (event.times > DROPS) throw event.cause
                            emit(ReplyPart.Now(Doing.Reconnecting))
                        }
                        else -> Unit
                    }
                }
            } finally {
                feed.cancel()
            }
            if (said.isEmpty()) failed?.let { error(it) }
        }
    }

    /** The next event; null once [waitMs] passes without one. */
    private suspend fun next(feed: ReceiveChannel<ChatEvent>, waitMs: Long): ChatEvent? =
        if (waitMs <= 0) null else withTimeoutOrNull(waitMs) { feed.receive() }

    /**
     * Whether the chat still works by itself: a turn runs, or a sub-agent does (one that waits on the
     * person doesn't count: the talk asks them).
     */
    private suspend fun working(config: ServerConfig, id: String) = runCatching {
        Chats.get(config, id).running ||
            Json.objects(JSONObject(Api.get(config, Chats.path(id, "/agents"))).optJSONArray("sub_agents"))
                .any { it.optBoolean("running") && it.optJSONObject("handover")?.optString("state") !in setOf("waiting_answer", "waiting_approval") }
    }.getOrDefault(false)

    /** The words of the chat's last reply, as the transcript keeps them. */
    private suspend fun lastReply(config: ServerConfig, id: String) =
        Chats.lines(config, id).takeLastWhile { it.role != "user" }.filter { it.role == "assistant" }.joinToString("") { it.text }
}
