package app.localchat.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuotesTest {
    @Test fun aReplyReadsBackAsItsQuoteAndItsWords() {
        val sent = Quotes.join(Quotes.excerpt("Water them\n\ntwice   a week."), "Even in July?")
        assertEquals("> Water them twice a week.\n\nEven in July?", sent)
        assertEquals("Water them twice a week." to "Even in July?", Quotes.split(sent))
    }

    @Test fun aLongMessageIsCutWithAnEllipsis() {
        val quote = Quotes.excerpt("word ".repeat(200))
        assertTrue(quote.length <= Quotes.MAX)
        assertTrue(quote.endsWith("…"))
        assertTrue(Quotes.matches(quote, "word ".repeat(200)))
    }

    @Test fun aMessageWithoutAQuoteIsAllWords() {
        assertEquals(null to "Hello\n\n> not a quote", Quotes.split("Hello\n\n> not a quote"))
        assertEquals(null to "> only a quote", Quotes.split("> only a quote"))
    }

    @Test fun aMarkdownQuoteOverSeveralLinesIsOneQuote() {
        assertEquals("first second" to "words", Quotes.split(">first\n> second\n\nwords"))
    }
}
