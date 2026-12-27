package app.localchat.updates

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import app.localchat.core.tr
import app.localchat.inbox.rememberNotifications
import app.localchat.ui.Hint
import app.localchat.ui.Panel
import app.localchat.ui.PanelRow
import app.localchat.ui.Picker
import app.localchat.ui.amount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the panel shows: where an update stands, and how much of it is here. */
private data class Seen(val status: Status, val here: Long, val allowed: Boolean)

/** How often the app looks for a new version of itself, and how the one it found is doing. */
@Composable
fun UpdatesPanel() = Panel(tr("App updates"), Icons.Outlined.SystemUpdateAlt) {
    val context = LocalContext.current
    val updates = remember { Updates(context.applicationContext) }
    var every by remember { mutableStateOf(updates.every) }
    var asking by rememberSaveable { mutableStateOf(false) }
    val notify = rememberNotifications { asking = !context.packageManager.canRequestPackageInstalls() }
    Picker(tr("Check for new versions"), Icons.Outlined.Schedule, every, Every.entries.associateWith { it.label }) { choice ->
        val first = every == Every.NEVER && choice != Every.NEVER
        updates.choose(choice)
        every = choice
        if (first) notify()
    }
    if (every == Every.NEVER) Hint(tr("While this is Never, the part of the app that talks to GitHub is not running and cannot start.")) else {
        rememberSeen(updates)?.let { seen ->
            Progress(updates, seen)
            if (!seen.allowed) PanelRow(tr("Waiting for your OK"), tr("Android asks before an app may install updates."), Icons.Outlined.VerifiedUser, onClick = { asking = true })
        }
        Hint(tr("Checks go to GitHub, where this app is published. It sees your internet address, but nothing about your chats or server."))
    }
    if (asking) AllowInstall { asking = false }
}

/** Follows what the other process writes down, for as long as it is looked at. */
@Composable
private fun rememberSeen(updates: Updates): Seen? {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var seen by remember { mutableStateOf<Seen?>(null) }
    LifecycleResumeEffect(updates) {
        val following = owner.lifecycleScope.launch {
            while (true) {
                seen = withContext(Dispatchers.IO) { updates.status.let { Seen(it, it.release?.let(updates::apk)?.length() ?: 0, context.packageManager.canRequestPackageInstalls()) } }
                delay(LOOK_MS)
            }
        }
        onPauseOrDispose { following.cancel() }
    }
    return seen
}

@Composable
private fun Progress(updates: Updates, seen: Seen) {
    val context = LocalContext.current
    val (step, checked, release, why) = seen.status
    val version = release?.version.orEmpty()
    val size = amount(release?.size ?: 0)
    when (step) {
        Step.NEW -> Standing(tr("Not checked yet"), "", Icons.Outlined.Schedule, tr("Check now"), updates::check)
        Step.CHECKING -> Standing(tr("Looking for a new version…"), "", Icons.Outlined.Schedule, tr("Check now"), updates::check)
        Step.CURRENT -> Standing(tr("Up to date"), tr("Checked {}", DateUtils.getRelativeTimeSpanString(checked, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)), Icons.Outlined.CheckCircle, tr("Check now"), updates::check)
        Step.FAILED -> Standing(tr("The update didn't work"), why, Icons.Outlined.ErrorOutline, tr("Check now"), updates::check)
        Step.REFUSED -> PanelRow(tr("{} can't be installed", version), tr("It is not signed with this app's key, so it was thrown away."), Icons.Outlined.ErrorOutline)
        Step.WAITING -> Standing(tr("{} waits for Wi-Fi", version), size, Icons.Outlined.WifiOff, tr("Use mobile data")) { updates.download(mobile = true) }
        Step.STOPPED -> Standing(tr("{} is available", version), size, Icons.Outlined.Download, tr("Download")) { updates.download(mobile = true) }
        Step.DOWNLOADING -> Column {
            PanelRow(tr("Downloading {}", version), tr("{} of {}", amount(seen.here), size), Icons.Outlined.Download) { IconButton(updates::stop) { Icon(Icons.Outlined.Close, tr("Stop the download")) } }
            LinearProgressIndicator(progress = { seen.here.toFloat() / (release?.size ?: 1) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        }
        Step.READY -> PanelRow(tr("{} is ready", version), tr("Tap to see what's new, and to update."), Icons.Outlined.DownloadDone, onClick = { context.startActivity(UpdateActivity.intent(context)) })
    }
}

/** A row that says how it stands, with a button for what can be done about it. */
@Composable
private fun Standing(title: String, detail: String, icon: ImageVector, button: String, onClick: () -> Unit) =
    PanelRow(title, detail, icon) { TextButton(onClick) { Text(button) } }

/** Says why Android's page about installing apps opens next, before it does. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AllowInstall(onClose: () -> Unit) = ModalBottomSheet(
    onDismissRequest = onClose, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
) {
    val allow = rememberInstallAllowed { onClose() }
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(tr("Let the app install its updates"), style = MaterialTheme.typography.titleLarge)
        Text(tr("Android opens its settings next. Turn on “Allow from this source” for LocalAI, then come back. You do this once."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(tr("Android only accepts an update signed with the same key as the app you have now."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClose, Modifier.weight(1f)) { Text(tr("Not now")) }
            Button(allow, Modifier.weight(1f)) { Text(tr("Open settings")) }
        }
    }
}

private const val LOOK_MS = 700L
