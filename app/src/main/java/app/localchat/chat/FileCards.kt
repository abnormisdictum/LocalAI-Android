package app.localchat.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.text.format.Formatter
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.scale
import app.localchat.core.Http
import app.localchat.core.tr
import app.localchat.files.Files
import app.localchat.files.what
import app.localchat.ui.Group
import app.localchat.ui.Item
import app.localchat.ui.Tint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Thumbnails are decoded to about this many pixels on their long side. */
private const val THUMB_PX = 320

/** The icon for a file of type [mime]. */
fun fileIcon(mime: String): ImageVector = when {
    mime.startsWith("image/") -> Icons.Outlined.Image
    mime.startsWith("video/") -> Icons.Outlined.Movie
    mime.startsWith("audio/") -> Icons.Outlined.Mic
    mime == "application/pdf" -> Icons.Outlined.PictureAsPdf
    else -> Icons.Outlined.Description
}

/** A voice note's length as m:ss. */
fun duration(seconds: Int) = "%d:%02d".format(seconds / 60, seconds % 60)

/** Whether a picture can be shown for files of type [mime]. */
private fun pictured(mime: String) = mime.startsWith("image/") || mime.startsWith("video/")

/** An image decoded at a small size, so a large photo never fills the memory. */
private fun thumbnail(bytes: ByteArray): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val sample = generateSequence(1) { it * 2 }.first { maxOf(bounds.outWidth, bounds.outHeight) / (it * 2) < THUMB_PX }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
}

/** A picture of a photo or a video's first frame on this phone. */
private fun thumbnail(context: Context, file: PendingFile): Bitmap? =
    if (file.mime.startsWith("video/")) {
        MediaMetadataRetriever().run {
            try {
                setDataSource(context, file.uri)
                frameAtTime?.let { frame -> frame.scale(THUMB_PX, THUMB_PX * frame.height / frame.width) }
            } finally {
                release()
            }
        }
    } else {
        context.contentResolver.openInputStream(file.uri)?.use { thumbnail(it.readBytes()) }
    }

/** Decodes a thumbnail off the main thread; null until ready, or when it can't be read. */
@Composable
private fun rememberThumbnail(key: Any, read: suspend () -> Bitmap?): ImageBitmap? =
    produceState<ImageBitmap?>(null, key) { value = withContext(Dispatchers.IO) { runCatching { read() }.getOrNull() }?.asImageBitmap() }.value

@Composable
private fun Picture(image: ImageBitmap?, mime: String, size: Dp, modifier: Modifier = Modifier) = Surface(
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surfaceContainerHighest,
    modifier = modifier.size(size),
) {
    if (image != null) Image(image, null, contentScale = ContentScale.Crop)
    else Box(contentAlignment = Alignment.Center) { Icon(fileIcon(mime), null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
}

/** A file as a rounded chip: its icon, name and a detail line. */
@Composable
private fun FileChip(icon: ImageVector, name: String, detail: String, modifier: Modifier = Modifier) = Surface(
    shape = RoundedCornerShape(14.dp),
    color = MaterialTheme.colorScheme.surfaceContainerHighest,
    modifier = modifier.widthIn(max = 220.dp),
) {
    Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) { Icon(icon, null, Modifier.padding(6.dp).size(20.dp)) }
        Column {
            Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A small round × in the corner of a waiting chip. */
@Composable
private fun RemoveButton(what: String, onClick: () -> Unit, modifier: Modifier) = Surface(
    shape = CircleShape,
    color = MaterialTheme.colorScheme.inverseSurface,
    modifier = modifier.size(22.dp).clip(CircleShape).clickable(onClickLabel = tr("Remove {}", what), onClick = onClick),
) {
    Icon(Icons.Outlined.Close, tr("Remove {}", what), Modifier.padding(4.dp), tint = MaterialTheme.colorScheme.inverseOnSurface)
}

/** What waits to go with the next message: photos and videos as pictures, other files and voice notes as chips, long pastes as cards. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DraftChips(files: List<PendingFile>, pastes: List<String>, onRemove: (PendingFile) -> Unit, onOpenPaste: (Int) -> Unit, onRemovePaste: (Int) -> Unit) =
    FlowRow(Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val context = LocalContext.current
        files.forEach { file ->
            Box {
                when {
                    pictured(file.mime) -> Picture(rememberThumbnail(file.uri) { thumbnail(context, file) }, file.mime, 64.dp, Modifier.padding(top = 6.dp, end = 6.dp))
                    file.seconds > 0 -> FileChip(Icons.Outlined.Mic, tr("Voice note"), duration(file.seconds), Modifier.padding(top = 6.dp, end = 6.dp))
                    else -> FileChip(fileIcon(file.mime), file.name, Formatter.formatShortFileSize(context, file.size), Modifier.padding(top = 6.dp, end = 6.dp))
                }
                RemoveButton(file.name, { onRemove(file) }, Modifier.align(Alignment.TopEnd))
            }
        }
        pastes.forEachIndexed { index, text ->
            Box {
                PasteCard(text, Modifier.padding(top = 6.dp, end = 6.dp).clickable(onClickLabel = tr("Edit pasted text")) { onOpenPaste(index) })
                RemoveButton(tr("pasted text"), { onRemovePaste(index) }, Modifier.align(Alignment.TopEnd))
            }
        }
    }

/** A long paste waiting to be sent: a dashed card with its start and its length. */
@Composable
private fun PasteCard(text: String, modifier: Modifier) {
    val line = MaterialTheme.colorScheme.outline
    Column(
        modifier
            .widthIn(max = 220.dp)
            .drawBehind { drawRoundRect(line, cornerRadius = CornerRadius(14.dp.toPx()), style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))) }
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(tr("Pasted text"), style = MaterialTheme.typography.labelLarge)
        Text(text.trim().lineSequence().first(), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(tr("%,d characters · tap to edit").format(text.length), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The files a sent message carried, above its words, each opened with a tap; photos load from the server, the only place they are. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SentFiles(files: List<Attached>, http: Http, onFile: (String) -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val context = LocalContext.current
        files.forEach { file ->
            val tap = if (file.path.isEmpty() || file.missing) Modifier else Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = tr("Open {}", file.name)) { onFile(file.path) }
            val detail = when {
                file.missing -> tr("No longer in your files")
                file.size > 0 -> Formatter.formatShortFileSize(context, file.size)
                else -> ""
            }
            if (file.mime.startsWith("image/") && file.path.isNotEmpty() && !file.missing) {
                Picture(rememberThumbnail(file.path) { thumbnail(Chats.file(http, file.path)) }, file.mime, 140.dp, tap.semantics { contentDescription = file.name })
            } else {
                FileChip(fileIcon(file.mime), file.name, detail, tap)
            }
        }
    }

/** How many of the files a reply made are shown before the rest is asked for. */
private const val MADE_SHOWN = 6

/** The files a reply made or changed at [paths] in the person's files, each opened with a tap. */
@Composable
fun MadeFiles(paths: List<String>, onFile: (String) -> Unit) {
    var all by rememberSaveable { mutableStateOf(false) }
    Column {
        Group(paths.take(if (all) MADE_ALL else MADE_SHOWN)) { path ->
            Item(Files.name(path), fileIcon(Files.mime(path)), tint = Tint.GREEN, onClick = { onFile(path) }) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null) }
        }
        if (!all && paths.size > MADE_SHOWN) TextButton(onClick = { all = true }) { Text(tr("{} more", paths.size - MADE_SHOWN)) }
    }
}

/** A reply can touch thousands of files; the rest is in Files. */
private const val MADE_ALL = 100

/** A square picture of the file at [path] on the server, or its icon; a tap does [onClick]. */
@Composable
fun FileThumb(http: Http, path: String, size: Dp, onClick: () -> Unit) {
    val mime = Files.mime(path)
    val image = if (mime.startsWith("image/")) rememberThumbnail(path) { thumbnail(Chats.file(http, path)) } else null
    Picture(image, mime, size, Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = tr("Open"), onClick = onClick).semantics { contentDescription = Files.name(path) })
}
