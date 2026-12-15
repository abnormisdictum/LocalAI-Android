package app.localchat.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.R

/** The frame every server section shares: title, back arrow, a progress line while busy, and errors. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Section(
    title: String,
    onBack: () -> Unit,
    remote: Remote<*>? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) = Scaffold(
    containerColor = MaterialTheme.colorScheme.background,
    topBar = {
        TopAppBar(
            title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), "Back") } },
            actions = actions,
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        )
    },
) { padding ->
    Column(Modifier.fillMaxSize().padding(padding)) {
        remote?.let { Status(it) }
        content()
    }
}

/** One tappable entry of a list. */
@Composable
fun Item(title: String, detail: String = "", onClick: () -> Unit = {}, trailing: @Composable () -> Unit = {}) = ListItem(
    headlineContent = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    supportingContent = detail.takeIf { it.isNotBlank() }?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
    trailingContent = trailing,
    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
    modifier = Modifier.clickable(onClick = onClick),
)

/** A delete icon that asks before deleting [what]. */
@Composable
fun DeleteButton(what: String, onConfirm: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    IconButton(onClick = { asking = true }) { Icon(painterResource(R.drawable.ic_delete), "Delete $what") }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Delete $what?") },
            text = { Text("This removes it from the server.") },
            confirmButton = { TextButton(onClick = { asking = false; onConfirm() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { asking = false }) { Text("Cancel") } },
        )
    }
}

/** A dialog asking for one line of text, such as a new name. */
@Composable
fun AskText(title: String, label: String, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, label = { Text(label) }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onDone(text.trim()) }, enabled = text.isNotBlank()) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Chips to pick any number of [options] (value to label); [selected] holds the values picked now. */
@Composable
fun MultiPick(label: String, options: Map<String, String>, selected: List<String>, onChange: (List<String>) -> Unit) = Column {
    Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (options.isEmpty()) Text("None on the server yet.", style = MaterialTheme.typography.bodySmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, text) ->
            FilterChip(
                selected = value in selected,
                onClick = { onChange(if (value in selected) selected - value else selected + value) },
                label = { Text(text) },
            )
        }
    }
}

/** The progress line and error of a [Remote], for content drawn inside a [Section] without one. */
@Composable
fun Status(remote: Remote<*>) {
    if (remote.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    remote.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
}
