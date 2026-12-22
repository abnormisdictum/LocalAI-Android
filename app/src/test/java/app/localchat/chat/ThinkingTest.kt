package app.localchat.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class ThinkingTest {
    private val auto = ThinkTags("", "")

    @Test fun plainReplyIsOneAnswer() = assertEquals(listOf(Part(false, "Hello")), Thinking.split("Hello", auto))

    @Test fun findsThinkTagsByItself() = assertEquals(
        listOf(Part(true, "plan it"), Part(false, "Answer")),
        Thinking.split("<think>\nplan it\n</think>\n\nAnswer", auto),
    )

    @Test fun recognisesOtherKnownTagsAndCase() = assertEquals(
        listOf(Part(false, "A"), Part(true, "hmm"), Part(false, "B")),
        Thinking.split("A <THOUGHT>hmm</thought> B", auto),
    )

    @Test fun thinkingStillBeingWrittenRunsToTheEnd() =
        assertEquals(listOf(Part(true, "half a tho")), Thinking.split("<think>half a tho", auto))

    @Test fun closingTagAloneMeansTheReplyStartedInsideThinking() = assertEquals(
        listOf(Part(true, "opened by the template"), Part(false, "Answer")),
        Thinking.split("opened by the template</think>Answer", auto),
    )

    @Test fun userTagsReplaceDetection() {
        val custom = ThinkTags("[[", "]]")
        assertEquals(listOf(Part(true, "x"), Part(false, "<think>y</think>")), Thinking.split("[[x]]<think>y</think>", custom))
    }

    @Test fun halfSetTagsFallBackToDetection() =
        assertEquals(listOf(Part(true, "x"), Part(false, "y")), Thinking.split("<think>x</think>y", ThinkTags("[[", "")))
}
