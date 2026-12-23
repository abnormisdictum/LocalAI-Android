package app.localchat.core

import app.localchat.Session
import app.localchat.chat.Prefs
import app.localchat.settings.Settings
import kotlin.system.measureTimeMillis
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** What a server says about itself. */
class ServerTest {
    @get:Rule val fake = FakeServer()

    @Test fun readsWhatThePersonMayDo() = runBlocking {
        fake.on("/api/auth/status", """{"authEnabled":true,"user":{"role":"user","name":"Sam","permissions":{"agents":true,"collections":true,"connectors":false}}}""")
        fake.on("/api/features", """{"agents":true,"collections":false}""")
        assertEquals(Access(admin = false, granted = setOf("agents", "collections"), off = setOf("collections"), signedIn = true, name = "Sam"), fake.http.access())
    }

    @Test fun aServerThatDoesNotKnowTheQuestionShowsEverything() = runBlocking { assertEquals(Access.FULL, fake.http.access()) }

    @Test fun aProxysPageIsNoAnswer() = runBlocking {
        fake.on("/api/auth/status", "<html>")
        assertEquals(Access.FULL, fake.http.access())
    }

    @Test fun aServerInTroubleMakesNobodyAnAdministrator() {
        fake.on("/api/auth/status", "", 503)
        assertThrows(ServerError::class.java) { runBlocking { fake.http.access() } }
    }

    @Test fun troubleWithTheFeaturesIsNotHidden() {
        fake.on("/api/auth/status", """{"authEnabled":false}""")
        fake.on("/api/features", "", 503)
        assertThrows(ServerError::class.java) { runBlocking { fake.http.access() } }
    }

    @Test fun brandingComesWithTheServersOwnLogoOnly() = runBlocking {
        fake.on("/logo.png", "png")
        fake.on("/api/branding", """{"instance_name":"Home","instance_tagline":null,"logo_url":"/logo.png"}""")
        val branding = fake.http.branding()!!
        assertEquals(listOf("Home", ""), listOf(branding.name, branding.tagline))
        assertArrayEquals("png".toByteArray(), branding.logo)
        listOf("https://elsewhere.example/a", "//elsewhere.example/a", "/\\elsewhere.example/a", "").forEach { assertNull(it, ownPath(it)) }
    }

    @Test fun noBrandingIsNoError() = runBlocking { assertNull(fake.http.branding()) }

    @Test fun aServerIsReadAllAtOnceAndKeepsWhatItKnew() {
        val server = Session(Settings(Prefs()).apply { save(fake.config) })
        var trouble = false
        fake.on("/api/branding") { Thread.sleep(400); it.say("""{"instance_name":"Home"}""") }
        fake.on("/api/auth/status") { Thread.sleep(400); it.say("""{"authEnabled":false}""") }
        fake.on("/v1/models") { Thread.sleep(400); it.say("""{"data":[{"id":"a"},{"id":"b"}]}""", if (trouble) 503 else 200) }
        val took = measureTimeMillis { runBlocking { server.load() } }
        assertTrue("took $took ms", took < 1_100)
        assertEquals(listOf("a", "b"), server.models)
        trouble = true
        assertThrows(ServerError::class.java) { runBlocking { server.load() } }
        assertEquals("Home" to listOf("a", "b"), server.branding.name to server.models)
    }
}
