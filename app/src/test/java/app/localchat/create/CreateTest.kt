package app.localchat.create

import android.graphics.Bitmap
import app.localchat.core.FakeServer
import app.localchat.core.Upload
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files as Paths
import java.util.Collections
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CreateTest {
    private val calls = Collections.synchronizedList(mutableListOf<Pair<String, String>>())
    private var answer: (String) -> ByteArray? = { null }
    @get:Rule val server = FakeServer()

    /** Everything the server is asked goes through [answer], and is kept in [calls]. */
    @Before fun listen() = server.on("/") { exchange ->
        val call = "${exchange.requestMethod} ${exchange.requestURI}"
        calls += call to exchange.requestBody.readBytes().toString(Charsets.ISO_8859_1)
        val body = answer(call)
        exchange.sendResponseHeaders(if (body == null) 404 else 200, 0)
        exchange.responseBody.write(body ?: "{}".toByteArray())
    }

    @Test fun anOrderIsKeptAsItWas() {
        val order = Order(Craft.VIDEO, "A \"pan\" to the right", "wan", mapOf("seconds" to "5"), mapOf(Role.START to "/Create/a.png"))
        assertEquals(order, Order.of(order.json()))
        assertNull(Order.of("{}"))
        assertNull(Order.of("""{"craft":"SOMETHING_NEW"}"""))
    }

    @Test fun anOrderSaysWhatIsMissing() {
        assertNotNull(Order(Craft.PICTURE, "Sunrise").problem) // no model
        assertNotNull(Order(Craft.PICTURE, model = "m").problem)
        assertNull(Order(Craft.PICTURE, "Sunrise", "m").problem)
        assertNull(Order(Craft.VIDEO, model = "m", files = mapOf(Role.START to "/a.png")).problem)
        assertEquals("Choose: painted area.", Order(Craft.PAINT, "Bee", "m", files = mapOf(Role.PICTURE to "/a.png")).problem)
        assertEquals("Choose: the voice it should have.", Order(Craft.CLEAN, model = "m", choices = mapOf("for" to "voice"), files = mapOf(Role.SOUND to "/a.wav")).problem)
    }

    @Test fun wordsTellWhatIsWanted() {
        assertEquals(Craft.PICTURE, Order.guess("Raised garden beds at sunrise"))
        assertEquals(Craft.VIDEO, Order.guess("A short clip of bees"))
        assertEquals(Craft.MUSIC, Order.guess("A calm melody"))
        assertEquals(Craft.SPEECH, Order.guess("Read this aloud: good morning"))
    }

    @Test fun namesAreSafeForFiles() {
        assertEquals("ab c", Order(Craft.PICTURE, "a/b: c\nsecond line").title().replace("  ", " "))
        assertEquals("gnome", Order(Craft.OBJECT, files = mapOf(Role.PICTURE to "/Photos/gnome.jpg")).title())
        assertEquals("Picture", Order(Craft.PICTURE, "../").title())
    }

    @Test fun whatIsMadeIsKeptWithHowItWasMade() {
        val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 1, 2)
        answer = { call ->
            when {
                call == "POST /v1/images/generations" -> """{"data":[{"url":"http://inside:8080/generated-images/x.png"},{"b64_json":"iVBORw0="}]}""".toByteArray()
                call == "GET /generated-images/x.png" -> png
                call.startsWith("GET /api/chats/files?") -> """{"entries":[]}""".toByteArray()
                else -> "{}".toByteArray()
            }
        }
        val made = make(Order(Craft.PICTURE, "Sunrise", "flux", mapOf("n" to "2", "size" to "1024x1024")))
        assertEquals(2, made.size)
        assertTrue(made[0], made[0].matches(Regex("/Create/Sunrise .* 1\\.png")))
        val asked = JSONObject(calls.first { it.first == "POST /v1/images/generations" }.second)
        assertEquals(2, asked.getInt("n"))
        assertEquals("1024x1024", asked.getString("size"))
        val kept = calls.filter { it.first.startsWith("PUT /api/chats/files/content") }
        assertEquals(4, kept.size)
        assertEquals(png.toString(Charsets.ISO_8859_1), kept.first { "Recipes" !in it.first }.second)
        assertEquals("Sunrise", Order.of(kept.first { "Recipes" in it.first }.second)!!.words)
    }

    @Test fun aRecordingBecomesSubtitles() {
        answer = { call ->
            if (call == "POST /v1/audio/transcriptions") """{"segments":[{"start":0,"end":2.5,"speaker":"SPEAKER_01","text":" Hello "},{"start":2.5,"end":4,"speaker":"SPEAKER_00","text":"Hi"}]}""".toByteArray()
            else """{"entries":[]}""".toByteArray()
        }
        val made = make(Order(Craft.WRITE, model = "whisper", files = mapOf(Role.SOUND to "content://phone/talk.m4a")))
        assertTrue(made.single().endsWith(".srt"))
        val kept = calls.filter { it.first.startsWith("PUT") && it.first.contains(".srt&").or(it.first.endsWith(".srt")) }.map { it.second }
        assertEquals("1\n00:00:00,000 --> 00:00:02,500\nSpeaker 1: Hello\n\n2\n00:00:02,500 --> 00:00:04,000\nSpeaker 2: Hi\n", kept.first())
        assertTrue(calls.first { it.first.contains("transcriptions") }.second.contains("the sound"))
    }

    private fun make(order: Order) = Paths.createTempDirectory("work").toFile().let { work ->
        try { runBlocking { Studio.make(server.http, order, work) { Upload("talk.m4a", "audio/mp4", 9) { "the sound".byteInputStream() } } } } finally { work.deleteRecursively() }
    }

    @Test fun onlyWhatThisServerMadeIsFetched() {
        assertEquals("/generated-videos/a.mp4", Studio.generated("https://elsewhere.example/base/generated-videos/a.mp4"))
        assertThrows(IllegalStateException::class.java) { Studio.generated("https://elsewhere.example/a.mp4") }
    }

    @Test fun transcriptsReadBackAndTakeNames() {
        val transcript = Transcript(listOf(Said(0.0, 1.5, "Speaker 1", "Two: three"), Said(1.5, 3.0, "Speaker 1", "four."), Said(3661.25, 3662.0, "", "No one knows who: maybe")))
        assertEquals(transcript.parts.take(2), Transcript.read(transcript.srt()).parts.take(2))
        assertEquals("Marta: Two: three four.\n\nNo one knows who: maybe", transcript.named("Speaker 1", "Marta").text())
        assertEquals(3661.25, Transcript.read(transcript.srt()).parts.last().start, 0.001)
    }

    @Test fun everythingFoundIsPlacedOnThePicture() {
        val found = Looking.found(JSONObject("""{"detections":[{"x":10,"y":20,"width":50,"height":40,"class_name":"bed","confidence":0.5},{"x":0,"y":0,"width":1,"height":1,"class_name":"sun","confidence":0.9}]}"""), 100, 200)
        assertEquals("sun", found[0].name)
        assertEquals(Found("bed", 0.5, 0.1f, 0.1f, 0.5f, 0.2f), found[1])
        val cut = Looking.cut(Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888), found[1])
        assertEquals(75 to 64, cut.width to cut.height)
    }

    @Test fun guessesReadAsWords() {
        assertEquals("about 31, woman", Looking.guess(JSONObject("""{"faces":[{"age":31.4,"dominant_gender":"Woman"}]}""")))
        assertEquals("", Looking.guess(JSONObject("""{"faces":[]}""")))
    }

    @Test fun theNearestIsTheBrightest() =
        assertArrayEquals(intArrayOf(-1, 0xFF000000.toInt(), 0xFF000000.toInt()), Looking.shades(floatArrayOf(1f, 3f, Float.NaN)))

    @Test fun aThreeDimensionalObjectIsReadAndFitted() {
        val glb = Glb.read(triangle("""{"scale":[2,2,2],"mesh":0}""", sides = listOf(0, 1, 2)))
        assertEquals(1, glb.sides)
        val corners = glb.shapes.single().corners
        assertEquals(0f, corners.filterIndexed { at, _ -> at % 3 == 0 }.let { it.min() + it.max() }, 1e-5f)
        assertTrue(corners.all { it in -1f..1f })
        assertEquals(1f, glb.shapes.single().normals.let { n -> n[2] / kotlin.math.abs(n[2]) }, 1e-5f)
    }

    @Test fun aDamagedObjectIsRefused() {
        assertThrows(IllegalStateException::class.java) { Glb.read(triangle("""{"mesh":0}""", sides = listOf(0, 1, 9))) }
        assertThrows(IllegalStateException::class.java) { Glb.read(ByteArray(64)) }
    }

    /** A binary glTF of one triangle. */
    private fun triangle(node: String, sides: List<Int>): ByteArray {
        val json = """{"scenes":[{"nodes":[0]}],"nodes":[$node],"meshes":[{"primitives":[{"attributes":{"POSITION":0},"indices":1}]}],
            "accessors":[{"bufferView":0,"componentType":5126,"count":3,"type":"VEC3"},{"bufferView":1,"componentType":5123,"count":3,"type":"SCALAR"}],
            "bufferViews":[{"byteLength":36},{"byteOffset":36,"byteLength":6}]}""".toByteArray().let { it + ByteArray((4 - it.size % 4) % 4) { ' '.code.toByte() } }
        return ByteBuffer.allocate(12 + 8 + json.size + 8 + 44).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0x46546C67); putInt(2); putInt(capacity())
            putInt(json.size); putInt(0x4E4F534A); put(json)
            putInt(44); putInt(0x004E4942)
            listOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f).forEach(::putFloat)
            sides.forEach { putShort(it.toShort()) }
        }.array()
    }
}
