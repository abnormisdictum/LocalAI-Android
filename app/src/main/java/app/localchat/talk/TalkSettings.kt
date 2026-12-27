package app.localchat.talk

import app.localchat.chat.ChatSettings
import app.localchat.chat.ThinkTags
import app.localchat.core.Http
import app.localchat.core.ServerConfig
import app.localchat.core.text
import app.localchat.core.tr
import org.json.JSONObject

/** The models the Talk assistant runs on the phone, each in its own folder (assets/voice/<folder> when built in). */
enum class Stage(val folder: String, private val words: String) {
    WAKE("wake", "Wake phrase model"),
    VAD("vad", "Voice detection model"),
    STT("stt", "Speech to text model"),
    TTS("tts", "Voice model"),
    SPEAKER("speaker", "Your-voice model");

    val label get() = tr(words)
}

/** Who answers a talk: a saved agent (by [agentId], called [agentName]), or else [model] ("" until one is picked: the server's first). */
data class Target(val model: String, val agentId: String = "", val agentName: String = "") {
    val isAgent get() = agentId.isNotEmpty()
    val label get() = agentName.ifBlank { model.ifBlank { tr("First model") } }
}

/**
 * Everything the Talk assistant is set to, kept on this phone apart from the app's own settings:
 * its own server connection, who answers, the prompt its threads start with, speech, interrupting,
 * threads, and the advanced choices (which stay set when advanced settings are turned off).
 * [sources] says which phone models came from the server, by the address they were fetched from.
 */
data class TalkSettings(
    val serverUrl: String = "",
    val apiKey: String = "",
    val headers: String = "",
    /** Where the same server is reached from outside the home; "" when [serverUrl] works everywhere. */
    val awayUrl: String = "",
    val model: String = "",
    val agentId: String = "",
    val agentName: String = "",
    /** The person's own instructions; null until they change [DEFAULT_INSTRUCTIONS], so a better default still reaches them. */
    val instructions: String? = null,
    val temperature: Double? = null,
    val topP: Double? = null,
    val reasoningEffort: String = "",
    val contextSize: Int = 0,
    val onPhone: Boolean = true,
    val readAloud: Boolean = true,
    /** A soft tick now and then while a reply is waited for. */
    val thinkingSound: Boolean = true,
    val phoneVoice: Int = 1,
    val serverVoice: String = "",
    /** How fast replies are read: 1 is the voice's own pace. */
    val speed: Float = 1f,
    val alwaysListen: Boolean = false,
    val wakePhrase: String = "Hey Local",
    /** Whether the wake phrase also opens a talk on a locked phone. */
    val onLockScreen: Boolean = false,
    val talkOver: Boolean = true,
    val ignoreBackground: Boolean = true,
    val onlyMyVoice: Boolean = false,
    val tapToInterrupt: Boolean = true,
    /** A talk started within this many minutes of a thread's last message carries on in it; 0 always starts a new one. */
    val continueMinutes: Int = 30,
    /** Whether an agent that starts a talk begins to speak by itself when it can; otherwise it rings and waits for a tap. */
    val speakAtOnce: Boolean = false,
    /** Whether an automation that the person agrees to in a talk starts a talk when it has run. */
    val callBack: Boolean = true,
    val advanced: Boolean = false,
    val serverStt: String = "",
    val serverTts: String = "",
    val sources: Map<Stage, String> = emptyMap(),
    val pauseMs: Int = 800,
    val sensitivity: Float = 0.5f,
    val keepGoing: Boolean = true,
    val thinkOpen: String = "",
    val thinkClose: String = "",
) {
    /** Talk's own server: it never sends anything anywhere else. */
    val connection get() = ServerConfig(serverUrl.trim(), apiKey.trim(), model = "", headers = headers.trim(), away = awayUrl.trim())

    /** The way to it. */
    val http get() = Http(connection)

    val target get() = Target(model, agentId, agentName)

    /** What each new talk thread is set to: the instructions as its system prompt, and the model settings. */
    val prompt get() = ChatSettings((instructions ?: DEFAULT_INSTRUCTIONS).trim(), temperature, topP, reasoningEffort = reasoningEffort, contextSize = contextSize)

    val thinkTags get() = ThinkTags(thinkOpen.trim(), thinkClose.trim())

    fun answeredBy(next: Target) = copy(model = if (next.isAgent) "" else next.model, agentId = next.agentId, agentName = next.agentName)

    fun toJson(): String = JSONObject()
        .put("serverUrl", serverUrl).put("apiKey", apiKey).put("headers", headers).put("awayUrl", awayUrl)
        .put("model", model).put("agentId", agentId).put("agentName", agentName)
        .putOpt("instructions", instructions).putOpt("temperature", temperature).putOpt("topP", topP)
        .put("reasoningEffort", reasoningEffort).put("contextSize", contextSize)
        .put("onPhone", onPhone).put("readAloud", readAloud).put("thinkingSound", thinkingSound).put("phoneVoice", phoneVoice).put("serverVoice", serverVoice).put("speed", speed.toDouble())
        .put("alwaysListen", alwaysListen).put("wakePhrase", wakePhrase).put("onLockScreen", onLockScreen)
        .put("talkOver", talkOver).put("ignoreBackground", ignoreBackground).put("onlyMyVoice", onlyMyVoice).put("tapToInterrupt", tapToInterrupt)
        .put("continueMinutes", continueMinutes).put("speakAtOnce", speakAtOnce).put("callBack", callBack)
        .put("advanced", advanced).put("serverStt", serverStt).put("serverTts", serverTts).put("sources", JSONObject(sources.mapKeys { it.key.folder }))
        .put("pauseMs", pauseMs).put("sensitivity", sensitivity.toDouble()).put("keepGoing", keepGoing)
        .put("thinkOpen", thinkOpen).put("thinkClose", thinkClose)
        .toString()

    companion object {
        /** That replies are heard, not read: plain spoken sentences in one short paragraph, and a marked goodbye. */
        const val DEFAULT_INSTRUCTIONS = "Your replies are read aloud by a text-to-speech voice. Answer in plain spoken sentences, as one short paragraph. Use no Markdown, lists, headings, tables, code, links or emoji. Write numbers, symbols and units so they read naturally aloud. When the user is ending the conversation, say a short goodbye and end your reply with ${Spoken.END}"

        /** The reading speeds offered. */
        val SPEEDS = 0.5f..2f

        /** The phone's voices (KittenTTS speakers, in the model's order). */
        val phoneVoices = listOf("Jasper", "Bella", "Bruno", "Luna", "Hugo", "Rosie", "Leo", "Kiki")

        /** Settings saved by [toJson]; anything missing keeps its default. */
        fun fromJson(text: String): TalkSettings {
            val json = runCatching { JSONObject(text) }.getOrElse { JSONObject() }
            val sources = json.optJSONObject("sources")
            val d = TalkSettings()
            return TalkSettings(
                serverUrl = json.text("serverUrl"),
                apiKey = json.text("apiKey"),
                headers = json.text("headers"),
                awayUrl = json.text("awayUrl"),
                model = json.text("model"),
                agentId = json.text("agentId"),
                agentName = json.text("agentName"),
                instructions = if (json.has("instructions")) json.getString("instructions") else null,
                temperature = if (json.has("temperature")) json.getDouble("temperature") else null,
                topP = if (json.has("topP")) json.getDouble("topP") else null,
                reasoningEffort = json.text("reasoningEffort"),
                contextSize = json.optInt("contextSize").coerceAtLeast(0),
                onPhone = json.optBoolean("onPhone", d.onPhone),
                readAloud = json.optBoolean("readAloud", d.readAloud),
                thinkingSound = json.optBoolean("thinkingSound", d.thinkingSound),
                phoneVoice = json.optInt("phoneVoice", d.phoneVoice).coerceIn(phoneVoices.indices),
                serverVoice = json.text("serverVoice"),
                speed = json.optDouble("speed", d.speed.toDouble()).toFloat().coerceIn(SPEEDS),
                alwaysListen = json.optBoolean("alwaysListen", d.alwaysListen),
                wakePhrase = json.optString("wakePhrase", d.wakePhrase),
                onLockScreen = json.optBoolean("onLockScreen", d.onLockScreen),
                talkOver = json.optBoolean("talkOver", d.talkOver),
                ignoreBackground = json.optBoolean("ignoreBackground", d.ignoreBackground),
                onlyMyVoice = json.optBoolean("onlyMyVoice", d.onlyMyVoice),
                tapToInterrupt = json.optBoolean("tapToInterrupt", d.tapToInterrupt),
                continueMinutes = json.optInt("continueMinutes", d.continueMinutes).coerceIn(0, 120),
                speakAtOnce = json.optBoolean("speakAtOnce", d.speakAtOnce),
                callBack = json.optBoolean("callBack", d.callBack),
                advanced = json.optBoolean("advanced", d.advanced),
                serverStt = json.text("serverStt"),
                serverTts = json.text("serverTts"),
                sources = Stage.entries.mapNotNull { stage -> sources?.optString(stage.folder)?.takeIf(String::isNotEmpty)?.let { stage to it } }.toMap(),
                pauseMs = json.optInt("pauseMs", d.pauseMs),
                sensitivity = json.optDouble("sensitivity", d.sensitivity.toDouble()).toFloat(),
                keepGoing = json.optBoolean("keepGoing", d.keepGoing),
                thinkOpen = json.text("thinkOpen"),
                thinkClose = json.text("thinkClose"),
            )
        }
    }
}
