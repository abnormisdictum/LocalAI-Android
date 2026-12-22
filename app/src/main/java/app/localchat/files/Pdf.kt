package app.localchat.files

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.core.graphics.createBitmap
import java.io.Closeable
import java.io.File

/** The pages of a PDF as pictures, by Android's own renderer, which draws one at a time. */
class Pdf(file: File) : Closeable {
    private val renderer = PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY))
    private var closed = false

    val pages = renderer.pageCount

    /** Page [index], [width] pixels wide; null once closed. */
    @Synchronized fun page(index: Int, width: Int): Bitmap? = if (closed) null else renderer.openPage(index).use { page ->
        // A page may be a strip far longer than wide: never one larger than the screen could use.
        val height = (width.toLong() * page.height / page.width).coerceIn(1, width * 6L).toInt()
        createBitmap(width, height).also {
            it.eraseColor(Color.WHITE)
            page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        }
    }

    @Synchronized override fun close() {
        if (!closed) renderer.close()
        closed = true
    }
}
