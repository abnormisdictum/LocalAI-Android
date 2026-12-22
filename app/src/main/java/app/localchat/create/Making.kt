package app.localchat.create

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import app.localchat.chat.stamp
import app.localchat.core.Body
import app.localchat.core.Http
import app.localchat.core.Upload
import app.localchat.core.objects
import app.localchat.core.optional
import app.localchat.core.start
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.files.Files
import java.io.File
import java.util.Base64
import kotlinx.coroutines.flow.filterNot
import org.json.JSONObject

/** Where creations are kept in the person's files, what they were made from, and how. */
object Studio {
    const val FOLDER = "/Create"
    private const val SOURCES = "$FOLDER/Sources"
    private const val RECIPES = "$FOLDER/Recipes"

    /** Media takes as long as it takes, and the server says nothing until it is done. */
    private const val PATIENCE = 3 * 60 * 60 * 1000

    /**
     * Makes [order] and keeps what came of it, and how it was made, in the person's files; gives the
     * paths. [open] reads a file the person chose on this phone; [work] is a folder for copies.
     */
    suspend fun make(http: Http, order: Order, work: File, open: (String) -> Upload): List<String> {
        val files = order.files.mapValues { (role, file) ->
            if (file.startsWith("/")) File(work, "$role." + file.substringAfterLast('.')).also { copy -> Files.save(http, Files.parcel(file), copy::outputStream) }
            else File(work, "$role." + open(file).name.substringAfterLast('.')).also { copy -> open(file).open().use { from -> copy.outputStream().use(from::copyTo) } }
        }
        val made = produce(http, order, files, File(work, "made").apply { mkdirs() })
        listOf(FOLDER, SOURCES, RECIPES).forEach { ensure(http, it) }
        val stamp = stamp()
        val sources = order.files.mapValues { (role, file) ->
            if (file.startsWith("/")) file else keep(http, SOURCES, files.getValue(role), "${order.title()} ${role.label.lowercase()} $stamp")
        }
        val recipe = order.copy(files = sources).json().toByteArray()
        return made.mapIndexed { index, file ->
            keep(http, FOLDER, file, "${order.title()} $stamp" + if (made.size > 1) " ${index + 1}" else "").also { path ->
                Files.upload(http, RECIPES, Upload(Files.name(path) + ".json", "application/json", recipe.size.toLong()) { recipe.inputStream() }, 0, replace = true)
            }
        }
    }

    /** How the creation at [path] was made; null when that isn't known. */
    suspend fun recipe(http: Http, path: String): Order? = optional(null) { Order.of(Files.text(http, Files.inside(RECIPES, Files.name(path) + ".json")).first) }

    /** What was made, newest first. */
    suspend fun work(http: Http) = optional(emptyList()) { Files.list(http, FOLDER).entries.filterNot { it.folder }.sortedByDescending { it.modified } }

    private suspend fun ensure(http: Http, folder: String) {
        if (Files.list(http, Files.parent(folder)).entries.none { it.path == folder }) Files.makeFolder(http, folder)
    }

    /** Saves [transcript] in place of the one at [path]. */
    suspend fun rewrite(http: Http, path: String, transcript: Transcript) = transcript.srt().toByteArray().let { bytes ->
        Files.upload(http, Files.parent(path), Upload(Files.name(path), "application/x-subrip", bytes.size.toLong()) { bytes.inputStream() }, 0, replace = true)
    }

    /** Puts [file] into [folder] as [name] with the ending its content asks for; gives its path. */
    private suspend fun keep(http: Http, folder: String, file: File, name: String): String {
        val full = name + "." + ending(file)
        Files.upload(http, folder, Upload(full, size = file.length(), open = file::inputStream), 0, replace = false)
        return Files.inside(folder, full)
    }

    /** Asks the server for [order]; what it gives is put into [out]. */
    private suspend fun produce(http: Http, order: Order, files: Map<Role, File>, out: File): List<File> {
        val choice = order.choices
        val json = JSONObject().put("model", order.model)
        fun JSONObject.choices(vararg names: String) = apply { names.forEach { name -> choice[name]?.let { put(name, it.toIntOrNull() ?: it.toDoubleOrNull() ?: it) } } }
        fun sent(role: Role) = files[role]?.let { file -> Upload(file.name, Files.mime(file.name), file.length(), file::inputStream) }
        fun form(path: String, vararg parts: Pair<String, Role>, fields: Map<String, String> = emptyMap()) =
            path to Body.Form(mapOf("model" to order.model) + fields, parts.mapNotNull { (field, role) -> sent(role)?.let { field to it } })
        val pictured = mapOf("prompt" to order.words, "response_format" to "url") + choice.filterKeys { it == "size" }
        val (path, body) = when (order.craft) {
            Craft.PICTURE -> "/v1/images/generations" to Body.Json(
                json.put("prompt", order.words + choice["without"]?.let { "|$it" }.orEmpty()).put("response_format", "url").choices("size", "n", "seed", "step"),
            )
            Craft.EDIT -> form("/v1/images/edits", "image" to Role.PICTURE, fields = pictured)
            Craft.PAINT -> form("/v1/images/inpainting", "image" to Role.PICTURE, "mask" to Role.MASK, fields = pictured)
            Craft.ENLARGE -> form("/v1/images/upscale", "image" to Role.PICTURE, fields = mapOf("scale" to (choice["scale"] ?: "4")))
            Craft.VIDEO -> "/video" to Body.Json(
                json.put("prompt", order.words).put("response_format", "url").choices("size", "fps", "seed").putOpt("seconds", choice["seconds"])
                    .putOpt("start_image", files[Role.START]?.base64()).putOpt("end_image", files[Role.END]?.base64()),
            )
            Craft.SPEECH -> "/tts" to Body.Json(json.put("input", order.words).put("response_format", "wav").choices("voice", "language", "speed"))
            Craft.MUSIC -> "/v1/sound-generation" to Body.Json(
                JSONObject().put("model_id", order.model).put("text", order.words).choices("duration_seconds").putOpt("lyrics", choice["lyrics"]).putOpt("instrumental", choice["instrumental"]?.toBoolean()),
            )
            Craft.OBJECT -> "/3d/generations" to Body.Json(json.put("image", files.getValue(Role.PICTURE).base64()).put("response_format", "url").choices("seed").putOpt("quality", choice["quality"]).putOpt("background", choice["background"]))
            Craft.SIMPLIFY -> form("/3d/remesh", "mesh" to Role.MESH, fields = mapOf("detail" to (choice["detail"] ?: "2")))
            Craft.CLEAN -> form("/audio/transformations", "audio" to Role.SOUND, "reference" to Role.REFERENCE, fields = if (choice["for"] == "clear") mapOf("params[noise_gate]" to "true") else emptyMap())
            Craft.WRITE -> form("/v1/audio/transcriptions", "file" to Role.SOUND, fields = mapOf("response_format" to "verbose_json", "diarize" to "true") + choice.filterKeys { it == "language" })
        }
        val answer = File(out, "0").also { file -> http.call("POST", path, body, PATIENCE) { from -> file.outputStream().use(from::copyTo) } }
        if (order.craft == Craft.WRITE) return listOf(answer.apply { writeText(Transcript.of(JSONObject(readText())).srt()) })
        val items = answer.takeIf { it.startsWith("{") }?.let { JSONObject(it.readText()).objects("data") } ?: return listOf(answer)
        return items.mapIndexed { index, item ->
            File(out, "${index + 1}").also { file ->
                val inline = item.text("b64_json")
                if (inline.isNotEmpty()) file.writeBytes(Base64.getMimeDecoder().decode(inline))
                else http.call("GET", generated(item.getString("url")), patience = Http.LONG) { from -> file.outputStream().use(from::copyTo) }
            }
        }.also { check(it.isNotEmpty()) { tr("The server made nothing. Please try again.") } }
    }

    /** Where a creation is on the server. It names itself by the address it believes to have, which behind a proxy may be another. */
    fun generated(url: String): String {
        val at = url.indexOf("/generated-")
        check(at >= 0) { tr("The server gave an address this app doesn't open.") }
        return url.substring(at)
    }

    private fun File.base64(): String = Base64.getEncoder().encodeToString(readBytes())

    private fun File.startsWith(text: String) = inputStream().use { it.start(text.length) }.decodeToString() == text

    /** The ending of a file's name, told by how its content starts. */
    fun ending(file: File): String {
        val head = file.inputStream().use { it.start(16) }
        val text = String(head, Charsets.ISO_8859_1)
        return when {
            text.startsWith("\u0089PNG") -> "png"
            text.startsWith("\u00FF\u00D8") -> "jpg"
            text.startsWith("RIFF") -> if (text.startsWith("WEBP", 8)) "webp" else "wav"
            text.startsWith("GIF8") -> "gif"
            text.startsWith("OggS") -> "ogg"
            text.startsWith("fLaC") -> "flac"
            text.startsWith("glTF") -> "glb"
            text.startsWith("ftypM4A", 4) -> "m4a"
            text.startsWith("ftyp", 4) -> "mp4"
            text.startsWith("\u001A\u0045\u00DF\u00A3") -> "webm"
            text.startsWith("ID3") || (head.size > 1 && head[0] == 0xFF.toByte() && head[1].toInt() and 0xE0 == 0xE0) -> "mp3"
            text.startsWith("1\n") || text.isEmpty() -> "srt"
            else -> file.extension.ifEmpty { "bin" }
        }
    }
}
