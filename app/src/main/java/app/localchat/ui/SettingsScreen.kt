package app.localchat.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DeveloperMode
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Row
import app.localchat.Branding
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.localchat.AppViewModel
import app.localchat.Thinking
import app.localchat.Notices
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.IconButton
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material3.Surface
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.ui.graphics.Color
import app.localchat.talk.TalkSettingsActivity

/**
 * The app's settings: how to reach the server, the server's own settings, and this phone's choices.
 * Without a [dock] it is the first-run setup, which opens the chat once saved.
 */
@Composable
fun SettingsScreen(vm: AppViewModel, dock: (@Composable () -> Unit)?, onOpen: (String) -> Unit) {
    val dev = LocalDevMode.current
    var url by rememberSaveable { mutableStateOf(vm.session.config.baseUrl) }
    val key = rememberTextFieldState(vm.session.config.apiKey)
    val headers = rememberTextFieldState(vm.session.config.headers)
    var thinkOpen by rememberSaveable { mutableStateOf(vm.session.thinkTags.open) }
    var thinkClose by rememberSaveable { mutableStateOf(vm.session.thinkTags.close) }
    val edited = url != vm.session.config.baseUrl || key.text.toString() != vm.session.config.apiKey || headers.text.toString() != vm.session.config.headers ||
        thinkOpen != vm.session.thinkTags.open || thinkClose != vm.session.thinkTags.close
    Section(if (dock == null) "Welcome" else "Settings", dock = dock, button = {
        if (edited && url.isNotBlank()) {
            ExtendedFloatingActionButton(
                onClick = {
                    vm.session.saveThinkTags(thinkOpen, thinkClose)
                    vm.connect(url, key.text.toString(), headers.text.toString())
                    if (dock == null) onOpen(Screens.CHAT)
                },
                icon = { Icon(Icons.Outlined.Link, null) },
                text = { Text(if (dock == null) "Connect" else "Save") },
            )
        }
    }) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp).imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ServerBrand(vm.session.branding, connected = dock != null)
            if (dock == null) Text("Enter the address of your LocalAI server to start. The app talks only to this server.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Panel("Server connection", Icons.Outlined.Dns, "The app talks only to this server.") {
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
                SecretField(key, "API key (if your server needs one)", Icons.Outlined.Key, singleLine = true)
                if (dev) {
                    SecretField(headers, "Proxy headers, one \"Name: value\" per line", Icons.Outlined.Shield, singleLine = false)
                    Hint("Sent with every request, for a reverse proxy that checks a header (for example CF-Access-Client-Id, or Authorization: Basic …). A header here replaces one of the same name, the API key's included.")
                }
            }
            val access = LocalAccess.current
            val connections = dev && access.shows(Screens.CONNECTORS)
            if (dock != null && (access.admin || connections)) {
                Panel("Server", Icons.Outlined.Tune, "Changes apply to everyone using it.") {
                    if (access.admin) PanelRow("Server settings", "Memory, updates, web access and more.", Icons.Outlined.Tune, onClick = { onOpen(Screens.SERVER_SETTINGS) })
                    if (connections) PanelRow("Tool connections", "MCP servers that give chats and agents more tools.", Icons.Outlined.Extension, onClick = { onOpen(Screens.CONNECTORS) })
                }
            }
            if (dock != null && vm.session.access.signedIn) AccountPanel(vm.session.config, onKeys = { onOpen(Screens.API_KEYS) })
            if (dock != null) TalkAssistantPanel()
            Panel("This phone", Icons.Outlined.PhoneAndroid, "Kept on this phone only.") {
                PanelRow(
                    "Developer mode",
                    "Show every server setting, tool connections, proxy headers and error details.",
                    Icons.Outlined.DeveloperMode,
                    trailing = { Switch(dev, onCheckedChange = vm.session::saveDevMode) },
                )
                if (dev) {
                    Field(thinkOpen, { thinkOpen = it }, "Thinking start tag, e.g. <think>", Icons.Outlined.Code)
                    Field(thinkClose, { thinkClose = it }, "Thinking end tag, e.g. </think>", Icons.Outlined.Code)
                    Hint("How replies mark the model's thinking, which the app folds away. Leave empty to detect " + Thinking.known.joinToString { it.open } + " automatically. Never sent to the server.")
                }
            }
            AboutPanel(onLicenses = { onOpen(Screens.LICENSES) })
        }
    }
}

/** The way to the Talk assistant's own settings (mockup P): it keeps its own connection, voice, settings and threads. */
@Composable
private fun TalkAssistantPanel() {
    val context = LocalContext.current
    Surface(
        onClick = { context.startActivity(Intent(context, TalkSettingsActivity::class.java)) },
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
        modifier = Modifier.fillMaxWidth(),
    ) {
        ListItem(
            leadingContent = { Badge(Icons.Outlined.GraphicEq) },
            supportingContent = { Text("Its own connection, voice, settings and talks. Not linked to your chats.") },
            trailingContent = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        ) { Text("Talk assistant", style = MaterialTheme.typography.titleMedium) }
    }
}

/** The server's logo and name, as its LocalAI branding sets them (LocalAI's own before connecting). */
@Composable
private fun ServerBrand(branding: Branding, connected: Boolean) = Row(
    Modifier.fillMaxWidth().padding(vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(16.dp),
) {
    BrandLogo(branding, 56.dp)
    Column {
        Text(branding.name, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Serif)
        Text(
            branding.tagline.ifBlank { if (connected) "Connected" else "Your own AI, on your own server" },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The app's version, license notice and source, and the way to the open-source licenses: the notices the GPL asks an app to show. */
@Composable
private fun AboutPanel(onLicenses: () -> Unit) {
    val context = LocalContext.current
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    val app = Notices.all.first()
    val copy = rememberCopy()
    Panel("About", Icons.Outlined.Info, "${app.name}, version $version") {
        Text("${app.copyright} ${app.about}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PanelRow("Open-source licenses", "The app's license and everything it's built with.", Icons.AutoMirrored.Outlined.Article, onClick = onLicenses)
        PanelRow("Source code", Notices.SOURCE, Icons.Outlined.Code, trailing = {
            IconButton(onClick = { copy("https://${Notices.SOURCE}") }) { Icon(Icons.Outlined.ContentCopy, "Copy the address") }
        })
    }
}
