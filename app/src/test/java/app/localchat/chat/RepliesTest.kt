package app.localchat.chat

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

    @Test fun wordsNoAnswerFollowsStayShownAndTheStepsAfterThemEndTheReply() {
        val turns = Replies.group(listOf(Line("user", "hi"), Line("assistant", "Let me check"), Line("tool", "t: x\n"), Line("failure", "stopped")), auto)
        assertEquals("Let me check", (turns[1] as Turn.Answered).answer?.text)
        val end = turns.last() as Turn.Answered
        assertNull(end.answer)
        assertEquals(listOf("tool"), end.steps.map { it.role })
        assertEquals(listOf("stopped"), end.failures.map { it.text })
    }

    @Test fun inlineThinkingBecomesAStep() {
        val r = reply(Line("assistant", "<think>hmm</think>Answer", seq = 4))
        assertEquals(Line("assistant", "Answer", seq = 4), r.answer)
        assertEquals(listOf(Line("reasoning", "hmm", seq = 4)), r.steps)
    }

    @Test fun theMarkerThatEndsATalkIsLeftOut() {
        assertEquals(Line("assistant", "Bye!", seq = 4), reply(Line("assistant", "<think>[[end]]?</think>Bye! [[end]]", seq = 4)).answer)
    }

    @Test fun eachTurnKeepsItsOwnAnswer() {
        // Turn 2 is one LocalAI started by itself (an agent's result): its answer is shown, not folded.
        val turns = Replies.group(listOf(Line("user", "a", turn = 1), Line("assistant", "Asked the agent", turn = 1), Line("tool", "t: x\n", turn = 2), Line("assistant", "Here it is", turn = 2)), auto)
        assertEquals(listOf("Asked the agent", "Here it is"), turns.filterIsInstance<Turn.Answered>().map { it.answer?.text })
    }

    @Test fun wordsBeforeAToolOfTheSameTurnAreAStepOnlyOnceAnAnswerFollows() {
        val note = listOf(Line("assistant", "Let me check", turn = 1), Line("tool", "t: x\n", turn = 1))
        assertNull(reply(*note.toTypedArray()).answer)
        val done = reply(*(note + Line("assistant", "Done", turn = 1)).toTypedArray())
        assertEquals(listOf("assistant", "tool"), done.steps.map { it.role })
        // While the reply is being written, the words are a step already.
        val live = Replies.group(listOf(Line("user", "hi")) + note, auto, live = true).last() as Turn.Answered
        assertEquals(listOf("assistant", "tool"), live.steps.map { it.role })
    }

    @Test fun addOnMessagesAndGoalsStandApart() {
        val turns = Replies.group(listOf(Line("user", "a"), Line("assistant", "A"), Line("addon", "Pick one", post = AddonPost("Shop", listOf("Yes"), open = true, chosen = "")), Line("goal", "tidy up", mark = "set"), Line("assistant", "B")), auto)
        assertEquals(listOf("Asked", "Answered", "Posted", "Marked", "Answered"), turns.map { it::class.simpleName })
        assertEquals("Goal: tidy up", Replies.mark((turns[3] as Turn.Marked).line))
    }

    @Test fun headingCountsTimeAndTools() {
        assertEquals("Thought for 9s · used 2 tools", Replies.heading(listOf(Line("reasoning", "a", ms = 4_000), Line("tool", "t"), Line("reasoning", "b", ms = 5_200), Line("tool", "t"))))
        assertEquals("Used 1 tool", Replies.heading(listOf(Line("assistant", "x"), Line("tool", "t"))))
        assertEquals("Thought", Replies.heading(listOf(Line("reasoning", "untimed"))))
    }

    @Test fun theSmallButtonSaysHowLongOrWhat() {
        assertEquals("9s", Replies.thought(listOf(Line("reasoning", "a", ms = 4_000), Line("tool", "t"), Line("reasoning", "b", ms = 5_200))))
        assertEquals("Used 1 tool", Replies.thought(listOf(Line("tool", "t"))))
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
