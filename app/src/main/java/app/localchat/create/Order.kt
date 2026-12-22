package app.localchat.create

import androidx.compose.runtime.key
import app.localchat.core.all
import app.localchat.core.text
import app.localchat.core.tr
import kotlin.random.Random
import kotlinx.coroutines.flow.filterNot
import org.json.JSONObject

/** What can be made: [flag] is the ability a model needs for it, and [feature] what the person must be allowed to use. */
enum class Craft(private val words: String, private val more: String, val flag: String, val feature: String) {
    PICTURE("Picture", "Make, change, enlarge", "FLAG_IMAGE", "images"),
    VIDEO("Video", "From words or a picture", "FLAG_VIDEO", "video"),
    SPEECH("Speech", "Any text, any voice", "FLAG_TTS", "audio_speech"),
    MUSIC("Music and sound", "Songs and effects", "FLAG_SOUND_GENERATION", "sound"),
    WRITE("Write down speech", "Who said what, subtitles", "FLAG_TRANSCRIPT", "audio_transcription"),
    OBJECT("3D object", "From a picture", "FLAG_3D", "images"),
    CLEAN("Clean up a recording", "Clearer voice, less echo", "FLAG_AUDIO_TRANSFORM", "audio_transform"),
    EDIT("Edit with words", "", "FLAG_IMAGE", "images"),
    PAINT("Paint an area", "", "FLAG_IMAGE", "images"),
    ENLARGE("Enlarge", "", "FLAG_UPSCALE", "images"),
    SIMPLIFY("Fewer corners", "", "FLAG_3D", "images");

    val title get() = tr(words)
    val line get() = tr(more)

    /** Whether it starts from nothing but words or a file of the person's; the others change something made before. */
    val starts get() = line.isNotEmpty()
}

/** The part a file plays in an [Order]. */
enum class Role(private val words: String) {
    PICTURE("Picture"), START("Start picture"), END("End picture"), MASK("Painted area"), SOUND("Recording"), REFERENCE("The voice it should have"), MESH("3D object");

    val label get() = tr(words)
}

/**
 * Something to make: the [craft], the person's [words], the [model], its [choices] by the server's own
 * names, and its [files], each a path in the person's files or, until it is sent, an address on this
 * phone. Saved beside what came of it, it says how that was made.
 */
data class Order(
    val craft: Craft,
    val words: String = "",
    val model: String = "",
    val choices: Map<String, String> = emptyMap(),
    val files: Map<Role, String> = emptyMap(),
) {
    /** What is missing, in words; null when it can be made. */
    val problem: String?
        get() = when {
            model.isBlank() -> tr("Your server has no model for this yet.")
            words.isBlank() && craft in setOf(Craft.PICTURE, Craft.SPEECH, Craft.MUSIC, Craft.EDIT, Craft.PAINT) -> tr("Say what to make.")
            craft == Craft.VIDEO && words.isBlank() && files.isEmpty() -> tr("Say what should happen, or choose a picture to start from.")
            else -> needs.firstOrNull { it !in files }?.let { tr("Choose: {}.", it.label.lowercase()) }
        }

    private val needs
        get() = when (craft) {
            Craft.EDIT, Craft.ENLARGE, Craft.OBJECT -> listOf(Role.PICTURE)
            Craft.PAINT -> listOf(Role.PICTURE, Role.MASK)
            Craft.WRITE -> listOf(Role.SOUND)
            Craft.CLEAN -> if (choices["for"] == "voice") listOf(Role.SOUND, Role.REFERENCE) else listOf(Role.SOUND)
            Craft.SIMPLIFY -> listOf(Role.MESH)
            else -> emptyList()
        }

    fun with(choice: String, value: String?) = copy(choices = if (value.isNullOrEmpty()) choices - choice else choices + (choice to value))

    fun with(role: Role, file: String?) = copy(files = if (file == null) files - role else files + (role to file))

    /** With a number to draw from where the craft takes one, so the same order can be made again. */
    fun seeded() = if (craft in SEEDED && "seed" !in choices) with("seed", Random.nextInt(1, 1_000_000).toString()) else this

    /** A name for what comes of it: the start of the words, or the file it was made from. */
    fun title(): String = words.lineSequence().first().filterNot { it in "/\\:*?\"<>|" || it.isISOControl() }.trim().let { if (it.length > 40) it.take(40).substringBeforeLast(' ') else it }.trim('.', ' ')
        .ifEmpty { files.values.firstOrNull()?.takeIf { it.startsWith("/") }?.substringAfterLast('/')?.substringBeforeLast('.') ?: craft.title }

    fun json(): String = JSONObject().put("craft", craft.name).put("words", words).put("model", model)
        .put("choices", JSONObject(choices)).put("files", JSONObject(files.mapKeys { it.key.name })).toString()

    companion object {
        private val SEEDED = setOf(Craft.PICTURE, Craft.VIDEO, Craft.OBJECT, Craft.EDIT, Craft.PAINT)

        /** The order that [json] keeps; null when it isn't one this version of the app knows. */
        fun of(json: String): Order? = runCatching {
            val order = JSONObject(json)
            fun map(name: String) = order.optJSONObject(name)?.let { all -> all.keys().asSequence().associateWith { all.text(it) } }.orEmpty()
            Order(Craft.valueOf(order.getString("craft")), order.text("words"), order.text("model"), map("choices"), map("files").mapKeys { Role.valueOf(it.key) })
        }.getOrNull()

        /** What the person's [words] sound like they want, before they choose. */
        fun guess(words: String): Craft = HINTS.entries.firstOrNull { (_, hint) -> hint.containsMatchIn(words) }?.key ?: Craft.PICTURE

        private val HINTS = mapOf(
            Craft.VIDEO to Regex("\\b(video|clip|film|animation|moving)\\b", RegexOption.IGNORE_CASE),
            Craft.MUSIC to Regex("\\b(song|music|melody|tune|beat|sound of|jingle|soundtrack)\\b", RegexOption.IGNORE_CASE),
            Craft.SPEECH to Regex("^(say|read|speak|tell)\\b|\\bread (this )?aloud\\b", RegexOption.IGNORE_CASE),
        )
    }
}
