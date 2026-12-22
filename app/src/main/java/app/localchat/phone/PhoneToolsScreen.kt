package app.localchat.phone

import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.localchat.browser.PhoneAsk
import app.localchat.browser.tool
import app.localchat.chat.AskFrame
import app.localchat.chat.Switches
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.files.what
import app.localchat.inbox.answer
import app.localchat.ui.ErrorBanner
import app.localchat.ui.Field
import app.localchat.ui.Hint
import app.localchat.ui.PanelRow
import app.localchat.ui.Section
import app.localchat.ui.Stack
import app.localchat.ui.SwitchRow
import app.localchat.ui.Tray
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/** What chats may ever do on this phone, and what they did lately. */
@Composable
fun PhoneToolsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val rules = remember { PhoneRules(context) }
    var allowed by remember { mutableStateOf(rules.allowed()) }
    var deeds by remember { mutableStateOf(rules.deeds()) }
    val again = LocalLifecycleOwner.current
    LaunchedEffect(again) { again.repeatOnLifecycle(Lifecycle.State.RESUMED) { allowed = rules.allowed() } } // Android's own settings may have taken a permission back
    Section(tr("Phone as a tool"), onBack) {
        Stack {
            Hint(tr("Off until you turn a switch on. Every action shows a card first, and nothing runs by itself."))
            Tray(tr("Allowed in every chat")) { Switches(rules, PhoneTool.entries, allowed) { tool, on -> rules.set(tool, on); allowed = rules.allowed() } }
            Hint(tr("To use them in a chat, open its tools and choose Phone."))
            Hint(tr("A chat that uses the phone runs from this phone, like browser chats, and is saved on your server. It stops when the app is closed."))
            Hint(tr("What a tool finds, such as a calendar entry, is sent to your server as part of the chat."))
            if (deeds.isNotEmpty()) Tray(tr("Done lately")) {
                deeds.forEach { PanelRow(it.what, listOf(it.chat, DateUtils.getRelativeDateTimeString(context, it.at, DateUtils.MINUTE_IN_MILLIS, DateUtils.WEEK_IN_MILLIS, 0).toString()).filter(String::isNotBlank).joinToString(" · ")) }
                TextButton(onClick = { rules.forget(); deeds = emptyList() }) { Text(tr("Clear this list")) }
            }
        }
    }
}

/** What one chat may ask the phone for: [on], out of what the person allows at all. */
@Composable
fun PhoneSwitches(rules: PhoneRules, on: Set<PhoneTool>, free: Boolean, onSet: (Set<PhoneTool>) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(tr("What this chat may ask your phone"), style = MaterialTheme.typography.titleSmall)
    Switches(rules, PhoneTool.entries, on, free) { tool, now ->
        if (now) rules.set(tool, true)
        onSet(if (now) on + tool else on - tool)
    }
    Hint(tr("Every action shows a card first. Nothing runs by itself, and each switch is off until you turn it on."))
    Hint(tr("While one is on, this chat runs from this phone: the server's own tools rest, and it stops when the app is closed."))
}

/** A switch for each of [tools]. Turning one on asks for Android's permission first, and it stays off without it. */
@Composable
private fun Switches(rules: PhoneRules, tools: List<PhoneTool>, on: Set<PhoneTool>, free: Boolean = true, onSet: (PhoneTool, Boolean) -> Unit) {
    var asked by rememberSaveable { mutableStateOf<PhoneTool?>(null) }
    var refused by remember { mutableStateOf<PhoneTool?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        asked?.let { if (rules.permitted(it)) onSet(it, true) else refused = it }
        asked = null
    }
    tools.forEach { tool ->
        SwitchRow(tool.label, if (refused == tool) tr("Android doesn't allow it. You can change that in the phone's settings for this app.") else tool.detail, icon(tool), on = tool in on, free = free) { now ->
            refused = null
            if (!now || rules.permitted(tool)) onSet(tool, now) else { asked = tool; permission.launch(arrayOf(*tool.permissions)) }
        }
    }
}

private fun icon(tool: PhoneTool) = when (tool) {
    PhoneTool.ALARMS -> Icons.Outlined.Alarm
    PhoneTool.CALENDAR -> Icons.Outlined.CalendarMonth
    PhoneTool.CONTACTS -> Icons.Outlined.Contacts
    PhoneTool.LOCATION -> Icons.Outlined.LocationOn
}

/** What the model wants done on the phone, which the person may change before saying yes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhoneAskCard(ask: PhoneAsk) = AskFrame(ask.action.title) {
    val action = ask.action
    val changes = remember(ask) { mutableStateMapOf<String, String>() }
    var changing by remember(ask) { mutableStateOf(false) }
    var wrong by remember(ask) { mutableStateOf<String?>(null) }
    if (!changing) Text(action.detail, style = MaterialTheme.typography.bodyMedium)
    else action.edits.forEach { (key, label) -> Field(changes[key] ?: action.args.text(key).replace('T', ' '), { changes[key] = it }, label, if (key in setOf("time", "seconds", "start", "end")) Icons.Outlined.Schedule else Icons.Outlined.Edit) }
    wrong?.let { ErrorBanner(it) }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
        OutlinedButton(onClick = { ask.answer.complete(null) }) { Text(tr("No")) }
        if (action.edits.isNotEmpty() && !changing) OutlinedButton(onClick = { changing = true }) { Text(tr("Change")) }
        Button(onClick = {
            try { ask.answer.complete(action.changed(changes)) } catch (bad: IllegalArgumentException) { wrong = bad.message }
        }) { Text(action.yes) }
    }
}
