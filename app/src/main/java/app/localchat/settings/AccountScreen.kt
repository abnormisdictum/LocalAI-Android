package app.localchat.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.KeyOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.localchat.core.Http
import app.localchat.core.optional
import app.localchat.core.tr
import app.localchat.ui.ActionButton
import app.localchat.ui.AskText
import app.localchat.ui.Confirm
import app.localchat.ui.EmptyState
import app.localchat.ui.ErrorBanner
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.ListPadding
import app.localchat.ui.Panel
import app.localchat.ui.PanelRow
import app.localchat.ui.SecretField
import app.localchat.ui.Section
import app.localchat.ui.rememberCopy
import app.localchat.ui.rememberRemote

/** The Account panel of Settings: who you are, your name and password, and a way to your API keys. */
@Composable
fun AccountPanel(http: Http, onKeys: () -> Unit) {
    val remote = rememberRemote { optional(null) { Account.profile(http) } }
    remote.error?.let { ErrorBanner(it, onAction = { remote.reload(); Unit }.takeIf { remote.data == null }) }
    val profile = remote.data ?: return
    var dialog by remember { mutableStateOf("") }
    Panel(tr("Your account"), Icons.Outlined.Person, listOf(profile.name, profile.email).filter(String::isNotBlank).joinToString(" · "), startOpen = false) {
        PanelRow(profile.name.ifBlank { tr("No name") }, listOf(profile.email, role(profile)).filter(String::isNotBlank).joinToString("\n"), Icons.Outlined.Badge, onClick = { dialog = "name" })
        if (profile.provider == "local") PanelRow(tr("Change password"), "", Icons.Outlined.Password, onClick = { dialog = "password" })
        PanelRow(tr("API keys"), tr("Keys for other apps and scripts to use your account."), Icons.Outlined.Key, onClick = onKeys)
    }
    when (dialog) {
        "name" -> AskText(tr("Your name"), tr("Name"), Icons.Outlined.Badge, initial = profile.name, action = tr("Save"), onDismiss = { dialog = "" }, onDone = { name ->
            dialog = ""
            remote.act { Account.rename(http, name) }
        })
        "password" -> PasswordDialog(onDismiss = { dialog = "" }) { current, new ->
            dialog = ""
            remote.act { Account.changePassword(http, current, new) }
        }
    }
}

private fun role(profile: Profile) = if (profile.role == "admin") tr("Administrator") else tr("Member")

@Composable
private fun PasswordDialog(onDismiss: () -> Unit, onDone: (current: String, new: String) -> Unit) {
    val current = rememberTextFieldState()
    val new = rememberTextFieldState()
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.Lock, null) },
        title = { Text(tr("Change password")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SecretField(current, tr("Current password"), Icons.Outlined.Lock, singleLine = true)
                SecretField(new, tr("New password"), Icons.Outlined.Password, singleLine = true)
            }
        },
        confirmButton = { TextButton(onClick = { onDone(current.text.toString(), new.text.toString()) }, enabled = current.text.isNotEmpty() && new.text.length >= 8) { Text(tr("Change")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}

/** Your API keys: make one (shown once), see when each was used, revoke one. */
@Composable
fun ApiKeysScreen(http: Http, onBack: () -> Unit) {
    val remote = rememberRemote { Account.keys(http) }
    var making by remember { mutableStateOf(false) }
    var made by rememberSaveable { mutableStateOf("") }
    Section(tr("API keys"), onBack, remote, button = {
        ActionButton(tr("New key"), Icons.Outlined.Add) { making = true }
    }) {
        if (remote.data?.isEmpty() == true) EmptyState(Icons.Outlined.Key, tr("No API keys yet. A key lets another app or script use LocalAI as you."))
        LazyColumn(contentPadding = ListPadding) {
            items(remote.data.orEmpty(), key = { it.id }) { key -> KeyItem(key) { remote.act { Account.revokeKey(http, key) } } }
        }
    }
    if (making) NewKeyDialog(onDismiss = { making = false }) { name, expiry ->
        making = false
        remote.act { made = Account.createKey(http, name, expiry) }
    }
    if (made.isNotEmpty()) {
        val copy = rememberCopy()
        AlertDialog(
            onDismissRequest = { made = "" },
            icon = { Icon(Icons.Outlined.Key, null) },
            title = { Text(tr("Your new key")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(tr("Copy it now: it won't be shown again."))
                    SelectionContainer { Text(made, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium) }
                }
            },
            confirmButton = { TextButton(onClick = { made = "" }) { Text(tr("Done")) } },
            dismissButton = {
                OutlinedButton(onClick = { copy(made) }) {
                    Icon(Icons.Outlined.ContentCopy, null, Modifier.padding(end = 8.dp).size(18.dp))
                    Text(tr("Copy"))
                }
            },
        )
    }
}

@Composable
private fun KeyItem(key: ApiKey, onRevoke: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    val detail = listOf(
        "${key.prefix}…",
        tr("made {}", key.created.take(10)),
        key.lastUsed.takeIf(String::isNotBlank)?.let { tr("last used {}", it.take(10)) } ?: tr("never used"),
        tr("paused").takeIf { key.disabled },
    ).filterNotNull().joinToString(" · ")
    Item(key.name, Icons.Outlined.Key, detail, trailing = {
        IconButton(onClick = { asking = true }) { Icon(Icons.Outlined.KeyOff, tr("Revoke {}", key.name)) }
    })
    if (asking) Confirm(tr("Revoke {}?", key.name), tr("Apps using this key stop working at once."), tr("Revoke"), onConfirm = { asking = false; onRevoke() }, onDismiss = { asking = false })
}

@Composable
private fun NewKeyDialog(onDismiss: () -> Unit, onDone: (name: String, expiry: String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var expiry by rememberSaveable { mutableStateOf("90d") }
    val choices = listOf("30d" to tr("30 days"), "90d" to tr("90 days"), "1y" to tr("1 year"))
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.Key, null) },
        title = { Text(tr("New API key")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(tr("What it's for")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Hint(tr("Expires after"))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    choices.forEachIndexed { index, (value, label) ->
                        SegmentedButton(expiry == value, onClick = { expiry = value }, shape = SegmentedButtonDefaults.itemShape(index, choices.size)) { Text(label) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(name.trim(), expiry) }, enabled = name.isNotBlank()) { Text(tr("Make key")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}
