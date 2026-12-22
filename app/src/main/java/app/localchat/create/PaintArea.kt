package app.localchat.create

import android.graphics.Bitmap
import android.graphics.Canvas as Drawing
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import android.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import app.localchat.chat.outbox
import app.localchat.chat.pending
import app.localchat.core.Http
import app.localchat.core.tr
import app.localchat.files.Files
import app.localchat.files.photo
import app.localchat.ui.Remote
import app.localchat.ui.Status
import app.localchat.ui.rememberRemote
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What was painted over a picture: lines of points, in parts of its width and height. */
class Area {
    val lines = mutableStateListOf<List<Offset>>()
    internal var width = 1024
    internal var height = 1024
    val isEmpty get() = lines.isEmpty()

    fun clear() = lines.clear()

    /** A picture as large as the painted one: white where it was painted, black elsewhere. */
    fun save(cache: File): File {
        val mask = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Drawing(mask).apply { drawColor(Color.BLACK) }
        val brush = Paint().apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = width * BRUSH
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        lines.forEach { line ->
            val path = Path().apply { moveTo(line.first().x * width, line.first().y * height); line.forEach { lineTo(it.x * width, it.y * height) } }
            canvas.drawPath(path, brush)
        }
        return File(outbox(cache), "mask-${System.nanoTime()}.png").also { file -> file.outputStream().use { mask.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    companion object {
        /** How thick the finger paints, in parts of the picture's width. */
        const val BRUSH = 0.08f
    }
}

/** The [picture], to paint over with a finger. */
@Composable
fun PaintArea(http: Http, picture: String, area: Area) {
    val shown = rememberPicture(http, picture)
    Status(shown)
    val image = shown.data ?: return
    LaunchedEffect(image) { area.width = image.width; area.height = image.height }
    val paint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
    Box(Modifier.fillMaxWidth().aspectRatio(image.width.toFloat() / image.height).clip(MaterialTheme.shapes.large)) {
        Image(image.asImageBitmap(), tr("Picture"), Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        Canvas(
            Modifier.fillMaxSize().semantics { contentDescription = tr("Painted area") }.pointerInput(area) {
                fun part(at: Offset) = Offset((at.x / size.width).coerceIn(0f, 1f), (at.y / size.height).coerceIn(0f, 1f))
                detectDragGestures(onDragStart = { area.lines += listOf(part(it)) }) { move, _ ->
                    move.consume()
                    area.lines[area.lines.lastIndex] = area.lines.last() + part(move.position)
                }
            },
        ) {
            area.lines.forEach { line ->
                val path = androidx.compose.ui.graphics.Path().apply { moveTo(line.first().x * size.width, line.first().y * size.height); line.forEach { lineTo(it.x * size.width, it.y * size.height) } }
                drawPath(path, paint, style = Stroke(size.width * Area.BRUSH, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
    if (!area.isEmpty) TextButton(onClick = area::clear) { Text(tr("Start over")) }
}

/** The picture at [address], a path in the person's files or an address on this phone. */
@Composable
fun rememberPicture(http: Http, address: String): Remote<Bitmap> {
    val context = LocalContext.current
    return key(address) {
        rememberRemote {
            withContext(Dispatchers.IO) {
                if (address.startsWith("/")) Files.borrow(http, address, context.cacheDir).let { copy -> try { photo(copy) } finally { Files.giveBack(copy) } }
                else File.createTempFile("look", null, context.cacheDir).let { copy ->
                    try {
                        context.contentResolver.pending(address.toUri()).upload(context.contentResolver).open().use { from -> copy.outputStream().use(from::copyTo) }
                        photo(copy)
                    } finally {
                        copy.delete()
                    }
                }
            } ?: error(tr("This picture can't be read."))
        }
    }
}
