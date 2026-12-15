package app.localchat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.localchat.ChatViewModel
import app.localchat.Thinking

/** Where the server is and how to get through to it (address, API key, proxy headers), and how replies are shown. */
@Composable
fun SettingsScreen(vm: ChatViewModel, onDone: () -> Unit) {
    var url by rememberSaveable { mutableStateOf(vm.config.baseUrl) }
    val key = rememberTextFieldState(vm.config.apiKey)
    val headers = rememberTextFieldState(vm.config.headers)
    var thinkOpen by rememberSaveable { mutableStateOf(vm.thinkTags.open) }
    var thinkClose by rememberSaveable { mutableStateOf(vm.thinkTags.close) }
    Section("Settings", onBack = onDone.takeIf { vm.config.baseUrl.isNotBlank() }) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(20.dp).imePadding(),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text("The app talks only to the server you enter here. Nothing else is contacted.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            FormGroup("Server") {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Server address") },
                    placeholder = { Text("https://localai.example.com") },
                    leadingIcon = { Icon(Icons.Outlined.Dns, null) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                SecretField(key, "LocalAI API key (optional)", Icons.Outlined.Key, singleLine = true)
            }
            FormGroup("Reverse proxy") {
                SecretField(headers, "Headers, one \"Name: value\" per line", Icons.Outlined.Shield, singleLine = false)
                Text(
                    "Sent with every request, for a proxy that checks a header (for example CF-Access-Client-Id and CF-Access-Client-Secret, or Authorization: Basic …). A header here replaces one of the same name, the API key's included.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FormGroup("Thinking tags (this phone only)") {
                Field(thinkOpen, { thinkOpen = it }, "Start tag, e.g. <think>", Icons.Outlined.Code)
                Field(thinkClose, { thinkClose = it }, "End tag, e.g. </think>", Icons.Outlined.Code)
                Text(
                    "How replies mark the model's thinking, which the app folds away. Leave empty to detect " +
                        Thinking.known.joinToString { it.open } + " automatically. Used only for display here; never sent to the server.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(
                onClick = {
                    vm.saveThinkTags(thinkOpen, thinkClose)
                    vm.saveConfig(url, key.text.toString(), headers.text.toString())
                    onDone()
                },
                enabled = url.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Outlined.Link, null, Modifier.padding(end = ButtonDefaults.IconSpacing))
                Text("Save")
            }
        }
    }
}

/** A text field that shows dots (keeping line breaks) until the eye icon is tapped. */
@Composable
private fun SecretField(state: TextFieldState, label: String, icon: ImageVector, singleLine: Boolean) {
    var shown by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(
        state = state,
        label = { Text(label) },
        leadingIcon = { Icon(icon, null) },
        trailingIcon = {
            IconButton(onClick = { shown = !shown }) {
                Icon(if (shown) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (shown) "Hide" else "Show")
            }
        },
        lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(minHeightInLines = 3),
        outputTransformation = if (shown) null else Dots,
        keyboardOptions = KeyboardOptions(keyboardType = if (singleLine) KeyboardType.Password else KeyboardType.Ascii, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Shows every character but line breaks as a dot. */
private val Dots = OutputTransformation {
    (0 until length).filter { charAt(it) != '\n' }.forEach { replace(it, it + 1, "•") }
}
