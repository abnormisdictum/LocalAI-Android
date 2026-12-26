package app.localchat.automations

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.localchat.core.Http
import app.localchat.core.tr
import app.localchat.inbox.Alerts
import app.localchat.inbox.NeedsAlerts
import app.localchat.talk.TalkStore
import app.localchat.ui.SwitchRow

/** Which automations of one [server] may start a talk on this phone, by their ids. */
class Callers(private val store: TalkStore, private val server: String) {
    private var ids by mutableStateOf(store.callers(server))

    operator fun contains(id: String) = id in ids

    fun set(id: String, may: Boolean) {
        if (may == id in this) return
        store.saveCaller(server, id, may)
        ids = store.callers(server)
    }
}

@Composable
fun rememberCallers(http: Http): Callers {
    val context = LocalContext.current
    return remember(http) { Callers(TalkStore.of(context), TalkStore.server(http.config)) }
}

/** Lets an automation start a talk with its answer; with the switch for notifications under it while those are off. */
@Composable
fun TalkSwitch(on: Boolean, onSet: (Boolean) -> Unit) {
    SwitchRow(tr("Start a talk"), tr("This phone rings once, reads the answer aloud and listens for yours."), Icons.Outlined.RecordVoiceOver, on = on, onSet = onSet)
    if (on) NeedsAlerts(Alerts.of(LocalContext.current))
}
