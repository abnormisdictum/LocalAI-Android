package app.localchat.settings

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeveloperMode
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.localchat.AppViewModel
import app.localchat.chat.Thinking
import app.localchat.core.Branding
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.access
import app.localchat.core.all
import app.localchat.core.branding
import app.localchat.core.tr
import app.localchat.core.whole
import app.localchat.inbox.AlertsPanel
import app.localchat.projects.chats
import app.localchat.talk.TalkSettingsActivity
import app.localchat.ui.ActionButton
import app.localchat.ui.Badge
import app.localchat.ui.BrandLogo
import app.localchat.ui.Field
import app.localchat.ui.Hint
import app.localchat.ui.LocalDevMode
import app.localchat.ui.Panel
import app.localchat.ui.PanelRow
import app.localchat.ui.Plate
import app.localchat.ui.Section
import app.localchat.ui.Stack
import app.localchat.ui.SwitchRow
import app.localchat.ui.Tray
import app.localchat.ui.rememberCopy
import app.localchat.updates.UpdatesPanel

/** The first screen: which server to use. The chat opens once it is saved. */
@Composable
fun WelcomeScreen(vm: AppViewModel) {
    val fields = rememberServerFields(vm.session.config)
    Section(tr("Welcome"), button = { if (fields.address.isNotBlank()) ActionButton(tr("Connect"), Icons.Outlined.Link) { vm.connect(fields.config) } }) {
        Stack {
            ServerBrand(vm.session.branding, connected = false)
            Text(tr("Enter the address of your LocalAI server to start. The app talks only to this server."), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Tray(tr("Server connection")) { ServerForm(fields, whole = false) }
            DeveloperMode(vm)
        }
    }
}

/** The app's settings: its servers, the person's account, and this phone's choices. */
@Composable
fun SettingsScreen(vm: AppViewModel, onBack: () -> Unit, onOpen: (Page) -> Unit) {
    val dev = LocalDevMode.current
    var thinkOpen by rememberSaveable { mutableStateOf(vm.session.thinkTags.open) }
    var thinkClose by rememberSaveable { mutableStateOf(vm.session.thinkTags.close) }
    val edited = thinkOpen != vm.session.thinkTags.open || thinkClose != vm.session.thinkTags.close
    Section(tr("Settings"), onBack, edited = edited, button = { if (edited) ActionButton(tr("Save"), Icons.Outlined.Check) { vm.session.saveThinkTags(thinkOpen, thinkClose) } }) {
        Stack {
            ServerBrand(vm.session.branding, connected = true)
            Tray {
                PanelRow(tr("Servers"), vm.session.config.label + tr(". The app talks only to the server in use."), Icons.Outlined.Dns, onClick = { onOpen(Page(Place.SERVERS)) })
                PanelRow(tr("Appearance"), tr("Light or dark, colour and text size"), Icons.Outlined.Palette, onClick = { onOpen(Page(Place.APPEARANCE)) })
                PanelRow(tr("This phone"), tr("App lock, recent apps"), Icons.Outlined.PhoneAndroid, onClick = { onOpen(Page(Place.PHONE)) })
                PanelRow(tr("Browser"), tr("How the assistant browses in chats"), Icons.Outlined.Language, onClick = { onOpen(Page(Place.BROWSER)) })
                PanelRow(tr("Phone as a tool"), tr("Alarms, calendar, contacts and location for chats"), Icons.Outlined.Build, onClick = { onOpen(Page(Place.PHONE_TOOLS)) })
            }
            if (vm.session.access.signedIn) AccountPanel(vm.session.http, onKeys = { onOpen(Page(Place.API_KEYS)) })
            AlertsPanel(vm.alerts)
            TalkAssistantPanel()
            DeveloperMode(vm)
            if (dev) Panel(tr("Thinking tags"), Icons.Outlined.Code) {
                Field(thinkOpen, { thinkOpen = it }, tr("Thinking start tag, e.g. <think>"), Icons.Outlined.Code)
                Field(thinkClose, { thinkClose = it }, tr("Thinking end tag, e.g. </think>"), Icons.Outlined.Code)
                Hint(tr("How replies mark the model's thinking, which the app folds away. Leave empty to detect {} automatically. Never sent to the server.", Thinking.known.joinToString { it.open }))
            }
            UpdatesPanel()
            AboutPanel(onLicenses = { onOpen(Page(Place.LICENSES)) })
        }
    }
}

@Composable
private fun DeveloperMode(vm: AppViewModel) = Tray {
    SwitchRow(tr("Developer mode"), tr("Show every server setting, tool connections, proxy headers and error details."), Icons.Outlined.DeveloperMode, on = LocalDevMode.current, onSet = vm.session::saveDevMode)
}

/** The way to the Talk assistant's own settings (mockup P): it keeps its own connection, voice, settings and threads. */
@Composable
private fun TalkAssistantPanel() {
    val context = LocalContext.current
    Plate(Modifier.fillMaxWidth()) {
        ListItem(
            leadingContent = { Badge(Icons.Outlined.GraphicEq) },
            supportingContent = { Text(tr("Its own connection, voice, settings and talks. Not linked to your chats.")) },
            trailingContent = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.clickable { context.startActivity(Intent(context, TalkSettingsActivity::class.java)) },
        ) { Text(tr("Talk assistant"), style = MaterialTheme.typography.titleMedium) }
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
            branding.tagline.ifBlank { if (connected) tr("Connected") else tr("Your own AI, on your own server") },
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
    Panel(tr("About"), Icons.Outlined.Info, tr("{}, version {}", app.name, version)) {
        Text("${app.copyright} ${app.about}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PanelRow(tr("Open-source licenses"), tr("The app's license and everything it's built with."), Icons.AutoMirrored.Outlined.Article, onClick = onLicenses)
        PanelRow(tr("Source code"), Notices.SOURCE, Icons.Outlined.Code, trailing = {
            IconButton(onClick = { copy("https://${Notices.SOURCE}") }) { Icon(Icons.Outlined.ContentCopy, tr("Copy the address")) }
        })
    }
}
