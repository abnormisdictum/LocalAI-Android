package app.localchat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/** A plain card that holds [content], under a [title] when it has one. */
@Composable
fun Tray(title: String = "", modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Card(
    shape = MaterialTheme.shapes.extraLarge,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    modifier = modifier.fillMaxWidth(),
) {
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
