package app.localchat.talk

import app.localchat.core.text
import org.junit.Assert.assertEquals
import org.junit.Test

class SpokenTest {
    @Test
    fun speaksWordsNotMarkdown() {
        assertEquals("Read the docs for more.", Spoken.text("**Read** the [docs](https://example.com) for _more_."))
        assertEquals("Have a great hike!", Spoken.text("Have a great hike! 🥾👍🏽"))
        assertEquals("Around 14 °C today.", Spoken.text("Around 14 °C today."))
    }

    @Test
    fun saysFormulasInWords() {
        assertEquals("The area is pi r squared, for \$5.", Spoken.text("The area is \$\\pi r^2\$, for \$5."))
    }

    @Test
    fun pausesAfterHeadingsAndListItems() {
        assertEquals("Packing. Boots. Water, two litres.", Spoken.text("## Packing\n\n- Boots\n1. Water, two litres"))
    }

    @Test
    fun theEndMarkEndsTheTalkAndIsNeverSaid() {
        assertEquals("Drive safely, bye!", Spoken.text("Drive safely, bye! [[end]]"))
        assertEquals(true, Spoken.ends("Drive safely, bye! [[END]]\n"))
        assertEquals(true, Spoken.ends("Bye [[end]]."))
        assertEquals(false, Spoken.ends("Write [[end]] when you are done, and I will stop."))
        assertEquals(true, Spoken.END in TalkSettings.DEFAULT_INSTRUCTIONS)
    }

    @Test
    fun theEndMarkIsNotShown() {
        assertEquals("Bye!", Spoken.shown("Bye! [[end]]"))
        assertEquals("Bye", Spoken.shown("Bye\n\n[[END]]."))
        assertEquals("", Spoken.shown("[[end]]"))
        assertEquals("Bye!\n\nOne more thing.", Spoken.shown("Bye! [[end]]\n\nOne more thing."))
        listOf("[[", "[[e", "[[en", "[[end", "[[end]", "[[end]]").forEach { assertEquals("Bye!", Spoken.shown("Bye! $it")) } // as it is written
        listOf("Write [[end]] when you are done.", "```\n[[end]]\n```", "See [[endings]]", "a[0]").forEach { assertEquals(it, Spoken.shown(it)) }
    }
}
