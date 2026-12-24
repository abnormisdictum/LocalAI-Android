package app.localchat

import app.localchat.automations.Start
import app.localchat.chat.Chats
import app.localchat.chat.period
import app.localchat.chat.shortly
import app.localchat.core.BrowserError
import app.localchat.core.Errors
import app.localchat.core.ServerError
import app.localchat.server.Models
import app.localchat.server.Setting
import app.localchat.server.SettingsCatalog
import app.localchat.settings.Settings
import java.net.ConnectException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FriendlyTest {

    @Test
    fun errorsReadAsPlainSentences() {
        assertEquals("Can't find the server. Check its address in Settings.", Errors.plain(UnknownHostException("x")))
        assertTrue(Errors.plain(ConnectException()).startsWith("Can't reach the server"))
        assertTrue(Errors.plain(ServerError(401, "no")).contains("API key"))
        assertTrue(Errors.plain(ServerError(503, "down")).contains("ran into a problem"))
    }

    @Test
    fun theServersOwnWordsAreShown() {
        val said = { code: Int, body: String -> Errors.plain(ServerError(code, body)) }
        assertEquals("The chat is running.", said(409, """{"error":{"message":"the chat is running","type":"conflict"}}"""))
        assertEquals("File required.", said(400, """{"error":"file required"}"""))
        assertEquals("Model not found.", said(404, """{"error":{"code":404,"message":"code=404, message=model not found, internal=EOF"}}"""))
        assertEquals("The server ran into a problem: Out of memory.", said(500, """{"error":{"message":"out of memory"}}"""))
        assertTrue(said(404, """{"error":{"message":"Resource not found"}}""").startsWith("This server doesn't offer that"))
        assertTrue(said(403, "<html>Forbidden</html>").contains("API key"))
        assertEquals("projects_off", ServerError(409, """{"error":{"message":"x","type":"projects_off"}}""").type)
    }

    @Test
    fun developerModeAddsTheTechnicalText() {
        val error = ServerError(500, "boom")
        assertEquals(Errors.plain(error), Errors.describe(error, detail = false))
        assertEquals(Errors.plain(error) + "\nServer replied 500: boom", Errors.describe(error, detail = true))
        assertEquals("odd", Errors.describe(IllegalStateException("odd"), detail = true))
    }

    @Test
    fun chatsAreGroupedByWhenTheyChanged() {
        val today = java.time.LocalDate.now()
        val at = { days: Long -> today.minusDays(days).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toOffsetDateTime().toString() }
        assertEquals(listOf("Today", "Yesterday", "Previous 7 days", "Previous 30 days", "Older", "Recent"), listOf(at(0), at(1), at(5), at(20), at(90), "").map { period(it, today) })
    }

    @Test
    fun aChatSaysShortlyWhenItWasLastUsed() {
        val today = java.time.LocalDate.of(2026, 3, 18)
        val at = { day: java.time.LocalDate -> shortly(day.atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toOffsetDateTime().toString(), today) }
        assertEquals(listOf("Yesterday", "Sun", "11 Mar", "Dec 2025", ""), listOf(at(today.minusDays(1)), at(today.minusDays(3)), at(today.minusDays(7)), at(today.minusDays(90)), shortly("", today)))
        assertTrue(at(today).startsWith("12:00"))
        val yesterday = today.minusDays(1).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toOffsetDateTime().toString()
        assertTrue(shortly(yesterday, today, headed = true).startsWith("12:00"))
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

    @Test fun browserStartFailuresReadPlainly() {
        val error = BrowserError("Error: Extension is invalid")
        assertEquals("The browser couldn't start. Please try again, and restart the app if it keeps happening.", Errors.describe(error, detail = false))
        assertEquals(true, Errors.describe(error, detail = true).endsWith("Extension is invalid"))
    }

    @Test fun tooLongRequestsSaySo() = assertEquals(
        "This conversation got too long for the model. Start a new chat, or pick a model with a larger context size.",
        Errors.plain(ServerError(400, "request (9739 tokens) exceeds the available context size (8192 tokens), try increasing it")),
    )

    @Test fun droppedConnectionsReadPlainly() = assertEquals(
        "The connection to the server dropped. Check your connection and try again.",
        Errors.plain(java.net.SocketException("Software caused connection abort")),
    )
}
