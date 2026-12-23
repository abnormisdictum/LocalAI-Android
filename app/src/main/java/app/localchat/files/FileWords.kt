package app.localchat.files

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Base64
import app.localchat.core.Http
import app.localchat.core.start
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What a file says, for a model to read. */
object FileWords {
    /** The most letters of a file that a model gets. */
    private const val MOST = 12_000

    /** The words in [file], which is at [path] on the server too (it reads office documents out); "" when there are none to be had. */
    suspend fun of(http: Http, path: String, file: File): String = runCatching {
        when (Files.look(path)) {
            Look.TEXT, Look.MARKDOWN -> withContext(Dispatchers.IO) { file.inputStream().use { it.start(MOST) }.decodeToString() }
            Look.PAPER -> words(Files.paper(http, path))
            Look.PDF -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) withContext(Dispatchers.IO) { pdf(file) } else ""
            else -> ""
        }
    }.getOrDefault("").trim().take(MOST)

    /** The first page of the PDF [file] as a small JPEG (base64); "" for anything else. */
    suspend fun picture(file: File): String = if (Files.look(file.name) != Look.PDF) "" else withContext(Dispatchers.IO) {
        runCatching {
            val page = Pdf(file).use { it.page(0, 1000) }!!
            ByteArrayOutputStream().also { page.compress(Bitmap.CompressFormat.JPEG, 75, it) }.toByteArray().let { Base64.encodeToString(it, Base64.NO_WRAP) }
        }.getOrDefault("")
    }

    fun words(paper: Paper): String = when (paper) {
        is Paper.Document -> paper.blocks.joinToString("\n") { block -> if (block.rows.isEmpty()) block.text else table(block.rows) }
        is Paper.Tables -> paper.sheets.joinToString("\n\n") { sheet -> sheet.name + "\n" + table(sheet.rows) }
        is Paper.Slides -> paper.slides.joinToString("\n\n") { slide -> (listOf(slide.title) + slide.lines + slide.notes).filter(String::isNotBlank).joinToString("\n") }
    }

    private fun table(rows: List<List<String>>) = rows.joinToString("\n") { it.joinToString(" | ") }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private fun pdf(file: File): String = PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { paper ->
        val out = StringBuilder()
        for (index in 0 until paper.pageCount) {
            if (out.length >= MOST) break
            paper.openPage(index).use { page -> page.textContents.forEach { out.append(it.text).append('\n') } }
        }
        out.toString()
    }
}
