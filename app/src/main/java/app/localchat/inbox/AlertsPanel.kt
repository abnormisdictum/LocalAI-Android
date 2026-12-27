package app.localchat.inbox

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.localchat.core.tr
import app.localchat.ui.Hint
import app.localchat.ui.Panel
import app.localchat.ui.PanelRow
import app.localchat.ui.SwitchRow

/** What having notifications on means, said before they are turned on. */
val ALERTS_COST get() = tr("The app keeps one connection to your server open, so everything arrives at once and no Google service is used. Android shows a permanent, silent notification for it, and it uses some battery.")

/** Turns notifications on and off; [refused] while Android itself blocks them. */
class AlertSwitch(val refused: Boolean, val set: (Boolean) -> Unit)

@Composable
fun rememberAlertSwitch(alerts: Alerts): AlertSwitch {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(alerts.allowed) }
    var asked by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = alerts.allowed
        asked = true
        if (granted) alerts.turn(true)
    }
    // The person may come back from Android's settings, where they allowed or blocked them.
    LifecycleResumeEffect(Unit) {
        allowed = alerts.allowed
        NewsService.sync(context)
        onPauseOrDispose {}
    }
    return AlertSwitch(refused = !allowed && (alerts.on || asked)) { on ->
        when {
            !on || allowed -> alerts.turn(on)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            else -> asked = true
        }
    }
}

/** Asks for Android's permission to notify, if that is still open, and then does [next] whatever the answer. */
@Composable
fun rememberNotifications(next: () -> Unit): () -> Unit {
    val alerts = Alerts.of(LocalContext.current)
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { next() }
    return { if (alerts.allowed || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) next() else ask.launch(Manifest.permission.POST_NOTIFICATIONS) }
}

/** The phone's notifications: on or off, what the lock screen shows, and what may hold them back. */
@Composable
fun AlertsPanel(alerts: Alerts) = Panel(tr("Notifications"), Icons.Outlined.Notifications, tr("News, approvals and replies, from your own server.")) {
    val switch = rememberAlertSwitch(alerts)
    SwitchRow(tr("Notify me on this phone"), tr("Also while the app is closed."), on = alerts.on, onSet = switch.set)
    Hint(ALERTS_COST)
    if (switch.refused) BlockedByAndroid()
    if (alerts.on) {
        Text(tr("On the lock screen, show"), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LockScreen.entries.forEach { FilterChip(selected = alerts.lockScreen == it, onClick = { alerts.show(it) }, label = { Text(it.label) }) }
        }
        SleepingPhone()
    }
}

/** Shown with something that needs notifications, while they are off: the switch for them and what it means. */
@Composable
fun NeedsAlerts(alerts: Alerts) {
    val switch = rememberAlertSwitch(alerts)
    if (switch.refused) return BlockedByAndroid()
    if (alerts.on) return
    SwitchRow(tr("Notify me on this phone"), tr("It needs notifications, which are off."), Icons.Outlined.NotificationsOff, on = false, onSet = switch.set)
    Hint(ALERTS_COST)
}

/** The way to Android's own switch for the app's notifications, which is off. */
@Composable
fun BlockedByAndroid() {
    val context = LocalContext.current
    PanelRow(tr("Blocked by Android"), tr("Allow notifications for this app in Android's settings."), Icons.Outlined.NotificationsOff, onClick = {
        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    })
}

/** Shown while Android saves battery on the app, which can delay news on a phone left lying: the way to the list where that is changed. */
@Composable
private fun SleepingPhone() {
    val context = LocalContext.current
    var saving by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        saving = !context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
        onPauseOrDispose {}
    }
    if (saving) PanelRow(tr("Late when the phone sleeps?"), tr("Set LocalAI to “Not optimised” in Android's battery list."), Icons.Outlined.BatteryAlert, onClick = {
        val _ = runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } // a few phones have no such list
    })
}
