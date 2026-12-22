package app.localchat.create

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.localchat.chat.FileThumb
import app.localchat.core.Http
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.all
import app.localchat.core.tr
import app.localchat.server.Models
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.LocalAccess
import app.localchat.ui.Section
import app.localchat.ui.Stack
import app.localchat.ui.Status
import app.localchat.ui.Tray
import app.localchat.ui.rememberRemote
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

/** The page to make [order]. */
fun making(order: Order) = Page(Place.MAKE, order.json())

val Craft.icon: ImageVector
    get() = when (this) {
        Craft.PICTURE -> Icons.Outlined.Image
        Craft.VIDEO -> Icons.Outlined.Videocam
        Craft.SPEECH -> Icons.AutoMirrored.Outlined.VolumeUp
        Craft.MUSIC -> Icons.Outlined.MusicNote
        Craft.WRITE -> Icons.Outlined.GraphicEq
        Craft.OBJECT, Craft.SIMPLIFY -> Icons.Outlined.ViewInAr
        Craft.CLEAN -> Icons.Outlined.AutoFixHigh
        Craft.EDIT, Craft.PAINT -> Icons.Outlined.Edit
        Craft.ENLARGE -> Icons.Outlined.ZoomOutMap
    }

/** One place for everything a server can make, and what was made with it. */
@Composable
fun CreateScreen(http: Http, dictate: @Composable ((String) -> Unit) -> Unit, dock: @Composable () -> Unit, go: (Page) -> Unit) {
    var words by rememberSaveable { mutableStateOf("") }
    val models = rememberRemote { Models.detailed(http) }
    val work = rememberRemote { Studio.work(http) }
    val makings by Workshop.makings.collectAsState()
    val going = makings.filter { it.going && it.server.config.place == http.config.place }
    LaunchedEffect(going.size) { if (going.isEmpty() && work.data != null) work.reload() }
    val able = { flag: String -> models.data.orEmpty().any { !it.disabled && flag in it.capabilities } }
    Section(tr("Create"), dock = dock, remote = models) {
        Stack {
            Tray {
                TextField(
                    words, { words = it }, placeholder = { Text(tr("What should it be?")) }, minLines = 1, maxLines = 5, modifier = Modifier.fillMaxWidth(),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    ),
                )
                val guess = Order.guess(words)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (words.isNotBlank()) Text(tr("Sounds like: {}", guess.title), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.weight(1f))
                    dictate { words = "$words $it".trim() }
                    FilledIconButton(onClick = { go(making(Order(guess, words.trim()))) }, enabled = words.isNotBlank()) { Icon(Icons.Outlined.ArrowUpward, tr("Go on")) }
                }
            }
            val crafts = Craft.entries.filter { it.starts && LocalAccess.current.can(it.feature) }.map { craft -> Triple(craft.title, craft.line, craft.icon) to (craft.flag to making(Order(craft, words.trim()))) }
            val looks = listOf(
                Triple(tr("Find in a picture"), tr("Things, depth and faces"), Icons.Outlined.ImageSearch) to ("FLAG_DETECTION" to Page(Place.FIND)),
                Triple(tr("Whose voice is this?"), tr("Voices your server knows"), Icons.Outlined.RecordVoiceOver) to (Sense.VOICE.flag to Page(Place.WHO)),
            ).filter { (_, to) -> LocalAccess.current.can(if (to.second.place == Place.FIND) "detection" else Sense.VOICE.feature) }
            val admin = LocalAccess.current.admin
            (crafts + looks).chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { (about, to) ->
                        val (flag, page) = to
                        // Finding needs any one of three abilities; its page says which are missing.
                        val ready = models.data == null || able(flag) || page.place == Place.FIND && (able("FLAG_DEPTH") || able(Sense.FACE.flag))
                        MakerTile(about.first, if (ready) about.second else tr("Install a model first"), about.third, ready, Modifier.weight(1f)) { if (ready) go(page) else if (admin) go(Page(Place.MODELS)) }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            going.forEach { making -> Item(making.order.title(), making.order.craft.icon, tr("Being made"), onClick = { go(making(making.order)) }) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) } }
            Status(work)
            val made = work.data.orEmpty()
            if (made.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Your work"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { go(Page(Place.FILES, Studio.FOLDER, tr("Your work"))) }) { Text(tr("See all")) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    made.take(SHOWN).forEach { entry -> FileThumb(http, entry.path, 104.dp) { go(Page(Place.MADE, entry.path)) } }
                }
            }
        }
    }
}

/** How many of the newest creations are shown at once. */
private const val SHOWN = 12

@Composable
private fun MakerTile(title: String, line: String, icon: ImageVector, ready: Boolean, modifier: Modifier, onClick: () -> Unit) = Card(
    onClick = onClick,
    shape = MaterialTheme.shapes.large,
    colors = CardDefaults.cardColors(containerColor = if (ready) MaterialTheme.colorScheme.surfaceContainerLow else Color.Transparent),
    border = if (ready) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = modifier,
) {
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(icon, null, tint = if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Text(title, style = MaterialTheme.typography.titleSmall)
        Hint(line)
    }
}
