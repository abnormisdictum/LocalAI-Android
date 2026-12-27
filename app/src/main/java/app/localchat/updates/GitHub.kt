package app.localchat.updates

import app.localchat.core.all
import app.localchat.core.tr
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject

/** Why an update can't go on, in words for the person. Trying again at once wouldn't help. */
class Halt(message: String) : Exception(message)

/**
 * The only code that talks to GitHub, and only [UpdateService] uses it, in its own process. It reads
 * this app's latest release and downloads its APK. It knows nothing of the person's servers, and
 * sends nothing but the app's name. [connect] opens an address; tests have their own.
 */
class GitHub(private val connect: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }) {

    fun latest(): Release = open(URL("https://api.github.com/repos/$REPOSITORY/releases/latest")).run {
        if (responseCode != 200) throw refused()
        Release.github(JSONObject(inputStream.use { it.all(ANSWER_BYTES) }.decodeToString()))
    }

    /** Downloads the APK of [release] to [file], going on after what is there already. */
    suspend fun download(release: Release, file: File) {
        val have = file.length()
        if (have == release.size) return
        val answer = open(URL("https://github.com/$REPOSITORY/releases/download/v${release.version}/${Release.file(release.version)}"), "bytes=$have-".takeIf { have > 0 })
        val goesOn = answer.responseCode == 206 && answer.getHeaderField("Content-Range").orEmpty().startsWith("bytes $have-")
        if (!goesOn && answer.responseCode != 200) {
            file.delete() // what is there may be why it was refused
            throw answer.refused()
        }
        answer.inputStream.use { from ->
            FileOutputStream(file, goesOn).use { to ->
                val part = ByteArray(PART_BYTES)
                var left = release.size - if (goesOn) have else 0
                while (left > 0) {
                    val count = from.read(part, 0, minOf(left, part.size.toLong()).toInt())
                    currentCoroutineContext().ensureActive()
                    if (count < 0) throw IOException("The download ended early")
                    to.write(part, 0, count)
                    left -= count
                }
            }
        }
    }

    /** Opens [url], and follows GitHub to its own file server, but nowhere else. */
    private fun open(url: URL, range: String? = null): HttpURLConnection {
        var at = url
        repeat(HOPS) {
            if (!allowed(at)) throw Halt(tr("GitHub led to another address, so nothing was fetched."))
            val connection = connect(at).apply {
                instanceFollowRedirects = false
                useCaches = false
                connectTimeout = PATIENCE_MS
                readTimeout = PATIENCE_MS
                setRequestProperty("User-Agent", "LocalAI-Android") // Java's own would name the phone
                range?.let { setRequestProperty("Range", it) }
            }
            if (connection.responseCode !in 300..399) return connection
            at = URL(at, connection.getHeaderField("Location").orEmpty())
            connection.disconnect()
        }
        throw Halt(tr("GitHub led to another address, so nothing was fetched."))
    }

    private fun HttpURLConnection.refused() = Halt(tr("GitHub answered with an error ({}).", responseCode))

    companion object {
        private const val REPOSITORY = "abnormisdictum/LocalAI-Android"
        private const val HOPS = 5
        private const val PATIENCE_MS = 30_000
        private const val PART_BYTES = 64 * 1024
        private const val ANSWER_BYTES = 1_000_000

        /** GitHub itself, and the servers it keeps files on. */
        fun allowed(url: URL) = url.protocol == "https" && url.port == -1 && url.userInfo == null &&
            (url.host == "github.com" || url.host == "api.github.com" || url.host.endsWith(".githubusercontent.com"))
    }
}
