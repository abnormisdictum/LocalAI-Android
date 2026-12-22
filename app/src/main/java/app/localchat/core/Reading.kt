package app.localchat.core

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import org.json.JSONArray
import org.json.JSONObject

/** The text at [name], "" when there is none. Android's own optString gives the word "null" for a null. */
fun JSONObject.text(name: String): String = if (isNull(name)) "" else optString(name)

/** The text at [name], null when there is none or it is empty. */
fun JSONObject.textOrNull(name: String): String? = text(name).ifEmpty { null }

fun JSONObject.whole(name: String): Long? = if (isNull(name)) null else (opt(name) as? Number)?.toLong()

fun JSONObject.number(name: String): Double? = if (isNull(name)) null else (opt(name) as? Number)?.toDouble()

/** The objects of the list at [name]; anything else in it is left out. */
fun JSONObject.objects(name: String): List<JSONObject> = optJSONArray(name).objects()

fun JSONArray?.objects(): List<JSONObject> = values().filterIsInstance<JSONObject>()

/** The texts of the list at [name]. */
fun JSONObject.texts(name: String): List<String> = optJSONArray(name).texts()

fun JSONArray?.texts(): List<String> = values().filterIsInstance<String>()

/** The names in the object at [name] whose value is true. */
fun JSONObject.switchedOn(name: String): Set<String> = optJSONObject(name)?.let { on -> on.keys().asSequence().filter(on::optBoolean).toSet() }.orEmpty()

private fun JSONArray?.values(): List<Any> = this?.let { list -> List(list.length()) { list.get(it) } }.orEmpty()

/** The first [count] bytes, or all when there are fewer. */
fun InputStream.start(count: Int): ByteArray = ByteArrayOutputStream().also { out -> copyUpTo(count.toLong(), out) }.toByteArray()

/** All bytes, refused when there are more than [limit]. */
fun InputStream.all(limit: Int): ByteArray = ByteArrayOutputStream().also { saveTo(it, limit.toLong()) }.toByteArray()

/** Copies everything to [out], and fails when there is more than [limit]. */
fun InputStream.saveTo(out: OutputStream, limit: Long) {
    copyUpTo(limit, out)
    check(read() < 0) { tr("File too large") }
}

private fun InputStream.copyUpTo(count: Long, out: OutputStream) {
    val buffer = ByteArray(1 shl 16)
    var left = count
    while (left > 0) {
        val got = read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
        if (got < 0) return
        out.write(buffer, 0, got)
        left -= got
    }
}
