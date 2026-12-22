package app.localchat.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TitlesTest {
    @Test
    fun firstLineTitlesAndTheDefaultMayBeReplaced() {
        assertTrue(Titles.isPlaceholder("New chat", "hello"))
        assertTrue(Titles.isPlaceholder("I want to run a full browser in…", "I want to run a full browser in my app\nmore"))
        assertTrue(Titles.isPlaceholder("Tell me a joke", "Tell me \n a joke"))
    }

    @Test
    fun namesThePersonChoseAreKept() {
        assertFalse(Titles.isPlaceholder("Browser plans", "I want to run a full browser in my app"))
    }

    @Test
    fun cleansWhatTheModelWrote() {
        assertEquals("Running a browser in an app", Titles.clean("<think>The user wants…</think>\n\"Running a browser in an app.\""))
        assertEquals("CODESYS timer help", Titles.clean("Title: **CODESYS timer help**\nThis conversation is about…"))
        assertEquals("", Titles.clean("   "))
    }
}
