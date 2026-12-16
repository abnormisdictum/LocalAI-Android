package app.localchat.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceSettingsTest {
    @Test
    fun keepsEveryChoice() {
        val settings = VoiceSettings(onPhone = false, alwaysListen = true, wakePhrase = "Okay Server", phoneVoice = 3, serverStt = "whisper", pauseMs = 1200, sensitivity = 0.8f, sources = mapOf(Stage.STT to "/models/stt.zip"))
        assertEquals(settings, VoiceSettings.fromJson(settings.toJson()))
    }

    @Test
    fun startsFromDefaults() {
        assertEquals(VoiceSettings(), VoiceSettings.fromJson(""))
    }
}
