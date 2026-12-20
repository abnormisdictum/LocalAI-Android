package app.localchat.talk

import android.service.voice.VoiceInteractionService
import android.speech.RecognitionService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Android lists the app as a digital assistant only when the manifest and res/xml agree with it to
 * the letter: the service actions, the system-only bind permission, and every class they name. A
 * typo there fails silently on the phone, so it is checked here.
 */
class AssistantWiringTest {
    private val android = "http://schemas.android.com/apk/res/android"

    private fun xml(path: String): Element =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(File("src/main/$path")).documentElement

    private val services = xml("AndroidManifest.xml").getElementsByTagName("service").let { list -> (0 until list.length).map { list.item(it) as Element } }

    private fun service(name: String) = services.single { it.getAttributeNS(android, "name") == name }

    private fun actions(service: Element) = service.getElementsByTagName("action").let { list -> (0 until list.length).map { (list.item(it) as Element).getAttributeNS(android, "name") } }

    private fun exists(name: String) = assertTrue("$name is not a class of the app", runCatching { Class.forName(name) }.isSuccess)

    @Test
    fun theAssistantServiceIsDeclaredAsAndroidExpects() {
        val assistant = service(".talk.AssistantService")
        assertEquals(listOf(VoiceInteractionService.SERVICE_INTERFACE), actions(assistant))
        assertEquals("android.permission.BIND_VOICE_INTERACTION", assistant.getAttributeNS(android, "permission"))
        assertEquals("android.permission.BIND_VOICE_INTERACTION", service(".talk.AssistantSessionService").getAttributeNS(android, "permission"))
        assertEquals(listOf(RecognitionService.SERVICE_INTERFACE), actions(service(".talk.SpeechService")))
    }

    @Test
    fun everyClassTheManifestNamesExists() {
        services.forEach { exists("app.localchat" + it.getAttributeNS(android, "name")) }
    }

    @Test
    fun theAssistantDescriptionNamesRealServices() {
        val description = xml("res/xml/assistant.xml")
        listOf("sessionService", "recognitionService", "settingsActivity").forEach { exists(description.getAttributeNS(android, it)) }
        assertEquals("true", description.getAttributeNS(android, "supportsAssist"))
        exists(xml("res/xml/recognizer.xml").getAttributeNS(android, "settingsActivity"))
    }
}
