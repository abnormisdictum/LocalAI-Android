package app.localchat.files

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.localchat.Session
import app.localchat.chat.PendingFile
import app.localchat.core.Http
import app.localchat.core.ServerConfig
import app.localchat.core.Upload
import app.localchat.knowledge.Knowledge
import app.localchat.settings.Settings
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.Collections
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Files going into Knowledge one after the other, against a server that refuses drawings. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UploadsTest {
    private val arrived = Collections.synchronizedList(mutableListOf<String>())
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/api/collections/docs/upload") { exchange ->
            val name = Regex("filename=\"(.*?)\"").find(exchange.requestBody.readBytes().decodeToString())!!.groupValues[1]
            val refused = name.endsWith(".dwg")
            if (!refused) arrived += name
            val body = (if (refused) """{"error":"this file type isn't supported"}""" else "{}").toByteArray()
            exchange.sendResponseHeaders(if (refused) 400 else 200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        start()
    }

    @After fun stop() = server.stop(0)

    @Test fun oneBadFileDoesNotStopTheOthers() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val files = { names: List<String> -> names.map { name ->
            Uri.parse("content://files/$name").let { uri ->
                shadowOf(context.contentResolver).registerInputStream(uri, name.byteInputStream())
                PendingFile(uri, name, "text/plain", 1)
            }
        } }
        val session = Session(Settings(context).apply { save(ServerConfig("http://127.0.0.1:${server.address.port}", "", "llama")) })
        val send: suspend (Http, Upload) -> Unit = { http, file -> Knowledge.upload(http, "docs", file) }
        lateinit var uploads: Uploads
        runBlocking {
            uploads = Uploads(session, this)
            uploads.add("docs", files(listOf("a.txt", "roof.dwg")), context.contentResolver, send)
            uploads.add("docs", files(listOf("b.txt")), context.contentResolver, send)
            assertEquals(3, uploads.adding["docs"]?.total)
            coroutineContext.job.children.toList().joinAll()
        }
        assertEquals(listOf("a.txt", "b.txt"), arrived)
        assertEquals(Adding(3, 3, null, mapOf("roof.dwg" to "This file type isn't supported.")), uploads.adding["docs"])
        uploads.dismiss("docs", "roof.dwg")
        assertEquals(null, uploads.adding["docs"])
    }
}
