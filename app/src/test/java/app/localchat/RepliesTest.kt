package app.localchat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RepliesTest {
    private val auto = ThinkTags("", "")
    private fun reply(vararg lines: Line) = Replies.group(listOf(Line("user", "hi"), *lines), auto).last() as Turn.Answered

    @Test fun eachRunBetweenYourMessagesIsOneReply() {
        val turns = Replies.group(listOf(Line("user", "a"), Line("reasoning", "r"), Line("assistant", "A"), Line("user", "b"), Line("assistant", "B")), auto)
        assertEquals(listOf("Asked", "Answered", "Asked", "Answered"), turns.map { it::class.simpleName })
    }

    @Test fun textAfterTheLastToolIsTheAnswerAndTheRestAreSteps() {
        val r = reply(Line("reasoning", "plan"), Line("assistant", "Let me check"), Line("tool", "ha__Get: area\nnone"), Line("assistant", "Done"))
        assertEquals("Done", r.answer?.text)
        assertEquals(listOf("reasoning", "assistant", "tool"), r.steps.map { it.role })
    }

    @Test fun aReplyEndingOnAToolHasNoAnswerButCopiesItsLastWords() {
        val r = reply(Line("assistant", "Let me check"), Line("tool", "t: x\n"), Line("failure", "stopped"))
        assertNull(r.answer)
        assertEquals("Let me check", r.text)
        assertEquals(listOf("stopped"), r.failures.map { it.text })
    }

    @Test fun inlineThinkingBecomesAStep() {
        val r = reply(Line("assistant", "<think>hmm</think>Answer", seq = 4))
        assertEquals(Line("assistant", "Answer", seq = 4), r.answer)
        assertEquals(listOf(Line("reasoning", "hmm", seq = 4)), r.steps)
    }

    @Test fun headingCountsTimeAndTools() {
        assertEquals("Thought for 9s · used 2 tools", Replies.heading(listOf(Line("reasoning", "a", ms = 4_000), Line("tool", "t"), Line("reasoning", "b", ms = 5_200), Line("tool", "t"))))
        assertEquals("Used 1 tool", Replies.heading(listOf(Line("assistant", "x"), Line("tool", "t"))))
        assertEquals("Thought", Replies.heading(listOf(Line("reasoning", "untimed"))))
        assertEquals("Thinking… · 1 tool so far", Replies.working(listOf(Line("tool", "t"))))
        assertEquals("1m 20s", Replies.duration(80_000))
    }

    @Test fun toolNamesReadLikeWords() {
        assertEquals("Homeassistant · Get live context", Replies.name("homeassistant__GetLiveContext", raw = false))
        assertEquals("Web search", Replies.name("web_search", raw = false))
        assertEquals("homeassistant__GetLiveContext", Replies.name("homeassistant__GetLiveContext", raw = true))
        assertEquals("Using Web search", Replies.latest(Line("tool", "web_search: cats"), raw = false))
        assertEquals("newest words", Replies.latest(Line("reasoning", "old\nnewest words\n"), raw = false))
    }

    @Test fun toolLineSplitsIntoNameInputAndResult() {
        assertEquals(ToolCall("ha__Get", "area: kitchen", "line 1\nline 2"), ToolCall.of("ha__Get: area: kitchen\nline 1\nline 2"))
        assertEquals(ToolCall("ha__Get", "", ""), ToolCall.of("ha__Get: \n"))
        assertEquals(ToolCall("Browser", "Opened example.com", ""), ToolCall.of("Browser: Opened example.com"))
    }

    @Test fun aFinishedToolFillsInTheLineItsStartMadeByItsCallId() {
        // Two calls of the same tool with the same input: only the call that ended gets its result.
        val lines = listOf(Line("tool", "a: x", call = "1"), Line("tool", "a: x", call = "2")).finish(Line("tool", "a: x\nresult", call = "2"))
        assertEquals(listOf("a: x", "a: x\nresult"), lines.map { it.text })
    }
}
