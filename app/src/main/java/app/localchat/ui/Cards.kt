package app.localchat.ui

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.localchat.core.number
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.create.icon
import kotlinx.coroutines.delay

/** A plain card that holds [content], under a [title] when it has one. */
@Composable
fun Tray(title: String = "", modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Plate(modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (title.isNotEmpty()) Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

/** A page of [Tray]s and buttons, one under the other. */
@Composable
fun Stack(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(ListPadding), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)

/** Chips of which one is [picked]: each of [options] is a value and the words for it. */
@Composable
fun <T> OneOf(options: List<Pair<T, String>>, picked: T, onPick: (T) -> Unit, more: @Composable () -> Unit = {}) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    options.forEach { (value, label) -> FilterChip(value == picked, onClick = { onPick(value) }, label = { Text(label) }) }
    more()
}

/** [OneOf] under its [title]. */
@Composable
fun <T> Choice(title: String, options: List<Pair<T, String>>, picked: T, onPick: (T) -> Unit) = Column {
    Text(title, style = MaterialTheme.typography.titleSmall)
    OneOf(options, picked, onPick)
}

/** Buttons side by side, wrapping where the screen ends. */
@Composable
fun Buttons(content: @Composable () -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }

/** What to do first with what is shown: a filled button. */
@Composable
fun MainButton(label: String, icon: ImageVector, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) = Button(onClick, modifier, enabled) { Labelled(label, icon) }

/** What else can be done: a softer button. */
@Composable
fun SideButton(label: String, icon: ImageVector, enabled: Boolean = true, onClick: () -> Unit) = FilledTonalButton(onClick, enabled = enabled) { Labelled(label, icon) }

@Composable
private fun Labelled(label: String, icon: ImageVector) {
    Icon(icon, null, Modifier.padding(end = 8.dp).size(18.dp))
    Text(label)
}

/** A row that shows which of [options] (value to words) is [selected] and lists them when tapped; [gone] stands for one that isn't offered. */
@Composable
fun <T> Picker(label: String, icon: ImageVector, selected: T, options: Map<T, String>, gone: String = "", onSelect: (T) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    Item(options[selected] ?: gone, icon, label, onClick = { open = true }, trailing = { Icon(Icons.Filled.ArrowDropDown, null) })
    DropdownMenu(open, onDismissRequest = { open = false }) {
        options.forEach { (value, text) -> DropdownMenuItem({ Text(text) }, onClick = { open = false; onSelect(value) }) }
    }
}

/** An amount of [bytes] in words, such as "4.8 GB". */
@Composable
fun amount(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

/** How full something is: a name, the amount in words and a bar. */
@Composable
fun Meter(title: String, detail: String, part: Float, color: Color = MaterialTheme.colorScheme.primary) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Row {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    LinearProgressIndicator(progress = { part.coerceIn(0f, 1f) }, color = color, modifier = Modifier.fillMaxWidth())
}

/** A few numbers side by side, each over what it counts. */
@Composable
fun Figures(vararg figures: Pair<String, String>) = Row(Modifier.fillMaxWidth()) {
    figures.forEach { (number, name) ->
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text(number, style = MaterialTheme.typography.headlineSmall)
            Text(name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The parts of a screen, of which one ([at]) is shown. They share the width when every name fits on one line, and scroll sideways otherwise. */
@Composable
fun Tabs(at: Int, vararg titles: String, onPick: (Int) -> Unit) = BoxWithConstraints(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge
    val widest = with(LocalDensity.current) { titles.maxOf { measurer.measure(it, style).size.width }.toDp() } + 26.dp
    val fits = widest * titles.size + 8.dp <= maxWidth
    val row = if (fits) Modifier.fillMaxWidth() else Modifier.horizontalScroll(rememberScrollState())
    Row(Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest).then(row).selectableGroup().padding(4.dp)) {
        titles.forEachIndexed { index, title ->
            val chosen = at == index
            Box(
                (if (fits) Modifier.weight(1f) else Modifier).heightIn(min = 40.dp).clip(CircleShape)
                    .background(if (chosen) MaterialTheme.colorScheme.background else Color.Transparent)
                    .selectable(chosen, role = Role.Tab) { onPick(index) }.padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) { Text(title, style = style, maxLines = 1, color = if (chosen) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/** A word or two about something, on a small label of its [tint]. */
@Composable
fun Tag(text: String, tint: Tint) {
    val (behind, front) = tint.pair(MaterialTheme.colorScheme.isDark)
    Text(text, Modifier.background(behind, MaterialTheme.shapes.small).padding(horizontal = 8.dp, vertical = 3.dp), front, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** The first letter of a [name] on a colour of its own, which stays the same for the same [id]. */
@Composable
fun Initial(name: String, id: String, size: Dp = 48.dp) = Tile(ownTint(id), size) { front ->
    Text(name.trim().let { if (it.isEmpty()) "" else it.substring(0, it.offsetByCodePoints(0, 1)) }.uppercase(), Modifier.clearAndSetSemantics {}, front, style = with(LocalDensity.current) { (size * 0.46f).toSp() }.let { MaterialTheme.typography.titleLarge.copy(fontSize = it, lineHeight = it) })
}

/** A square picture of [size] in the colours of its [tint], with what is drawn on it in the colour it is given. */
@Composable
fun Tile(tint: Tint, size: Dp, content: @Composable (Color) -> Unit) {
    val (behind, front) = tint.pair(MaterialTheme.colorScheme.isDark)
    Box(Modifier.size(size).background(behind, MaterialTheme.shapes.medium), Alignment.Center) { content(front) }
}

/** The colour of the thing with this [id]: it says nothing by itself, only tells things apart. */
fun ownTint(id: String) = OWN[id.hashCode().mod(OWN.size)]

private val OWN = listOf(Tint.CLAY, Tint.GREEN, Tint.BLUE, Tint.GOLD, Tint.PLUM)

/** The choice in a menu that deletes something, in the theme's alert colour. */
@Composable
fun DeleteItem(label: String = tr("Delete"), onClick: () -> Unit) = DropdownMenuItem(
    text = { Text(label) },
    leadingIcon = { Icon(Icons.Outlined.Delete, null) },
    colors = MaterialTheme.colorScheme.error.let { MenuDefaults.itemColors(textColor = it, leadingIconColor = it) },
    onClick = onClick,
)

/** Does [work] now and every [pace] milliseconds after it, while the screen is looked at. */
@Composable
fun WhileSeen(key: Any?, pace: () -> Long, work: suspend () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, key) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                work()
                delay(pace())
            }
        }
    }
}
