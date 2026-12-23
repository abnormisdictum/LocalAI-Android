package app.localchat.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class DraftTest {
    private val long = "x".repeat(PASTE_CHIP + 1)

    @Test fun typingStaysInTheBox() {
        val draft = Draft()
        "hello".forEachIndexed { at, _ -> draft.type("hello".take(at + 1)) }
        assertEquals("hello", draft.text)
        assertEquals(emptyList<String>(), draft.pastes)
    }

    @Test fun aLongPasteBecomesAChipAndTheWordsAroundItStay() {
        val draft = Draft()
        draft.type("look: ")
        draft.type("look: $long")
        assertEquals("look: ", draft.text)
        assertEquals(listOf(long), draft.pastes)
        draft.type("look at this: ")
        assertEquals("look at this: ", draft.text)
    }

    @Test fun aPasteInTheMiddleIsFoundExactly() {
        val draft = Draft()
        draft.type("ab")
        draft.type("a${long}b")
        assertEquals("ab", draft.text)
        assertEquals(listOf(long), draft.pastes)
    }

    @Test fun editingAPasteToNothingRemovesIt() {
        val draft = Draft()
        draft.type(long)
        draft.type(long.replace('x', 'y'))
        draft.editPaste(0, "changed")
        draft.editPaste(1, " ")
        assertEquals(listOf("changed"), draft.pastes)
    }

    @Test fun theMessageIsTheWordsThenEachPaste() {
        val draft = Draft()
        draft.type(long)
        draft.type("what's wrong? ")
        val (text, files) = draft.take()
        assertEquals("what's wrong?\n\n$long", text)
        assertEquals(emptyList<PendingFile>(), files)
        assertEquals(true, draft.isEmpty)
    }

    @Test fun spokenWordsFollowWhatIsThere() {
        val draft = Draft()
        draft.dictate(" Hello. ")
        draft.dictate("How are you?")
        draft.dictate(" ")
        assertEquals("Hello. How are you?", draft.text)
    }

    @Test fun anUnsentMessageComesBackBeforeWhatWasWrittenSince() {
        val draft = Draft()
        draft.type("newer")
        draft.giveBack("older", emptyList())
        assertEquals("older\n\nnewer", draft.text)
    }

    /** Makes the box read [new], as the keyboard would. */
    private fun Draft.type(new: String) = box.edit { replace(0, length, new); with(chips) { transformInput() } }
}
