package app.localchat.voice

import org.json.JSONObject

/** The four models talk mode runs on the phone, each in its own folder (assets/voice/<folder> when built in). */
enum class Stage(val folder: String, val label: String) {
    WAKE("wake", "Wake phrase model"),
    VAD("vad", "Voice detection model"),
    STT("stt", "Speech to text model"),
    TTS("tts", "Voice model"),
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
) {
    fun toJson(): String = JSONObject()
        .put("onPhone", onPhone).put("readAloud", readAloud).put("alwaysListen", alwaysListen).put("wakePhrase", wakePhrase)
        .put("phoneVoice", phoneVoice).put("serverStt", serverStt).put("serverTts", serverTts).put("serverVoice", serverVoice)
        .put("pauseMs", pauseMs).put("sensitivity", sensitivity.toDouble()).put("keepGoing", keepGoing)
        .put("sources", JSONObject(sources.mapKeys { it.key.folder }))
        .toString()

    companion object {
        /** The phone's voices (KittenTTS speakers, in the model's order). */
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
            )
        }
    }
}
