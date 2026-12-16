package app.localchat.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceSettingsTest {
    @Test
    fun keepsEveryChoice() {
        val settings = VoiceSettings(
            onPhone = false, alwaysListen = true, wakePhrase = "Okay Server", phoneVoice = 3, serverStt = "whisper", pauseMs = 1200, sensitivity = 0.8f, sources = mapOf(Stage.STT to "/models/stt.zip"),
            talkAgent = "a1", talkAgentName = "Planner", speed = 1.3f, talkOver = false, ignoreBackground = false, onlyMyVoice = true,
            tapToInterrupt = false, voiceProject = false, continueMinutes = 45,
        )
        assertEquals(settings, VoiceSettings.fromJson(settings.toJson()))
    }

    @Test
    fun talksWithTheAgentOrElseTheModel() {
        assertEquals(Target("qwen3"), Target.of(VoiceSettings(), "qwen3"))
        assertEquals(Target("gemma", "a1", "Planner"), Target.of(VoiceSettings(talkModel = "gemma", talkAgent = "a1", talkAgentName = "Planner"), "qwen3"))
        assertEquals("Planner", Target("gemma", "a1", "Planner").label)
    }

    @Test
    fun talkInstructionsAreTheDefaultUntilChanged() {
        assertEquals(VoiceSettings.DEFAULT_INSTRUCTIONS, VoiceSettings().instructions)
        val mine = VoiceSettings(talkInstructions = "Keep it short.")
        assertEquals("Keep it short.", VoiceSettings.fromJson(mine.toJson()).instructions)
        assertEquals("", VoiceSettings.fromJson(VoiceSettings(talkInstructions = "").toJson()).instructions) // cleared on purpose: none
    }

    @Test
    fun keepsSpeedInRange() {
        assertEquals(2f, VoiceSettings.fromJson("""{"speed": 9}""").speed)
    }

    @Test
    fun startsFromDefaults() {
        assertEquals(VoiceSettings(), VoiceSettings.fromJson(""))
    }
}
