package app.localchat.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class SentencesTest {
    @Test
    fun givesWholeSentencesAndWhereTheRestBegins() {
        val text = "Saturday looks dry. Around 14 °C! Take a lay"
        val (whole, rest) = Sentences.complete(text, 0)
        assertEquals(listOf("Saturday looks dry.", "Around 14 °C!"), whole)
        assertEquals("Take a lay", text.substring(rest))
        assertEquals(emptyList<String>() to rest, Sentences.complete(text, rest))
    }

    @Test
    fun speaksWordsNotMarkdown() {
        assertEquals("Read the docs for more.", Sentences.spoken("**Read** the [docs](https://example.com) for _more_."))
        assertEquals("one two", Sentences.spoken("- one\n- two"))
        assertEquals("Have a great hike!", Sentences.spoken("Have a great hike! 🥾👍🏽"))
    }
}
