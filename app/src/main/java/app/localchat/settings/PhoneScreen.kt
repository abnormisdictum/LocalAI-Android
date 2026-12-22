package app.localchat.settings

import android.app.KeyguardManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.localchat.core.Words
import app.localchat.core.tr
import app.localchat.ui.Choice
import app.localchat.ui.Hint
import app.localchat.ui.Section
import app.localchat.ui.Stack
import app.localchat.ui.SwitchRow
import app.localchat.ui.Tray

/** What is set for this phone alone: the lock, and the language of the app. */
@Composable
fun PhoneScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val lock = remember { AppLock.of(context) }
    val secure = context.getSystemService(KeyguardManager::class.java).isDeviceSecure
    Section(tr("This phone"), onBack) {
        Stack {
            Tray(tr("Lock")) {
                SwitchRow(tr("Lock the app"), if (secure) tr("Fingerprint, face or phone PIN") else tr("Set a screen lock in your phone's settings first."), Icons.Outlined.Lock, on = lock.on, free = secure || lock.on, onSet = lock::turn)
                if (lock.on) Choice(tr("Ask again after"), listOf(0L to tr("At once"), 60_000L to tr("1 minute"), 300_000L to tr("5 minutes"), 3_600_000L to tr("1 hour")), lock.after, lock::askAfter)
                SwitchRow(tr("Hide in recent apps"), tr("Also blocks screenshots"), Icons.Outlined.VisibilityOff, on = lock.hidden, onSet = lock::hide)
                Hint(tr("Talk and notifications still work. Notifications show no message text while the app is locked."))
            }
            Tray(tr("Language")) { Languages() }
        }
    }
}

/** The languages the app speaks, each in its own words; the phone's own one comes first. */
@Composable
private fun Languages() {
    val activity = LocalActivity.current ?: return
    val chosen = Words.chosen(activity)
    Column(Modifier.selectableGroup()) {
        (listOf("" to tr("Same as the phone")) + Words.LANGUAGES).forEach { (code, name) ->
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).selectable(code == chosen, role = Role.RadioButton) { Words.choose(activity, code, activity::recreate) }.heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RadioButton(code == chosen, onClick = null)
                Text(name)
            }
        }
    }
}
