package app.localchat.files

import app.localchat.chat.Chats
import app.localchat.chat.Line
import app.localchat.chat.Made
import app.localchat.chat.Turn
import app.localchat.core.Http
import app.localchat.core.ServerConfig
import app.localchat.core.ServerError
import app.localchat.core.Upload
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files.createTempDirectory
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The person's files on the server, against a server that answers as LocalAI does. */
class FilesTest {
    /** What the server answers, by "METHOD path?query": a status and a body. */
    private val answers = ConcurrentHashMap<String, Pair<Int, String>>()
    private val sent = ConcurrentHashMap<String, String>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            val call = "${exchange.requestMethod} ${exchange.requestURI.rawPath.removePrefix("/api/chats/files")}${exchange.requestURI.rawQuery?.let { "?$it" }.orEmpty()}"
            sent[call] = exchange.requestBody.readBytes().decodeToString()
            val (code, body) = answers[call] ?: (404 to "{}")
            exchange.sendResponseHeaders(code, body.toByteArray().size.toLong())
            val _ = runCatching { exchange.responseBody.use { it.write(body.toByteArray()) } } // the app may stop reading early
        }
        start()
    }
    private val http = Http(ServerConfig("http://127.0.0.1:${server.address.port}", "", ""))

    @After fun stop() = server.stop(0)

    @Test fun foldersComeFirstAndLocalAisOwnApart() = runBlocking {
        answers["GET ?path=%2F"] = 200 to """{"path":"/","max_file_size":100,"entries":[
            {"path":"/b.txt","name":"b.txt","kind":"file","size":3},{"path":"/Work","name":"Work","kind":"dir"},{"path":"/a.txt","name":"a.txt","kind":"file"},
            {"path":"/Chats","name":"Chats","kind":"dir","managed":"chats"}]}"""
        val listing = Files.list(http, "/")
        assertEquals(listOf("Work", "a.txt", "b.txt"), listing.own.map { it.name })
        assertEquals(listOf("Chats"), listing.managed.map { it.name })
        assertEquals("“B.TXT” is already here.", Files.problem("B.TXT", listing))
        assertEquals("A name can't have / or \\ in it.", Files.problem("a/b", listing))
        assertEquals("Give it a name.", Files.problem("..", listing))
        assertNull(Files.problem("c.txt", listing))
        assertTrue("loses its files" in Files.loss(listing.managed.single())!!)
        assertNull(Files.loss(listing.own.first()))
    }

    @Test fun anUploadReplacesOnlyWhenAsked() = runBlocking {
        answers["PUT /content?path=%2FWork%2Fa%20%26%20b.txt"] = 200 to "{}"
        answers["PUT /content?path=%2FWork%2Fa%20%26%20b.txt&overwrite=1"] = 200 to "{}"
        val file = Upload("a & b.txt", size = 5) { "hello".byteInputStream() }
        Files.upload(http, "/Work", file, limit = 0, replace = false)
        assertEquals("hello", sent["PUT /content?path=%2FWork%2Fa%20%26%20b.txt"])
        assertFalse(sent.containsKey("PUT /content?path=%2FWork%2Fa%20%26%20b.txt&overwrite=1"))
        Files.upload(http, "/Work", file, limit = 5, replace = true)
        assertEquals("hello", sent["PUT /content?path=%2FWork%2Fa%20%26%20b.txt&overwrite=1"])
        sent.clear()
        assertThrows(IllegalStateException::class.java) { runBlocking { Files.upload(http, "/Work", file, limit = 4, replace = false) } }
        assertTrue(sent.isEmpty())
    }

    @Test fun aDeleteCanBeUndoneOnceItIsInTheHistory() = runBlocking {
        answers["DELETE ?path=%2FWork%2Fa.txt"] = 200 to """{"deleted":true}"""
        answers["GET /history?path=%2FWork&limit=100"] = 200 to """{"entries":[
            {"rev":9,"kind":"user","at":"","ops":[{"kind":"write","path":"/Work/a.txt"}]},{"rev":8,"kind":"user","at":"","ops":[{"kind":"delete","path":"/Work/a.txt"}]}]}"""
        assertEquals(8L, Files.delete(http, "/Work/a.txt"))
        answers.remove("GET /history?path=%2FWork&limit=100")
        assertNull(Files.delete(http, "/Work/a.txt"))
    }

    @Test fun laterChangesStopAnUndoAndOtherRefusalsAreErrors() = runBlocking {
        answers["POST /undo"] = 409 to """{"rev":0,"conflicts":[{"path":"/a.txt","reason":"changed"}]}"""
        assertEquals(listOf("/a.txt"), Files.undo(http, 4).clashes)
        assertEquals(4, JSONObject(sent["POST /undo"]!!).getInt("rev"))
        answers["POST /undo"] = 409 to """{"error":{"message":"files are off","type":"files_off"}}"""
        assertEquals("Files are off.", assertThrows(ServerError::class.java) { runBlocking { Files.undo(http, 4) } }.said)
        answers["POST /undo"] = 200 to """{"rev":5}"""
        assertEquals(Undone(), Files.undo(http, 4))
    }

    @Test fun longTextIsCutBetweenLetters() = runBlocking {
        answers["GET /content?path=%2Fa.txt"] = 200 to "short"
        assertEquals("short" to false, Files.text(http, "/a.txt"))
        answers["GET /content?path=%2Fa.txt"] = 200 to "a" + "é".repeat(Files.TEXT_LIMIT)
        val (text, cut) = Files.text(http, "/a.txt")
        assertTrue(cut)
        assertEquals('é', text.last())
    }

    @Test fun aBorrowedCopyKeepsItsNameAndAFailedOneLeavesNothing() = runBlocking {
        val cache = createTempDirectory("files").toFile()
        answers["GET /content?path=%2Fa.txt"] = 200 to "hello"
        val copy = Files.borrow(http, "/a.txt", cache)
        assertEquals("a.txt", copy.name)
        assertEquals("hello", copy.readText())
        Files.giveBack(copy)
        val _ = runCatching { Files.borrow(http, "/gone.txt", cache) }
        assertEquals(emptyList<File>(), Files.borrowed(cache).listFiles()!!.toList())
        cache.deleteRecursively()
        Unit
    }

    @Test fun officeFilesAreReadOut() {
        val table = Files.paper(JSONObject("""{"kind":"table","sheets":[{"name":"May","rows":[["a","b"],["1"]],"total_rows":900}]}""")) as Paper.Tables
        assertEquals(Sheet("May", listOf(listOf("a", "b"), listOf("1")), 900), table.sheets.single())
        val slides = Files.paper(JSONObject("""{"kind":"slides","truncated":true,"slides":[{"n":1,"title":"Hi","lines":[{"text":"One"},{"text":"Two","level":1}]}]}""")) as Paper.Slides
        assertEquals(listOf("One", "    Two"), slides.slides.single().lines)
        assertTrue(slides.cut)
    }

    @Test fun theKindOfAFileComesFromItsName() {
        assertEquals(Look.IMAGE, Files.look("/Photos/Sea.JPG"))
        assertEquals(Look.PAPER, Files.look("/budget.xlsx"))
        assertEquals(Look.TEXT, Files.look("/src/Makefile"))
        assertEquals(Look.NONE, Files.look("/tool.exe"))
        assertTrue(Files.isArchive("/old.tar.gz"))
        assertEquals("/", Files.parent("/a.txt"))
        assertEquals("/a.txt", Files.inside("/", "a.txt"))
    }

    @Test fun aReplyShowsTheFilesItLeft() {
        val card = { json: String -> Made.of(JSONObject(json)) }
        assertEquals(listOf(Made("/Chats/c1/plan.md")), card("""{"kind":"files_change","id":"12:/Chats/c1/plan.md","file_kind":"deliverable"}"""))
        assertEquals(emptyList<Made>(), card("""{"kind":"files_change","id":"12:/Chats/c1/tmp.py","file_kind":"working"}"""))
        assertEquals(emptyList<Made>(), card("""{"kind":"change_proposal","id":"m1"}"""))
        val turn = Turn.Answered(
            listOf(
                Line("tool", "write", made = card("""{"kind":"files_change","id":"12:/a.txt"}""")),
                Line("tool", "bash", made = card("""{"kind":"","id":"","files":[{"path":"/a.txt","rev":13,"op":"deleted"},{"path":"/b.txt","rev":13,"op":"created"}]}""")),
            ),
        )
        assertEquals(listOf("/b.txt"), turn.made)
    }
}
