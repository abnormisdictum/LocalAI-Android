package app.localchat.voice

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
    fun pausesAfterHeadingsAndListItems() {
        assertEquals("Packing. Boots. Water, two litres.", Spoken.text("## Packing\n\n- Boots\n1. Water, two litres"))
    }
}
