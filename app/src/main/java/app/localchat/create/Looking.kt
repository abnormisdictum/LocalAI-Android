package app.localchat.create

import android.graphics.Bitmap
import androidx.compose.foundation.layout.size
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import app.localchat.core.Body
import app.localchat.core.Http
import app.localchat.core.objects
import app.localchat.core.text
import app.localchat.core.tr
import java.io.ByteArrayOutputStream
import java.util.Base64
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import org.json.JSONObject

/** Something found in a picture: [name], how sure the server is (0 to 1), and where, in parts of the picture's width and height. */
data class Found(val name: String, val sure: Double, val left: Float, val top: Float, val width: Float, val height: Float)

/** Someone the server knows by face or voice as [id]. */
data class Known(val id: String, val name: String, val sure: Double)

/** Which recognition the server is asked for; both work the same way. */
enum class Sense(val path: String, val field: String, val flag: String, val feature: String) {
    FACE("/v1/face", "img", "FLAG_FACE_RECOGNITION", "face_recognition"),
    VOICE("/v1/voice", "audio", "FLAG_SPEAKER_RECOGNITION", "voice_recognition"),
}

/** Looks into pictures and recordings with the server's models. */
object Looking {
    /** The longest side of a picture that is looked into; more shows a model nothing new. */
    private const val SIDE = 1600

    /** [picture] as it is sent. */
    fun small(picture: Bitmap): Bitmap {
        val factor = SIDE.toFloat() / maxOf(picture.width, picture.height)
        return if (factor >= 1) picture else picture.scale((picture.width * factor).toInt().coerceAtLeast(1), (picture.height * factor).toInt().coerceAtLeast(1))
    }

    /** What [model] sees in [picture], only [words] when some are given, from [from] sure. */
    suspend fun things(http: Http, model: String, picture: Bitmap, words: String = "", from: Float = 0f): List<Found> {
        val body = JSONObject().put("model", model).put("image", base64(picture)).put("threshold", from.toDouble())
        if (words.isNotBlank()) body.put("prompt", words.trim())
        return found(ask(http, "/v1/detection", body), picture.width, picture.height)
    }

    fun found(answer: JSONObject, width: Int, height: Int) = answer.objects("detections").map {
        fun at(name: String, of: Int) = (it.optDouble(name, 0.0) / of).toFloat().coerceIn(0f, 1f)
        Found(it.text("class_name"), it.optDouble("confidence", 0.0), at("x", width), at("y", height), at("width", width), at("height", height))
    }.sortedByDescending(Found::sure)

    /** How far away everything in [picture] is, as a picture of its own: the nearer, the brighter. */
    suspend fun depth(http: Http, model: String, picture: Bitmap): Bitmap {
        val answer = ask(http, "/v1/depth", JSONObject().put("model", model).put("image", base64(picture)).put("include_depth", true))
        val (width, height) = answer.optInt("width") to answer.optInt("height")
        val values = answer.optJSONArray("depth")
        check(values != null && width > 0 && height > 0 && values.length() >= width * height) { tr("The server found no depth in this picture.") }
        return Bitmap.createBitmap(shades(FloatArray(width * height) { values.optDouble(it, 0.0).toFloat() }), width, height, Bitmap.Config.ARGB_8888)
    }

    /** Greys for distances: white for the nearest, black for the farthest. */
    fun shades(distances: FloatArray): IntArray {
        val real = distances.filter(Float::isFinite)
        val near = real.minOrNull() ?: 0f
        val span = ((real.maxOrNull() ?: 0f) - near).takeIf { it > 0 } ?: 1f
        return IntArray(distances.size) { at -> (if (distances[at].isFinite()) 255 - ((distances[at] - near) / span * 255).toInt() else 0).let { grey -> 255 shl 24 or (grey shl 16) or (grey shl 8) or grey } }
    }

    /** Whom the server takes [sample] (a picture or a recording) for; null when it knows no one like that. */
    suspend fun who(http: Http, sense: Sense, model: String, sample: String): Known? =
        ask(http, sense.path + "/identify", JSONObject().put("model", model).put(sense.field, sample).put("top_k", 1))
            .objects("matches").firstOrNull { it.optBoolean("match") }?.let { Known(it.text("id"), it.text("name"), it.optDouble("confidence", 0.0).let { sure -> if (sure > 1) sure / 100 else sure }) }

    /** The server remembers [sample] as [name] from now on. */
    suspend fun remember(http: Http, sense: Sense, model: String, sample: String, name: String) =
        ask(http, sense.path + "/register", JSONObject().put("model", model).put(sense.field, sample).put("name", name))

    suspend fun forget(http: Http, sense: Sense, id: String) = http.post(sense.path + "/forget", JSONObject().put("id", id))

    /** What the server guesses about the person in [sample], in words; "" when its model guesses nothing. */
    suspend fun guess(http: Http, sense: Sense, model: String, sample: String): String =
        guess(ask(http, sense.path + "/analyze", JSONObject().put("model", model).put(sense.field, sample)))

    fun guess(answer: JSONObject): String = (answer.objects("faces") + answer.objects("segments")).firstOrNull()?.let { person ->
        listOf(
            person.optDouble("age", 0.0).let { if (it > 0) tr("about {}", Math.round(it)) else "" },
            person.text("dominant_gender"), person.text("dominant_race"), person.text("dominant_emotion"),
        ).filter(String::isNotEmpty).joinToString(", ") { it.lowercase() }
    }.orEmpty()

    fun base64(picture: Bitmap): String = ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray().let(Base64.getEncoder()::encodeToString)

    /** The part of [picture] around [face], with some room for hair and chin. */
    fun cut(picture: Bitmap, face: Found): Bitmap {
        val (roomX, roomY) = face.width * ROOM to face.height * ROOM
        val left = ((face.left - roomX).coerceAtLeast(0f) * picture.width).toInt()
        val top = ((face.top - roomY).coerceAtLeast(0f) * picture.height).toInt()
        val right = ((face.left + face.width + roomX).coerceAtMost(1f) * picture.width).toInt()
        val bottom = ((face.top + face.height + roomY).coerceAtMost(1f) * picture.height).toInt()
        return if (right - left < 2 || bottom - top < 2) picture else Bitmap.createBitmap(picture, left, top, right - left, bottom - top)
    }

    private const val ROOM = 0.3f

    /** A model may have to load first, which takes longer than most answers. */
    private suspend fun ask(http: Http, path: String, body: JSONObject) = http.call("POST", path, Body.Json(body), Http.LONG) { JSONObject(it.bufferedReader().readText()) }
}
