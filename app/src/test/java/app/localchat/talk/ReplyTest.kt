package app.localchat.talk

import app.localchat.chat.ChatEvent
import app.localchat.chat.Line
import app.localchat.chat.Sent
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class ReplyTest {
    /** A chat's events, then a stream that stays open (as LocalAI's does). */
    private fun events(vararg timed: Pair<Long, ChatEvent>): Flow<ChatEvent> = flow {
        emit(ChatEvent.Connected(caughtUp = false))
        timed.forEach { (wait, event) ->
            delay(wait)
            emit(event)
        }
        delay(60_000)
    }

    private fun said(parts: List<ReplyPart>) = parts.filter { it !is ReplyPart.Now }.joinToString("") { if (it is ReplyPart.Words) it.text else "|" }

    /** What the model was said to be doing, one after the other. */
    private fun doings(parts: List<ReplyPart>) = parts.filterIsInstance<ReplyPart.Now>().map { it.doing }

    private fun run(events: Flow<ChatEvent>, send: (suspend () -> Sent)? = { Sent(started = true) }, working: () -> Boolean = { false }, transcript: String = "") = runBlocking {
        withTimeout(10_000) {
            Reply.parts(events, send, transcript = { transcript }, working = { working() }, followMs = 200, checkMs = 100, workMs = 2_000).toList()
        }
    }

    private val tool = ChatEvent.Tool(Line("tool", "search: x"), done = false)

    @Test fun eachPieceEndsAtAToolCallAndAtTheTurnsEnd() {
        val parts = run(events(0L to ChatEvent.TurnStart(1), 0L to ChatEvent.Text("Let me look."), 0L to tool, 0L to ChatEvent.Text("Found it."), 0L to ChatEvent.TurnEnd))
        assertEquals("Let me look.|Found it.|", said(parts))
    }

    @Test fun aTurnTheServerStartsSoonAfterIsPartOfTheReply() {
        val parts = run(events(0L to ChatEvent.TurnStart(1), 0L to ChatEvent.Text("A"), 0L to ChatEvent.TurnEnd, 50L to ChatEvent.TurnStart(2), 0L to ChatEvent.Text("B"), 0L to ChatEvent.TurnEnd))
        assertEquals("A|B|", said(parts))
    }

    @Test fun aLateTurnIsFollowedOnlyWhileTheThreadStillWorks() {
        val late = arrayOf(0L to ChatEvent.TurnStart(1), 0L to ChatEvent.Text("Asked the agent"), 0L to ChatEvent.TurnEnd, 600L to ChatEvent.TurnStart(2), 0L to ChatEvent.Text("Result"), 0L to ChatEvent.TurnEnd)
        assertEquals("Asked the agent|Result|", said(run(events(*late), working = { true })))
        assertEquals("Asked the agent|", said(run(events(*late), working = { false })))
    }

    @Test fun afterAnAnswerWhatTheThreadSaysNextIsTheReply() {
        val parts = run(events(100L to ChatEvent.TurnStart(4), 0L to ChatEvent.Text("Saved."), 0L to ChatEvent.TurnEnd), send = null, working = { true })
        assertEquals("Saved.|", said(parts))
    }

    @Test fun wordsBeforeTheReplyStartsAreNotItsOwn() {
        val parts = run(events(0L to ChatEvent.Text("Old"), 0L to ChatEvent.TurnEnd, 0L to ChatEvent.TurnStart(2), 0L to ChatEvent.Text("New"), 0L to ChatEvent.TurnEnd))
        assertEquals("New|", said(parts))
    }

    @Test fun wordsMissedWhileTheStreamDroppedComeFromTheTranscript() {
        val parts = run(events(0L to ChatEvent.TurnStart(1), 0L to ChatEvent.Text("Hel"), 0L to ChatEvent.Connected(caughtUp = false), 0L to ChatEvent.TurnEnd), transcript = "Hello there")
        assertEquals("Hello there|", said(parts))
    }

    @Test fun saysWhatTheModelDoesUntilItsTurnEnds() {
        val parts = run(events(0L to ChatEvent.TurnStart(1), 0L to ChatEvent.Reasoning("Hm"), 0L to tool, 0L to tool.copy(done = true), 0L to ChatEvent.Text("Found it."), 0L to ChatEvent.TurnEnd))
        assertEquals(listOf(Doing.Thinking, Doing.Thinking, Doing.Thinking, Doing.Using("search"), Doing.Thinking, null), doings(parts))
    }

    @Test fun saysWhenTheConnectionDropsAndIsBack() {
        val parts = run(events(0L to ChatEvent.TurnStart(1), 0L to ChatEvent.Dropped(1, IOException()), 0L to ChatEvent.Connected(caughtUp = true), 0L to ChatEvent.TurnEnd))
        assertEquals(listOf(Doing.Thinking, Doing.Thinking, Doing.Reconnecting, Doing.Thinking, null), doings(parts))
    }

    @Test fun saysTheThreadStillWorksAfterItsTurn() {
        val parts = run(events(0L to ChatEvent.TurnStart(1), 0L to ChatEvent.TurnEnd, 350L to ChatEvent.TurnStart(2), 0L to ChatEvent.TurnEnd), working = { true })
        assertEquals(listOf(Doing.Thinking, Doing.Thinking, null, Doing.StillWorking), doings(parts).take(4))
    }
}
