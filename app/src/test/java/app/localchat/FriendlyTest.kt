package app.localchat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.UnknownHostException

class FriendlyTest {

    @Test
    fun errorsReadAsPlainSentences() {
        assertEquals("Can't find the server. Check its address in Settings.", Errors.plain(UnknownHostException("x")))
        assertTrue(Errors.plain(ConnectException()).startsWith("Can't reach the server"))
        assertTrue(Errors.plain(ServerError(401, "no")).contains("API key"))
        assertTrue(Errors.plain(ServerError(503, "down")).contains("ran into a problem"))
    }

    @Test
    fun developerModeAddsTheTechnicalText() {
        val error = ServerError(500, "boom")
        assertEquals(Errors.plain(error), Errors.describe(error, detail = false))
        assertEquals(Errors.plain(error) + "\nServer replied 500: boom", Errors.describe(error, detail = true))
        assertEquals("odd", Errors.describe(IllegalStateException("odd"), detail = true))
    }

    @Test
    fun settingsAreGroupedAndNamed() {
        val settings = listOf(Setting("debug", true), Setting("chats_web_search", true), Setting("threads", 4), Setting("new_thing", "x"))
        assertEquals(listOf("Chats"), SettingsCatalog.arrange(settings, all = false).map { it.first.title })
        assertEquals(
            listOf("Chats", "Models and memory", "Diagnostics", "Other"),
            SettingsCatalog.arrange(settings, all = true).map { it.first.title },
        )
        assertEquals("Web search", SettingsCatalog.name("chats_web_search"))
        assertEquals("New thing", SettingsCatalog.name("new_thing"))
    }
}
