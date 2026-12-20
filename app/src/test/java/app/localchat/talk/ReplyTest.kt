package app.localchat.talk

import app.localchat.ChatEvent
import app.localchat.Line
import app.localchat.Sent
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Event sequences as LocalAI's chat stream sends them (core/services/studio: tool_start after the text before it is saved; follow-up turns right after turn_end). */
class ReplyTest {
    private val tool = Line(role = "tool", text = "search: weather", seq = 3, call = "c1")

    /** The events, then the stream stays open as LocalAI's does between turns. */
    private fun stream(vararg events: Any): Flow<ChatEvent> = flow {
        for (event in events) if (event is Long) delay(event) else emit(event as ChatEvent)
        delay(Long.MAX_VALUE)
    }

    private fun parts(events: Flow<ChatEvent>, transcript: String = "") = runBlocking {
        Reply.parts(events, send = { Sent(started = true) }, transcript = { transcript }, followMs = 200).toList()
    }

    private fun words(text: String) = ReplyPart.Words(text)

    @Test
    fun endsAPieceAtEachToolCallAndAtTheEnd() {
        val got = parts(
            stream(
                ChatEvent.Connected(false), ChatEvent.TurnStart,
                ChatEvent.Text("Let me look "), ChatEvent.Text("into that."),
                ChatEvent.Tool(tool, done = false), ChatEvent.Tool(tool, done = true),
                ChatEvent.Text("It is sunny."), ChatEvent.TurnEnd,
            ),
        )
        assertEquals(listOf(words("Let me look "), words("into that."), ReplyPart.PieceEnd, words("It is sunny."), ReplyPart.PieceEnd), got)
    }

    @Test
    fun followsATurnTheServerStartsByItself() {
        val got = parts(
            stream(
                ChatEvent.Connected(false), ChatEvent.TurnStart, ChatEvent.Text("I'll check later."), ChatEvent.TurnEnd,
                50L, ChatEvent.TurnStart, ChatEvent.Text("I can't watch it, sorry."), ChatEvent.TurnEnd,
            ),
        )
        assertEquals(listOf(words("I'll check later."), ReplyPart.PieceEnd, words("I can't watch it, sorry."), ReplyPart.PieceEnd), got)
    }

    @Test
    fun stopsWhenNoTurnFollows() {
        val started = System.currentTimeMillis()
        val got = parts(stream(ChatEvent.Connected(false), ChatEvent.TurnStart, ChatEvent.Text("Done."), ChatEvent.TurnEnd, 1_000L, ChatEvent.TurnStart, ChatEvent.Text("Not mine.")))
        assertEquals(listOf(words("Done."), ReplyPart.PieceEnd), got)
        assertTrue(System.currentTimeMillis() - started < 900)
    }

    @Test
    fun completesMissedWordsFromTheTranscript() {
        val got = parts(
            stream(ChatEvent.Connected(false), ChatEvent.TurnStart, ChatEvent.Text("Hel"), ChatEvent.Connected(false), ChatEvent.TurnEnd),
            transcript = "Hello there.",
        )
        assertEquals(listOf(words("Hel"), words("lo there."), ReplyPart.PieceEnd), got)
    }

    @Test
    fun ignoresAnotherTurnStillRunningUntilTheMessageReachesIt() {
        val got = runBlocking {
            Reply.parts(
                stream(ChatEvent.Connected(false), ChatEvent.Text("old turn"), ChatEvent.Delivered(listOf("p1")), ChatEvent.Text("Yes."), ChatEvent.TurnEnd),
                send = { Sent(started = false, pendingId = "p1") }, transcript = { "" }, followMs = 100,
            ).toList()
        }
        assertEquals(listOf(words("Yes."), ReplyPart.PieceEnd), got)
    }
}
