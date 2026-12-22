package app.localchat.talk

import android.content.Context
import android.content.res.AssetManager
import app.localchat.core.Http
import app.localchat.core.saveTo
import app.localchat.core.tr
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One model's folder: built into the app ([assets] set, [root] under assets/) or fetched from the
 * server in Developer mode ([assets] null, [root] a folder on the phone). The speech engine reads both.
 */
class ModelFolder(val assets: AssetManager?, private val root: String, private val names: List<String>) {
    /** The file whose name contains [part], as the engine wants its path. */
    fun file(part: String): String = names.firstOrNull { part in it }?.let { "$root/$it" } ?: error(tr("The model has no *{}* file", part))

    /** Like [file], or "" when the model has none. */
    fun optional(part: String): String = runCatching { file(part) }.getOrDefault("")

    fun has(part: String) = names.any { part in it }

    /** The whole of the file whose name contains [part]. */
    fun bytes(part: String): ByteArray = file(part).let { path -> assets?.open(path)?.use { it.readBytes() } ?: File(path).readBytes() }
}

/** Where each of the Talk assistant's phone models is, and fetching replacements from Talk's server. */
object VoiceModels {
    /** Larger than any speech model worth running on a phone. */
    private const val LIMIT = 1L shl 30

    fun folder(context: Context, stage: Stage): ModelFolder {
        val own = fetched(context, stage)
        own.list()?.takeIf { it.isNotEmpty() }?.let { return ModelFolder(null, own.path, it.sorted()) }
        val path = "voice/${stage.folder}"
        return ModelFolder(context.assets, path, context.assets.list(path).orEmpty().sorted())
    }

    /**
     * Fetches a model from [path] on the server: one file, or a .zip of a model's files (the same kinds
     * of files as the built-in one). With a [sha256], the file must match it. Replaces the folder only
     * once all of it is in, and returns the size fetched.
     */
    suspend fun fetch(context: Context, http: Http, stage: Stage, path: String, sha256: String): Long = withContext(Dispatchers.IO) {
        require(path.startsWith("/")) { tr("Give an address on your server, starting with /") }
        val work = File(context.cacheDir, "voice-${stage.folder}").apply { deleteRecursively(); mkdirs() }
        val name = path.substringAfterLast('/').substringBefore('?').ifEmpty { "model" }
        val file = File(work, name)
        try {
            http.call("GET", path, patience = Http.LONG) { from -> (file::outputStream)().use { from.saveTo(it, LIMIT) } }
            val size = file.length()
            if (sha256.isNotBlank()) check(digest(file).equals(sha256.trim(), ignoreCase = true)) { tr("The file does not match its SHA-256") }
            val ready = File(work, "ready").apply { mkdirs() }
            if (name.endsWith(".zip")) unzip(file, ready) else file.renameTo(File(ready, name))
            check(!ready.list().isNullOrEmpty()) { tr("The file holds no model") }
            fetched(context, stage).apply { deleteRecursively(); parentFile?.mkdirs() }.let { check(ready.renameTo(it)) { tr("Could not keep the model") } }
            size
        } finally {
            work.deleteRecursively()
        }
    }

    /** Goes back to the model built into the app. */
    fun reset(context: Context, stage: Stage) {
        fetched(context, stage).deleteRecursively()
    }

    private fun fetched(context: Context, stage: Stage) = File(context.filesDir, "voice/${stage.folder}")

    private fun digest(file: File): String {
        val sha = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input -> val buffer = ByteArray(1 shl 16); generateSequence { input.read(buffer).takeIf { it >= 0 } }.forEach { sha.update(buffer, 0, it) } }
        return sha.digest().joinToString("") { "%02x".format(it) }
    }

    /** Unpacks the files of a .zip flat into [target]; folders inside it are ignored, so nothing lands outside. */
    private fun unzip(zip: File, target: File) = ZipInputStream(zip.inputStream()).use { input ->
        generateSequence { input.nextEntry }.map { it.name.substringAfterLast('/') }.filter { it !in setOf("", ".", "..") }.forEach { name ->
            File(target, name).outputStream().use { input.copyTo(it) }
        }
    }
}
