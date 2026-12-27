package app.localchat.talk

import app.localchat.chat.ChatSettings
import app.localchat.core.ServerConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class TalkSettingsTest {
    @Test
    fun keepsEveryChoice() {
        val settings = TalkSettings(
            serverUrl = "https://talk.example", apiKey = "k", headers = "X-A: 1", agentId = "a1", agentName = "Planner",
            instructions = "Be brief.", temperature = 0.4, topP = 0.8, reasoningEffort = "low", contextSize = 4096,
            onPhone = false, thinkingSound = false, phoneVoice = 3, serverVoice = "af", speed = 1.3f, alwaysListen = true, wakePhrase = "Okay Server", onLockScreen = true,
            talkOver = false, ignoreBackground = false, onlyMyVoice = true, tapToInterrupt = false, continueMinutes = 45, speakAtOnce = true, callBack = false,
            advanced = true, serverStt = "whisper", sources = mapOf(Stage.STT to "/models/stt.zip"), pauseMs = 1200, sensitivity = 0.8f,
            keepGoing = false, thinkOpen = "<t>", thinkClose = "</t>",
        )
        assertEquals(settings, TalkSettings.fromJson(settings.toJson()))
    }

    @Test
    fun talksOnlyToItsOwnServer() {
        assertEquals(ServerConfig("https://talk.example", "k", model = "", headers = "X-A: 1"), TalkSettings(serverUrl = " https://talk.example ", apiKey = "k ", headers = "X-A: 1").connection)
    }

    @Test
    fun keepsAnAgentByItsIdAndAModelByName() {
        val agent = TalkSettings(model = "gemma").answeredBy(Target("qwen3", "a1", "Planner"))
        assertEquals(Target("", "a1", "Planner"), agent.target)
        assertEquals(Target("gemma"), agent.answeredBy(Target("gemma")).target)
        assertEquals("Planner", agent.target.label)
    }

    @Test
    fun promptIsTheDefaultInstructionsUntilChanged() {
        assertEquals(ChatSettings(TalkSettings.DEFAULT_INSTRUCTIONS), TalkSettings().prompt)
        val mine = TalkSettings(instructions = "Keep it short.", temperature = 0.2, reasoningEffort = "none")
        assertEquals(ChatSettings("Keep it short.", temperature = 0.2, reasoningEffort = "none"), TalkSettings.fromJson(mine.toJson()).prompt)
        assertEquals("", TalkSettings.fromJson(TalkSettings(instructions = "").toJson()).prompt.systemPrompt) // cleared on purpose: none
    }

    @Test
    fun keepsSpeedInRange() {
        assertEquals(2f, TalkSettings.fromJson("""{"speed": 9}""").speed)
    }

    @Test
    fun startsFromDefaults() {
        assertEquals(TalkSettings(), TalkSettings.fromJson(""))
    }
}
