package app.localchat.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import app.localchat.R

/** Title-bar button showing the current model; tapping lists the models the server offers. */
@Composable
fun ModelPicker(selected: String, models: List<String>, onSelect: (String) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(selected.ifBlank { "No model" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(painterResource(R.drawable.ic_expand), null)
        }
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        models.forEach { model ->
            DropdownMenuItem(text = { Text(model) }, onClick = { onSelect(model); open = false })
        }
    }
}
