package app.localchat.projects

import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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

/**
 * A sheet to pick one of [projects], with a search. [none] adds a "No project" choice at the top,
 * labelled with that text; [selected] is ticked ("" for no project).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectPicker(title: String, projects: List<Project>, selected: String?, none: String?, onDismiss: () -> Unit, onPick: (Project?) -> Unit) =
    ModalBottomSheet(onDismissRequest = onDismiss) {
        var query by remember { mutableStateOf("") }
        val found = projects.filter { it.name.contains(query.trim(), ignoreCase = true) }
        val tick = @Composable { on: Boolean -> if (on) Icon(Icons.Outlined.Check, tr("Chosen"), tint = MaterialTheme.colorScheme.primary) }
        LazyColumn(Modifier.navigationBarsPadding().padding(horizontal = 16.dp), contentPadding = ListPadding) {
            item { Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 4.dp)) }
            if (projects.size > SEARCH_FROM) item { FilterField(query, { query = it }, tr("Find a project")) }
            if (none != null && query.isBlank()) item { Item(none, Icons.Outlined.FolderOff, onClick = { onPick(null) }, trailing = { tick(selected == "") }) }
            items(found, key = { it.id }) { project ->
                Item(project.name, Icons.Outlined.Folder, project.description, onClick = { onPick(project) }, trailing = { tick(selected == project.id) })
            }
            if (projects.isEmpty()) item { Hint(tr("No active projects yet. Make one under Projects in the side panel.")) }
        }
    }

/** Below this many projects the list is short enough to scan, so no search box. */
private const val SEARCH_FROM = 6
