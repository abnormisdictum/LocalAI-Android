package app.localchat.connections

import app.localchat.core.FakeServer
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.objects
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ConnectionsTest {
    @get:Rule val server = FakeServer()

    private val bot = """{"id":"b1","name":"Garden bot","kind":"telegram","agent_id":"a1","enabled":true,"active":true,"accept_any":false,"allow":["7","crew"],"allow_trust":{"crew":"act"},
        "caps":["files.read"],"reply_mode":"stream","send_files":true,"grants":[{"role":"admin","caps":["files.read"]}],"has_token":true,"created":"2026-12-01T00:00:00Z","used_by":2,"approval":{"mode":"ask"}}"""

    @Test fun savingKeepsWhatThePageDoesNotShow() = runBlocking {
        server.on("/api/chats/connectors/b1", bot)
        Connections.save(server.http, Connections.get(server.http, "b1"), mapOf("name" to "Shed bot"))
        val sent = JSONObject(server.sent.last())
        assertEquals("Shed bot", sent.getString("name"))
        assertEquals("stream", sent.getString("reply_mode"))
        assertEquals("admin", sent.objects("grants").single().getString("role"))
        assertEquals("act", sent.getJSONObject("allow_trust").getString("crew"))
        assertFalse(listOf("has_token", "created", "active", "used_by", "token").any(sent::has))
    }

    @Test fun aConnectionSaysHowItIs() {
        fun state(json: String) = Connection(JSONObject(json)).state
        assertEquals("Running", Connection(JSONObject(bot)).state)
        assertEquals("telegram · Garden helper · 2 agents use it", Connection(JSONObject(bot)).detail(null, mapOf("a1" to "Garden helper")))
        assertEquals("Off", state("""{"enabled":false}"""))
        assertEquals("Sign in again", state("""{"enabled":true,"oauth":{"state":"reconnect_needed"}}"""))
        assertEquals("The add-on is not running", state("""{"enabled":true,"active":false,"reason":"The add-on is not running"}"""))
    }

    @Test fun linksOfTheWebPageOpenHere() {
        assertEquals(Page(Place.CONNECTIONS), Page.ofWeb("/app/chats/connectors"))
        assertEquals(Page(Place.CONNECTIONS), Page.ofWeb("/app/mcp-connectors"))
        assertEquals(Page(Place.ADDON, "calendar"), Page.ofWeb("/app/addons/calendar"))
    }

    @Test fun anAddonIsStoppedAsItWasListed() = runBlocking {
        server.on("/api/addons/apps/notes/stop", "{}")
        val addon = Addon(JSONObject("""{"id":"notes","title":"Notes","localizedTitle":"Appunti","state":"running","generation":3,"admin":{"canStop":true,"required":true}}"""))
        assertEquals("Appunti", addon.title)
        assertFalse(addon.canStop)
        Addons.turn(server.http, addon, false)
        val sent = JSONObject(server.sent.last())
        assertEquals(3, sent.getInt("generation"))
        assertTrue(sent.getString("operationId").isNotEmpty())
    }

    @Test fun remindersReadAsWords() = runBlocking {
        server.on("/api/addons/resources", """{"resources":[{"id":"r1","addonId":"calendar"}]}""")
        server.on("/api/addons/calendar/reminders/r1", """{"atTime":false,"leadMinutes":60,"summary":true,"summaryAt":"08:00","inbox":true,"connections":[{"kind":"telegram","name":"Garden bot"}]}""")
        assertEquals("1 hour before, a summary at 08:00 · this app's inbox and Garden bot", Addons.reminders(server.http, "calendar"))
    }

    @Test fun pinsAreAPlainList() = runBlocking {
        server.on("/api/addons/pins", """["talk","studio"]""")
        Addons.pin(server.http, "calendar", true)
        assertEquals("""["talk","studio","calendar"]""", server.sent.last())
    }
}
