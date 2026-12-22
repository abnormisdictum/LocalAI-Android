package app.localchat.server

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import app.localchat.core.models
import app.localchat.core.text
import app.localchat.core.tr

/** Title-bar button showing the current model; tapping lists the models the server offers. */
@Composable
fun ModelPicker(selected: String, models: List<String>, onSelect: (String) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(selected.ifBlank { tr("No model") }, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Filled.ExpandMore, null)
        }
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        models.forEach { model ->
            DropdownMenuItem(
                text = { Text(model) },
                leadingIcon = { Icon(if (model == selected) Icons.Filled.Check else Icons.Outlined.Memory, null) },
                onClick = { onSelect(model); open = false },
            )
        }
    }
}
