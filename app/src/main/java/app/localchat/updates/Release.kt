package app.localchat.updates

import app.localchat.core.objects
import app.localchat.core.text
import org.json.JSONException
import org.json.JSONObject

/** A published version of this app. Its APK has [size] bytes whose SHA-256 is [sha256]; [notes] is what its page on GitHub says. */
data class Release(val version: String, val size: Long, val sha256: String, val notes: String) {
    /** The version code its APK has, by the rule in app/build.gradle.kts: 2.3.6 is 20306. */
    val code: Long = version.split(".").map(String::toLong).let { (major, minor, patch) -> major * 10_000 + minor * 100 + patch }

    /** What is new, a line each. GitHub writes "* What changed by @someone in https://…", of which only the first part is for people. */
    val changes: List<String> get() = notes.lines().filter { it.startsWith("* ") || it.startsWith("- ") }.map { it.drop(2).replace(CREDIT, "").trim() }.filter(String::isNotEmpty)

    fun json(): JSONObject = JSONObject().put("version", version).put("size", size).put("sha256", sha256).put("notes", notes)

    companion object {
        private val VERSION = Regex("""\d{1,4}\.\d{1,2}\.\d{1,2}""")
        private val SHA256 = Regex("[0-9a-f]{64}")
        private val CREDIT = Regex(""" by @\S+ in https://\S+$""")
        private const val NOTES = 20_000

        /** The name every release gives its APK. */
        fun file(version: String) = "LocalAI-Chat-v$version.apk"

        fun read(json: JSONObject) = checked(json.text("version"), json.optLong("size"), json.text("sha256"), json.text("notes"))

        /** What GitHub's API says of a release. */
        fun github(json: JSONObject): Release {
            val version = json.text("tag_name").removePrefix("v")
            val apk = json.objects("assets").find { it.text("name") == file(version) } ?: throw JSONException("No APK in ${json.text("tag_name")}")
            return checked(version, apk.optLong("size"), apk.text("digest").removePrefix("sha256:"), json.text("body").take(NOTES))
        }

        /** The version becomes part of an address and of a file's name, so it is digits and dots or nothing. */
        private fun checked(version: String, size: Long, sha256: String, notes: String): Release {
            if (!VERSION.matches(version) || size <= 0 || !SHA256.matches(sha256)) throw JSONException("Not a release: $version")
            return Release(version, size, sha256, notes)
        }
    }
}
