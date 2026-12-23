package app.localchat.server

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.core.models
import app.localchat.core.text
import app.localchat.core.tr

/** The current model's name, in the [style] and [color] of what stands around it; tapping it lists the models the server offers. */
@Composable
fun ModelPicker(
    selected: String, models: List<String>, modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.titleMedium, color: Color = MaterialTheme.colorScheme.onSurface, onSelect: (String) -> Unit,
) = Box(modifier) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.clickable(role = Role.Button) { open = true }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(selected.ifBlank { tr("No model") }, Modifier.weight(1f, fill = false), color, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(Icons.Filled.ExpandMore, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
