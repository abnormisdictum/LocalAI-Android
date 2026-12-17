package app.localchat.voice

import org.json.JSONObject

/** The models talk mode runs on the phone, each in its own folder (assets/voice/<folder> when built in). */
enum class Stage(val folder: String, val label: String) {
    WAKE("wake", "Wake phrase model"),
    VAD("vad", "Voice detection model"),
    STT("stt", "Speech to text model"),
    TTS("tts", "Voice model"),
    SPEAKER("speaker", "Your-voice model"),
}

/**
 * Talk mode's choices, kept on this phone. Everything set in Developer mode stays set after it is
 * turned off. [sources] says which models came from the server, by the address they were fetched from.
 */
data class VoiceSettings(
    val onPhone: Boolean = true,
    val readAloud: Boolean = true,
    val alwaysListen: Boolean = false,
    val wakePhrase: String = "Hey Local",
    val phoneVoice: Int = 1,
    val serverStt: String = "",
    val serverTts: String = "",
    val serverVoice: String = "",
    val pauseMs: Int = 800,
    val sensitivity: Float = 0.5f,
    val keepGoing: Boolean = true,
    val sources: Map<Stage, String> = emptyMap(),
    /** Who talks back: a saved agent ([talkAgent] id, shown as [talkAgentName]) or, when none, [talkModel] ("" for the app's model). */
    val talkModel: String = "",
    val talkAgent: String = "",
    val talkAgentName: String = "",
    /** How fast replies are read: 1 is the voice's own pace. */
    val speed: Float = 1f,
    val talkOver: Boolean = true,
    val ignoreBackground: Boolean = true,
    val onlyMyVoice: Boolean = false,
    val tapToInterrupt: Boolean = true,
    val voiceProject: Boolean = true,
    /** A talk started within this many minutes of the last one's last message carries on in its chat; 0 always starts a new one. */
    val continueMinutes: Int = 30,
    /** The person's own talk instructions; null until they change [DEFAULT_INSTRUCTIONS], so a better default still reaches them. */
    val talkInstructions: String? = null,
) {
    /** What every new talk chat is told: the person's instructions, or else the default ones. */
    val instructions get() = talkInstructions ?: DEFAULT_INSTRUCTIONS

    fun toJson(): String = JSONObject()
        .put("onPhone", onPhone).put("readAloud", readAloud).put("alwaysListen", alwaysListen).put("wakePhrase", wakePhrase)
        .put("phoneVoice", phoneVoice).put("serverStt", serverStt).put("serverTts", serverTts).put("serverVoice", serverVoice)
        .put("pauseMs", pauseMs).put("sensitivity", sensitivity.toDouble()).put("keepGoing", keepGoing)
        .put("sources", JSONObject(sources.mapKeys { it.key.folder }))
        .put("talkModel", talkModel).put("talkAgent", talkAgent).put("talkAgentName", talkAgentName).put("speed", speed.toDouble())
        .put("talkOver", talkOver).put("ignoreBackground", ignoreBackground).put("onlyMyVoice", onlyMyVoice).put("tapToInterrupt", tapToInterrupt)
        .put("voiceProject", voiceProject).put("continueMinutes", continueMinutes).putOpt("talkInstructions", talkInstructions)
        .toString()

    companion object {
        /** That replies are heard, not read: plain spoken sentences in one short paragraph. */
        const val DEFAULT_INSTRUCTIONS = "Your replies are read aloud by a text-to-speech voice. Answer in plain spoken sentences, as one short paragraph. " +
            "Use no Markdown, lists, headings, tables, code, links or emoji. Write numbers, symbols and units so they read naturally aloud. " +
            "When the user is ending the conversation, say a short goodbye and end your reply with ${Spoken.END}"

        /** The phone's voices (KittenTTS speakers, in the model's order). */
        /** The reading speeds offered. */
        val SPEEDS = 0.5f..2f

        val phoneVoices = listOf("Jasper", "Bella", "Bruno", "Luna", "Hugo", "Rosie", "Leo", "Kiki")

        /** Settings saved by [toJson]; anything missing keeps its default. */
        fun fromJson(text: String): VoiceSettings {
            val json = runCatching { JSONObject(text) }.getOrElse { JSONObject() }
            val sources = json.optJSONObject("sources")
            val default = VoiceSettings()
            return VoiceSettings(
                onPhone = json.optBoolean("onPhone", default.onPhone),
                readAloud = json.optBoolean("readAloud", default.readAloud),
                alwaysListen = json.optBoolean("alwaysListen", default.alwaysListen),
                wakePhrase = json.optString("wakePhrase", default.wakePhrase),
                phoneVoice = json.optInt("phoneVoice", default.phoneVoice).coerceIn(phoneVoices.indices),
                serverStt = json.optString("serverStt"),
                serverTts = json.optString("serverTts"),
                serverVoice = json.optString("serverVoice"),
                pauseMs = json.optInt("pauseMs", default.pauseMs),
                sensitivity = json.optDouble("sensitivity", default.sensitivity.toDouble()).toFloat(),
                keepGoing = json.optBoolean("keepGoing", default.keepGoing),
                sources = Stage.entries.mapNotNull { stage -> sources?.optString(stage.folder)?.takeIf(String::isNotEmpty)?.let { stage to it } }.toMap(),
                talkModel = json.optString("talkModel"),
                talkAgent = json.optString("talkAgent"),
                talkAgentName = json.optString("talkAgentName"),
                speed = json.optDouble("speed", default.speed.toDouble()).toFloat().coerceIn(SPEEDS),
                talkOver = json.optBoolean("talkOver", default.talkOver),
                ignoreBackground = json.optBoolean("ignoreBackground", default.ignoreBackground),
                onlyMyVoice = json.optBoolean("onlyMyVoice", default.onlyMyVoice),
                tapToInterrupt = json.optBoolean("tapToInterrupt", default.tapToInterrupt),
                voiceProject = json.optBoolean("voiceProject", default.voiceProject),
                continueMinutes = json.optInt("continueMinutes", default.continueMinutes).coerceIn(0, 120),
                talkInstructions = if (json.has("talkInstructions")) json.getString("talkInstructions") else null,
            )
        }
    }
}
