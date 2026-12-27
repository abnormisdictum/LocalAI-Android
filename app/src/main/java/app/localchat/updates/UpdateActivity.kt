package app.localchat.updates

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.localchat.browser.LocalWork
import app.localchat.core.tr
import app.localchat.create.Meeting
import app.localchat.create.Workshop
import app.localchat.ui.AppTheme
import app.localchat.ui.ErrorBanner

/** What is new in the version that is ready, over whatever is on screen, and the button that installs it. Its notification can press that button right away. */
class UpdateActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val updates = Updates(this)
        val release = updates.status.takeIf { it.step == Step.READY }?.release ?: return finish() // it was installed, or turned off, since
        val install = { Installer.install(this, updates.apk(release)) }
        if (savedInstanceState == null && intent.action == INSTALL && packageManager.canRequestPackageInstalls() && !busy()) install()
        setContent { AppTheme { NewVersion(release, packageManager.getPackageInfo(packageName, 0).versionName.orEmpty(), install, ::finish) } }
    }

    companion object {
        private const val INSTALL = "app.localchat.action.INSTALL"

        fun intent(context: Context, install: Boolean = false): Intent = Intent(context, UpdateActivity::class.java).setAction(if (install) INSTALL else null)
    }
}

/** Whether something runs on this phone that would be lost with the app. */
private fun busy() = Meeting.since.value > 0 || LocalWork.going.value.isNotEmpty() || Workshop.makings.value.any { it.going }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewVersion(release: Release, current: String, onInstall: () -> Unit, onClose: () -> Unit) = ModalBottomSheet(
    onDismissRequest = onClose, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
) {
    val installing by Installer.state.collectAsState()
    val allowed = rememberInstallAllowed { if (it) onInstall() }
    if (installing.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (installing.why.isNotEmpty()) ErrorBanner(installing.why)
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column {
            Text(tr("What's new in {}", release.version), style = MaterialTheme.typography.titleLarge)
            Text(tr("You have {}", current), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        release.changes.ifEmpty { listOf(tr("Its makers wrote nothing about this version.")) }.forEach { change ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("•", color = MaterialTheme.colorScheme.primary)
                Text(change)
            }
        }
        if (busy()) Text(tr("A recording or an answer is still going on. Updating now ends it."), color = MaterialTheme.colorScheme.error)
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(onClose, Modifier.weight(1f)) { Text(tr("Later")) }
        Button(allowed, Modifier.weight(1f), enabled = !installing.busy) { Text(tr("Update")) }
    }
}

/** Has the person allow this app to install its updates, if they didn't yet, on Android's own page for it; then says to [next] whether they do. */
@Composable
fun rememberInstallAllowed(next: (Boolean) -> Unit): () -> Unit {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { next(context.packageManager.canRequestPackageInstalls()) }
    return { if (context.packageManager.canRequestPackageInstalls()) next(true) else ask.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())) }
}
