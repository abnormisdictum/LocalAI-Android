package app.localchat.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** The frame every server section shares: title, back arrow, actions, an optional button, progress and errors. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Section(
    title: String,
    onBack: (() -> Unit)?,
    remote: Remote<*>? = null,
    actions: @Composable RowScope.() -> Unit = {},
    button: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) = Scaffold(
    containerColor = MaterialTheme.colorScheme.background,
    floatingActionButton = button,
    topBar = {
        TopAppBar(
            title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { onBack?.let { IconButton(onClick = it) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } } },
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

/** The progress line and error of a [Remote]. */
@Composable
fun Status(remote: Remote<*>) {
    if (remote.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    remote.error?.let { ErrorBanner(it) }
}

/** An error, in the theme's error colours with its icon. */
@Composable
fun ErrorBanner(text: String) = Surface(
    color = MaterialTheme.colorScheme.errorContainer,
    contentColor = MaterialTheme.colorScheme.onErrorContainer,
    shape = MaterialTheme.shapes.medium,
    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
) {
    ListItem(
        leadingContent = { Icon(Icons.Outlined.ErrorOutline, null) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) { Text(text, style = MaterialTheme.typography.bodyMedium) }
}

/** One entry of a list: an icon in a tinted circle, a title, an optional detail line and trailing controls. */
@Composable
fun Item(
    title: String,
    icon: ImageVector,
    detail: String = "",
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) = ListItem(
    supportingContent = detail.takeIf { it.isNotBlank() }?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
    leadingContent = { Badge(icon) },
    trailingContent = trailing,
    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
    modifier = onClick?.let { Modifier.clickable(onClick = it) } ?: Modifier,
) { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }

/** An icon on a soft circle of the theme's secondary colour. */
@Composable
fun Badge(icon: ImageVector) = Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
    Icon(icon, null, Modifier.padding(8.dp).size(24.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
}

/** What an empty list shows: a large icon and a hint. */
@Composable
fun EmptyState(icon: ImageVector, text: String) = Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Text(text, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A delete icon that asks before deleting [what]. */
@Composable
fun DeleteButton(what: String, onConfirm: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    IconButton(onClick = { asking = true }) { Icon(Icons.Outlined.Delete, "Delete $what") }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            icon = { Icon(Icons.Outlined.Delete, null) },
            title = { Text("Delete $what?") },
            text = { Text("This removes it from the server.") },
            confirmButton = { TextButton(onClick = { asking = false; onConfirm() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { asking = false }) { Text("Cancel") } },
        )
    }
}

/** A dialog asking for one line of text, such as a new name. */
@Composable
fun AskText(title: String, label: String, icon: ImageVector, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(icon, null) },
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, label = { Text(label) }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onDone(text.trim()) }, enabled = text.isNotBlank()) { Text("Create") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Chips to pick any number of [options] (value to label); [selected] holds the values picked now. */
@Composable
fun MultiPick(label: String, icon: ImageVector, options: Map<String, String>, selected: List<String>, onChange: (List<String>) -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        if (options.isEmpty()) Text("None on the server yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (value, text) ->
                val picked = value in selected
                FilterChip(
                    selected = picked,
                    onClick = { onChange(if (picked) selected - value else selected + value) },
                    label = { Text(text) },
                    leadingIcon = { Icon(if (picked) Icons.Filled.Check else icon, null, Modifier.size(FilterChipDefaults.IconSize)) },
                )
            }
        }
    }

/** A titled group of form fields. */
@Composable
fun FormGroup(title: String, content: @Composable ColumnScope.() -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    content()
}
