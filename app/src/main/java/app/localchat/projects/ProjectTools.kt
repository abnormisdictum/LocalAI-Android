package app.localchat.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.localchat.core.tr
import app.localchat.ui.FilterField
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.ListPadding
import app.localchat.ui.Panel

/**
 * A project's two tool lists, as on the web: what it attaches (always on in its chats and agents) and
 * its limit (only these may be used). [choices] is what is installed, by kind; a kind missing from it
 * couldn't be read, so its names are taken as they are. Attached names outside a limit with entries
 * are marked, since the server refuses that.
 */
@Composable
fun ToolEditor(attached: ToolLists, limit: ToolLists, choices: Map<ToolKind, List<ToolChoice>>, blocked: Boolean, onAttached: (ToolLists) -> Unit, onLimit: (ToolLists) -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel(tr("Attached"), Icons.Outlined.Link, tr("Always on for this project's chats and agents")) {
            Hint(tr("Every chat and agent of this project gets these on, also chats that already exist. A chat cannot switch them off."))
            if (blocked) Hint(tr("Attached tools are off while someone else can change this project's folder."))
            ToolLists.kinds.forEach { kind -> ToolGroup(kind, attached[kind], choices[kind], outside = attached.outside(limit).toSet()) { onAttached(attached.with(kind, it)) } }
        }
        Panel(tr("Limit"), Icons.Outlined.Tune, tr("Only these can be used")) {
            Hint(tr("Empty means no limit. When a list has entries, new chats start with only those on, and the project's agents can use only those."))
            ToolLists.kinds.forEach { kind -> ToolGroup(kind, limit[kind], choices[kind], outside = emptySet()) { onLimit(limit.with(kind, it)) } }
        }
        attached.outside(limit).takeIf { it.isNotEmpty() }?.let { names ->
            Text(
                tr("Attached but outside the limit: {}. Add them to the limit or detach them; the server refuses the project as it is.", names.joinToString()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }

/** One kind's names as chips that can be removed, each marked when it does nothing now, and an Add chip. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolGroup(kind: ToolKind, names: List<String>, choices: List<ToolChoice>?, outside: Set<String>, onChange: (List<String>) -> Unit) {
    var adding by remember { mutableStateOf(false) }
    HorizontalDivider()
    Text(kind.title, style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        names.forEach { name ->
            val choice = choices?.firstOrNull { it.value == name }
            val problem = when {
                name in outside -> tr("Outside the limit")
                choices != null && choice == null -> tr("Not available")
                choice?.usable == false -> tr("Off now")
                else -> null
            }
            InputChip(
                selected = problem == null,
                onClick = { onChange(names - name) },
                label = { Text(listOfNotNull(choice?.label ?: name, problem).joinToString(" · ")) },
                trailingIcon = { Icon(Icons.Outlined.Close, tr("Remove {}", name), Modifier.size(InputChipDefaults.IconSize)) },
                colors = if (problem == null) InputChipDefaults.inputChipColors() else InputChipDefaults.inputChipColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    labelColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
            )
        }
        AssistChip(onClick = { adding = true }, label = { Text(tr("Add")) }, leadingIcon = { Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)) })
    }
    if (adding) AddTool(kind, choices.orEmpty().filter { it.value !in names }, onAdd = { adding = false; onChange(names + it) }, onDismiss = { adding = false })
}

/** Picks one installed [choices] entry, found by typing; a typed name that isn't installed can still be added. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddTool(kind: ToolKind, choices: List<ToolChoice>, onAdd: (String) -> Unit, onDismiss: () -> Unit) = ModalBottomSheet(onDismissRequest = onDismiss) {
    var query by remember { mutableStateOf("") }
    val typed = query.trim()
    val found = choices.filter { it.label.contains(typed, ignoreCase = true) || it.value.contains(typed, ignoreCase = true) }
    LazyColumn(Modifier.navigationBarsPadding().padding(horizontal = 16.dp), contentPadding = ListPadding) {
        item { Text(tr("Add to {}", kind.title.lowercase()), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 4.dp)) }
        item { FilterField(query, { query = it }, tr("Find or type a name")) }
        if (choices.isEmpty()) item { Hint(tr("Nothing installed to pick from. Type a name instead.")) }
        items(found, key = { it.value }) { choice ->
            Item(choice.label, Icons.Outlined.Add, listOfNotNull(choice.value.takeIf { it != choice.label }, tr("Off now").takeUnless { choice.usable }).joinToString(" · "), onClick = { onAdd(choice.value) })
        }
        if (typed.isNotEmpty() && choices.none { it.value == typed }) item {
            Item(tr("Add “{}”", typed), Icons.Outlined.Add, tr("Not installed here: it does nothing until it is."), onClick = { onAdd(typed) })
        }
    }
}
