package app.localchat.files

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.localchat.chat.duration
import app.localchat.core.Http
import app.localchat.core.tr
import app.localchat.ui.ActionButton
import app.localchat.ui.EmptyState
import app.localchat.ui.Hint
import app.localchat.ui.ListPadding
import app.localchat.ui.Markdown
import app.localchat.ui.Section
import app.localchat.ui.SettingSlider
import app.localchat.ui.Status
import app.localchat.ui.rememberRemote
import java.io.File
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** One file: what is in it, and what was changed in it. It can be saved, shared, and asked about in a chat ([onAsk]). */
@Composable
fun FileScreen(http: Http, path: String, onAsk: (String) -> Unit, onBack: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var version by remember { mutableIntStateOf(0) } // an undo makes it another file
    val takeout = rememberTakeout(http)
    Section(
        Files.name(path), onBack,
        actions = {
            IconButton(onClick = { takeout.save(Files.parcel(path)) }) { Icon(Icons.Outlined.SaveAlt, tr("Save to this phone")) }
            IconButton(onClick = { takeout.share(Files.parcel(path)) }) { Icon(Icons.Outlined.Share, tr("Share to an app")) }
        },
        button = { if (tab == 0) ActionButton(tr("Ask about this file"), Icons.AutoMirrored.Outlined.Chat) { onAsk(path) } },
    ) {
        PrimaryTabRow(selectedTabIndex = tab) {
            listOf(tr("Preview"), tr("History")).forEachIndexed { index, label -> Tab(tab == index, onClick = { tab = index }, text = { Text(label) }) }
        }
        TakeoutStatus(takeout)
        if (tab == 0) key(path, version) { Preview(http, path) } else History(http, path, onUndone = { version++ })
    }
}

@Composable
private fun ColumnScope.Preview(http: Http, path: String) = when (Files.look(path)) {
    Look.IMAGE -> Copied(http, path) { Photo(it) }
    Look.PDF -> Copied(http, path) { Pages(it) }
    Look.SOUND, Look.VIDEO -> Copied(http, path) { Playing(it) }
    Look.MARKDOWN, Look.TEXT -> Words(http, path)
    Look.PAPER -> Office(http, path)
    Look.OBJECT, Look.NONE -> Unseen()
}

/** What is shown for a file the app can't draw. */
@Composable
private fun Unseen(why: String = tr("This kind of file can't be shown here.")) = EmptyState(Icons.AutoMirrored.Outlined.InsertDriveFile, tr("{} Save it to this phone or share it to an app that opens it.", why))

/** Shows a copy of the file that is on the phone only while it is looked at. */
@Composable
fun Copied(http: Http, path: String, show: @Composable (File) -> Unit) {
    val cache = LocalContext.current.cacheDir
    val copy = rememberRemote { Files.borrow(http, path, cache) }
    DisposableEffect(copy.data) { val held = copy.data; onDispose { held?.let(Files::giveBack) } }
    Status(copy)
    copy.data?.let { show(it) }
}

/** The longest side a photo is decoded to: sharp when zoomed in, without filling the phone's memory. */
private const val PHOTO_PX = 3000

fun photo(file: File): Bitmap? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
        decoder.setTargetSampleSize(maxOf(1, (maxOf(info.size.width, info.size.height) + PHOTO_PX - 1) / PHOTO_PX))
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = generateSequence(1) { it * 2 }.first { maxOf(bounds.outWidth, bounds.outHeight) / it <= PHOTO_PX } })
    }

/** A photo that fits the screen; two fingers or a double tap zoom in, a finger then moves it. */
@Composable
private fun Photo(file: File) {
    val read by produceState<Result<Bitmap?>?>(null, file) { value = withContext(Dispatchers.IO) { runCatching { photo(file) } } }
    val result = read ?: return
    val picture = result.getOrNull() ?: return Unseen(tr("This picture can't be read."))
    var zoom by remember { mutableFloatStateOf(1f) }
    var shift by remember { mutableStateOf(Offset.Zero) }
    var room by remember { mutableStateOf(IntSize.Zero) }
    fun move(factor: Float, by: Offset) {
        zoom = (zoom * factor).coerceIn(1f, 8f)
        val far = Offset(room.width * (zoom - 1) / 2, room.height * (zoom - 1) / 2)
        shift = Offset((shift.x + by.x).coerceIn(-far.x, far.x), (shift.y + by.y).coerceIn(-far.y, far.y))
    }
    Image(
        picture.asImageBitmap(), tr("Picture"),
        Modifier.fillMaxSize().clipToBounds().onSizeChanged { room = it }
            .transformable(rememberTransformableState { _, factor, by, _ -> move(factor, by) }, canPan = { zoom > 1f })
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { if (zoom > 1f) move(0f, Offset.Zero) else move(3f, (Offset(size.width / 2f, size.height / 2f) - it) * 3f) }) }
            .graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = shift.x; translationY = shift.y },
    )
}

/** A PDF, page under page, each drawn when it comes into view. */
@Composable
private fun Pages(file: File) {
    val opened by produceState<Result<Pdf>?>(null, file) { value = withContext(Dispatchers.IO) { runCatching { Pdf(file) } } }
    val result = opened ?: return
    val pdf = result.getOrNull() ?: return Unseen(tr("This PDF can't be read. It may need a password."))
    DisposableEffect(pdf) { onDispose { thread { pdf.close() } } } // closing waits for the page being drawn
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = constraints.maxWidth
        LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(pdf.pages) { index ->
                val page by produceState<Bitmap?>(null, index, width) { value = withContext(Dispatchers.IO) { runCatching { pdf.page(index, width) }.getOrNull() } }
                val shown = page
                if (shown == null) Box(Modifier.fillMaxWidth().aspectRatio(0.71f)) // about an A4 page
                else Image(shown.asImageBitmap(), tr("Page {} of {}", index + 1, pdf.pages), Modifier.fillMaxWidth().aspectRatio(shown.width.toFloat() / shown.height).border(1.dp, MaterialTheme.colorScheme.outlineVariant))
            }
        }
    }
}

/** A sound or a video, filling the screen. */
@Composable
private fun Playing(file: File) {
    val player = rememberPlayer(file)
    if (player.failed) return Unseen(tr("This phone can't play this file."))
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        if (player.shape > 0) Film(player, Modifier.weight(1f, fill = false)) else Icon(Icons.Outlined.Audiotrack, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
        PlayBar(player, Modifier.padding(bottom = 80.dp))
    }
}

/** A player for [file], let go when it is no longer shown. It pauses when the app is left. */
@Composable
fun rememberPlayer(file: File): Player {
    val context = LocalContext.current
    val player = remember(file) { Player(context, file) }
    DisposableEffect(player) { onDispose { player.close() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    return player
}

/** The picture of a video. */
@Composable
fun Film(player: Player, modifier: Modifier = Modifier) = AndroidView(
    factory = { SurfaceView(it).apply { holder.addCallback(Screen(player)) } },
    modifier = modifier.aspectRatio(player.shape).semantics { contentDescription = tr("Video") },
)

/** A button to play, and a line to move along. */
@Composable
fun PlayBar(player: Player, modifier: Modifier = Modifier) {
    var at by remember(player) { mutableIntStateOf(0) }
    LaunchedEffect(player.playing) { while (player.playing) { at = player.at; delay(200) } }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FilledIconButton(onClick = { if (player.playing) player.pause() else player.play() }, enabled = player.length > 0) {
            if (player.playing) Icon(Icons.Outlined.Pause, tr("Pause")) else Icon(Icons.Outlined.PlayArrow, tr("Play"))
        }
        SettingSlider(at.toFloat(), 0f..maxOf(player.length, 1).toFloat(), onChange = { at = it.toInt(); player.seek(at) }, enabled = player.length > 0, modifier = Modifier.weight(1f).semantics { contentDescription = tr("Position") })
        Text("${duration(at / 1000)} / ${duration(player.length / 1000)}", style = MaterialTheme.typography.labelMedium)
    }
}

/** Gives [player] the place to draw on while there is one. */
private class Screen(private val player: Player) : SurfaceHolder.Callback {
    override fun surfaceCreated(holder: SurfaceHolder) = runCatching { player.show(holder) }.let {}

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

    override fun surfaceDestroyed(holder: SurfaceHolder) = runCatching { player.show(null) }.let {} // it may be closed already
}

private val CUT get() = tr("Only the start is shown. Save the file to see all of it.")

/** Text as it is, or Markdown as it is meant. */
@Composable
private fun Words(http: Http, path: String) {
    val remote = rememberRemote { Files.text(http, path) }
    Status(remote)
    val (text, cut) = remote.data ?: return
    when {
        text.isBlank() -> EmptyState(Icons.AutoMirrored.Outlined.InsertDriveFile, tr("This file is empty."))
        Files.look(path) == Look.MARKDOWN -> Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (cut) Hint(CUT)
            SelectionContainer { Markdown(text) }
        }
        else -> {
            // A line of any length is drawn in pieces, so only what is in view is laid out.
            val lines = remember(text) { text.lineSequence().flatMap { line -> if (line.isEmpty()) listOf("") else line.chunked(1000) }.toList() }
            SelectionContainer {
                LazyColumn(contentPadding = ListPadding) {
                    if (cut) item { Hint(CUT) }
                    items(lines) { Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
                }
            }
        }
    }
}

/** A table, a document or slides, as the server reads them out. */
@Composable
private fun Office(http: Http, path: String) {
    val remote = rememberRemote { Files.paper(http, path) }
    Status(remote)
    when (val paper = remote.data) {
        null -> Unit
        is Paper.Tables -> Sheets(paper.sheets)
        is Paper.Document -> SelectionContainer {
            LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (paper.cut) item { Hint(CUT) }
                items(paper.blocks) { DocumentPart(it) }
            }
        }
        is Paper.Slides -> LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (paper.cut) item { Hint(CUT) }
            items(paper.slides) { SlideCard(it) }
        }
    }
}

@Composable
private fun DocumentPart(block: Block) = when (block.type) {
    "heading" -> Text(block.text, style = if (block.level <= 1) MaterialTheme.typography.headlineSmall else if (block.level == 2) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium)
    "item" -> Text("•  ${block.text}", Modifier.padding(start = 16.dp * (block.level + 1)), style = MaterialTheme.typography.bodyLarge)
    "table" -> Column(Modifier.horizontalScroll(rememberScrollState())) { val widths = remember(block) { widths(block.rows) }; block.rows.forEachIndexed { index, row -> Cells(row, widths, head = index == 0) } }
    else -> Text(block.text, style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun SlideCard(slide: Slide) = Card(shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), modifier = Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Hint(tr("Slide {}", slide.number))
        if (slide.title.isNotEmpty()) Text(slide.title, style = MaterialTheme.typography.titleMedium)
        slide.lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
        if (slide.notes.isNotEmpty()) Hint(tr("Notes: {}", slide.notes))
    }
}

/** The sheets of a table, one at a time, each scrolling both ways. */
@Composable
private fun Sheets(sheets: List<Sheet>) {
    var shown by rememberSaveable { mutableIntStateOf(0) }
    if (sheets.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        sheets.forEachIndexed { index, sheet -> FilterChip(index == shown, onClick = { shown = index }, label = { Text(sheet.name.ifEmpty { tr("Sheet {}", index + 1) }) }) }
    }
    val sheet = sheets.getOrNull(shown)?.takeIf { it.rows.isNotEmpty() } ?: return EmptyState(Icons.AutoMirrored.Outlined.InsertDriveFile, tr("This sheet is empty."))
    val widths = remember(sheet) { widths(sheet.rows) }
    key(shown) {
        Box(Modifier.horizontalScroll(rememberScrollState())) {
            LazyColumn(contentPadding = ListPadding, modifier = Modifier.width(24.dp + CELL_DP.dp * widths.sum())) {
                itemsIndexed(sheet.rows) { index, row -> Cells(row, widths, head = index == 0) }
                if (sheet.totalRows > sheet.rows.size) item { Hint(tr("The first {} of {} rows. Save the file to see all of them.", sheet.rows.size, sheet.totalRows)) }
            }
        }
    }
}

/** About the width of one letter in a cell. */
private const val CELL_DP = 8

/** How many letters wide each column is: its longest cell, within reason. */
private fun widths(rows: List<List<String>>) = List(rows.maxOfOrNull { it.size } ?: 0) { column -> (rows.maxOf { it.getOrNull(column)?.length ?: 0 } + 2).coerceIn(6, 28) }

@Composable
private fun Cells(row: List<String>, widths: List<Int>, head: Boolean) = Row(Modifier.border(0.5.dp, MaterialTheme.colorScheme.outlineVariant)) {
    widths.forEachIndexed { column, letters ->
        Text(
            row.getOrElse(column) { "" }, Modifier.width(CELL_DP.dp * letters).padding(horizontal = 8.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodySmall, fontWeight = if (head) FontWeight.SemiBold else null, maxLines = 3, overflow = TextOverflow.Ellipsis,
        )
    }
}
