package app.localchat.settings

import android.app.KeyguardManager
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.localchat.ui.Choice
import app.localchat.ui.Hint
import app.localchat.ui.Section
import app.localchat.ui.Stack
import app.localchat.ui.SwitchRow
import app.localchat.ui.Tray

/** What is set for this phone alone: the lock. */
@Composable
fun PhoneScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val lock = remember { AppLock.of(context) }
    val secure = context.getSystemService(KeyguardManager::class.java).isDeviceSecure
    Section("This phone", onBack) {
        Stack {
            Tray("Lock") {
                SwitchRow("Lock the app", if (secure) "Fingerprint, face or phone PIN" else "Set a screen lock in your phone's settings first.", Icons.Outlined.Lock, on = lock.on, free = secure || lock.on, onSet = lock::turn)
                if (lock.on) Choice("Ask again after", listOf(0L to "At once", 60_000L to "1 minute", 300_000L to "5 minutes", 3_600_000L to "1 hour"), lock.after, lock::askAfter)
                SwitchRow("Hide in recent apps", "Also blocks screenshots", Icons.Outlined.VisibilityOff, on = lock.hidden, onSet = lock::hide)
                Hint("Talk and notifications still work. Notifications show no message text while the app is locked.")
            }
        }
    }
}
