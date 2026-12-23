package app.localchat.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.runtime.Composable
import app.localchat.Session
import app.localchat.core.tr
import app.localchat.ui.Hint
import app.localchat.ui.Section
import app.localchat.ui.Stack
import app.localchat.ui.SwitchRow
import app.localchat.ui.Tray

/** How the in-chat browser works, for every chat that uses it. */
@Composable
fun BrowserScreen(session: Session, onBack: () -> Unit) = Section(tr("Browser"), onBack) {
    Stack {
        Tray(tr("How it works")) {
            SwitchRow(tr("Quick steps"), tr("Think less while browsing"), Icons.Outlined.Bolt, on = session.quickSteps, onSet = session::saveQuickSteps)
        }
        Hint(tr("Turn quick steps off if the assistant clicks the wrong things. A chat that sets how much to think keeps its own setting."))
    }
}
