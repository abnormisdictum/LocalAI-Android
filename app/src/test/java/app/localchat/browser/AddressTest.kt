package app.localchat.browser

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.GeckoSession.PromptDelegate.DateTimePrompt.Type
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AddressTest {
    @Test fun addressesAreCompletedAndOtherWordsAreSearched() {
        assertEquals("https://example.com/a?b=c", Address.orSearch(" example.com/a?b=c ", SearchEngine.DUCKDUCKGO))
        assertEquals("http://192.168.1.20:8123", Address.orSearch("192.168.1.20:8123", SearchEngine.DUCKDUCKGO))
        assertEquals("http://[::1]:8080/", Address.orSearch("[::1]:8080/", SearchEngine.DUCKDUCKGO))
        assertEquals("http://nas/files", Address.orSearch("http://nas/files", SearchEngine.DUCKDUCKGO))
        assertEquals("https://duckduckgo.com/?q=weather+in+Oslo", Address.orSearch("weather in Oslo", SearchEngine.DUCKDUCKGO))
        assertEquals("https://duckduckgo.com/?q=1.5+%26+2", Address.orSearch("1.5 & 2", SearchEngine.DUCKDUCKGO))
        assertEquals("https://duckduckgo.com/?q=3.14", Address.orSearch("3.14", SearchEngine.DUCKDUCKGO))
    }

    @Test fun onlyWebAddressesOpen() {
        listOf("file:///etc/hosts", "intent://x", "about://config").forEach { assertTrue(it, runCatching { Address.of(it) }.isFailure) }
        assertEquals("https://good.example/@evil.example", Address.of("good.example\\@evil.example")) // the host browsers would open
    }

    @Test fun daysAreWrittenAsTheFieldTakesThem() {
        val day = LocalDate.of(2027, 1, 1)
        assertEquals("2027-01-01", fieldValue(Type.DATE, day))
        assertEquals("2027-01", fieldValue(Type.MONTH, day))
        assertEquals("2026-W53", fieldValue(Type.WEEK, day))
    }
}
