package app.localchat.talk

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeveloperMode
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PanTool
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.localchat.agents.Agents
import app.localchat.agents.Choices
import app.localchat.chat.Thinking
import app.localchat.core.Errors
import app.localchat.core.models
import app.localchat.core.tr
import app.localchat.inbox.Alerts
import app.localchat.inbox.NeedsAlerts
import app.localchat.server.InstalledModel
import app.localchat.settings.AddressField
import app.localchat.ui.EffortChoice
import app.localchat.ui.Field
import app.localchat.ui.FormGroup
import app.localchat.ui.Hint
import app.localchat.ui.NumberField
import app.localchat.ui.OptionalSlider
import app.localchat.ui.Panel
import app.localchat.ui.PanelRow
import app.localchat.ui.SecretField
import app.localchat.ui.Section
import app.localchat.ui.SettingSlider
import app.localchat.ui.SwitchRow
import app.localchat.ui.TextEditor
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Talk assistant's own settings (mockup Q), apart from the app's: how it starts, its own server,
 * who answers, the prompt its threads start with, speech, interrupting, threads and, behind its own
 * switch, the advanced choices. Every change is saved at once, except the connection, which is saved
 * as a whole.
 */
@Composable
fun TalkSettingsScreen(prefs: TalkPrefs, onBack: () -> Unit) = Section(tr("Talk assistant"), onBack = onBack) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp).imePadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Hint(tr("Talk is separate from your chats: it keeps its own connection and settings, and its talks never mix with the chats in the app."))
        AssistantPanel(prefs)
        ConnectionPanel(prefs)
        // Lists come from the server set now: a new connection reads them afresh.
        key(prefs.settings.http) {
            WhoAnswersPanel(prefs)
            PromptPanel(prefs)
            SpeechPanel(prefs)
        }
        CallingPanel(prefs)
        InterruptPanel(prefs)
        ThreadsPanel(prefs)
        AdvancedPanel(prefs)
    }
}

/** Mockup C: the phone's assistant, always listening with its downsides above it, the wake phrase, and a first talk. */
@Composable
private fun AssistantPanel(prefs: TalkPrefs) {
    val context = LocalContext.current
    val talk = prefs.settings
    var isDefault by remember { mutableStateOf(AssistantService.isDefault(context)) }
    val assistantSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        isDefault = AssistantService.isDefault(context)
        WakeService.sync(context)
    }
    val askListening = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted[Manifest.permission.RECORD_AUDIO] == true) prefs.update { it.copy(alwaysListen = true) }.also { prefs.unpause(); WakeService.sync(context) }
    }
    Panel(tr("Phone assistant"), Icons.Outlined.PhoneAndroid, tr("Start a talk without opening the app.")) {
        PanelRow(
            tr("Make LocalAI your phone's assistant"),
            tr("Opens Android's setting. After that, hold the power button or swipe up from a bottom corner to talk."),
            Icons.Outlined.PhoneAndroid,
            trailing = { AssistChip(onClick = { assistantSettings.launch(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }, label = { Text(if (isDefault) tr("On") else tr("Not set")) }) },
        )
        HorizontalDivider()
        Downsides()
        SwitchRow(
            tr("Always listen for the wake phrase"),
            if (isDefault) tr("Start talking with your voice alone.") else tr("Make LocalAI your phone's assistant first."),
            Icons.Outlined.GraphicEq,
            on = talk.alwaysListen && isDefault,
            free = isDefault,
            onSet = { on ->
                    if (on) askListening.launch(listeningPermissions())
                    else prefs.update { it.copy(alwaysListen = false) }.also { WakeService.sync(context) }
                },
        )
        if (talk.alwaysListen && isDefault && prefs.pausedUntil > 0) PanelRow(tr("Paused until {}", WakeService.clock(prefs.pausedUntil)), tr("It then listens again by itself."), Icons.Outlined.Pause, trailing = {
            TextButton(onClick = { prefs.unpause(); WakeService.listenNow(context) }) { Text(tr("Listen now")) }
        })
        SwitchRow(
            tr("Answer on the lock screen"),
            if (talk.onLockScreen) tr("Anyone near the phone who says the phrase can talk to your server. Each such talk starts a new thread, and approvals still need the phone unlocked.")
            else tr("The phone must be unlocked before the wake phrase starts a talk."),
            Icons.Outlined.Lock,
            on = talk.onLockScreen,
            free = talk.alwaysListen && isDefault,
            onSet = { on -> prefs.update { it.copy(onLockScreen = on) } },
        )
        WakePhraseField(context, talk.wakePhrase) { phrase -> prefs.update { it.copy(wakePhrase = phrase) } }
        FilledTonalButton(onClick = { context.startActivity(TalkActivity.intent(context)) }) {
            Icon(Icons.Outlined.PlayArrow, null)
            Text(tr("Try a talk"), Modifier.padding(start = 8.dp))
        }
    }
}

/**
 * Talk's own server (Q1): filled in from the app's connection the first time, and from then on
 * independent of it. Saved as a whole with Save, as the app's connection is.
 */
@Composable
private fun ConnectionPanel(prefs: TalkPrefs) {
    val context = LocalContext.current
    val saved = prefs.settings
    var url by rememberSaveable { mutableStateOf(saved.serverUrl) }
    var away by rememberSaveable { mutableStateOf(saved.awayUrl) }
    val key = rememberTextFieldState(saved.apiKey)
    val headers = rememberTextFieldState(saved.headers)
    val edited = url != saved.serverUrl || away != saved.awayUrl || key.text.toString() != saved.apiKey || headers.text.toString() != saved.headers
    Panel(tr("Talk connection"), Icons.Outlined.Dns, tr("Talk uses only this server.")) {
        AddressField(url, { url = it }, tr("Server address"), "https://localai.example.com")
        AddressField(away, { away = it }, tr("Address when away (optional)"), "https://ai.example.com")
        SecretField(key, tr("API key (if your server needs one)"), Icons.Outlined.Key, singleLine = true)
        if (saved.advanced) {
            SecretField(headers, tr("Proxy headers, one \"Name: value\" per line"), Icons.Outlined.Shield, singleLine = false)
            Hint(tr("Sent with every request Talk makes, for a reverse proxy that checks a header. A header here replaces one of the same name, the API key's included."))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = {
                val app = app.localchat.settings.Settings(context).load()
                url = app.baseUrl
                away = app.away
                key.setTextAndPlaceCursorAtEnd(app.apiKey)
                headers.setTextAndPlaceCursorAtEnd(app.headers)
            }) {
                Icon(Icons.Outlined.ContentCopy, null, Modifier.size(18.dp))
                Text(tr("Copy from the app"), Modifier.padding(start = 8.dp))
            }
            if (edited && url.isNotBlank()) FilledTonalButton(onClick = {
                prefs.update { it.copy(serverUrl = url.trim(), awayUrl = away.trim(), apiKey = key.text.toString().trim(), headers = headers.text.toString().trim()) }
                WakeService.restart(context)
            }) { Text(tr("Save")) }
        }
        Hint(tr("Filled in from the app's connection the first time. After that, changing one never changes the other."))
    }
}

/** Who answers (mockup I): a saved agent or a model on Talk's server; the talk window can switch it too. */
@Composable
private fun WhoAnswersPanel(prefs: TalkPrefs) {
    val connection = prefs.settings.http
    val agents by produceState(emptyList<Target>()) { value = runCatching { Agents.list(connection).map { Target(it.model, it.id, it.name) } }.getOrDefault(emptyList()) }
    val models by produceState(emptyList<String>()) { value = runCatching { connection.models() }.getOrDefault(emptyList()) }
    val chosen = prefs.settings.target
    val listed = listOf(Target("") to tr("The server's first model")) + agents.map { it to tr("{} · agent", it.label) } + models.map { Target(it) to it }
    // An agent is kept by its id alone, so it is found in the list by that; one the server no longer lists still shows by name.
    val selected = listed.firstOrNull { (it, _) -> it.agentId == chosen.agentId && (chosen.isAgent || it.model == chosen.model) }?.first ?: chosen
    val options = if (listed.any { it.first == selected }) listed else listed + (chosen to chosen.label)
    Panel(tr("Who answers"), Icons.Outlined.SmartToy, tr("From the talk server's agents and models.")) {
        Pick(tr("Talk with"), Icons.Outlined.SmartToy, options, selected) { target -> prefs.update { it.answeredBy(target) } }
        Hint(tr("An agent brings its own instructions, tools, knowledge and memory. A model just answers. You can also switch while talking."))
    }
}

/**
 * The prompt every new talk thread starts with: Talk's instructions and model settings, set on the
 * thread once, when it starts. They never touch the app's chats, nor take anything from them.
 */
@Composable
private fun PromptPanel(prefs: TalkPrefs) {
    val talk = prefs.settings
    var editing by rememberSaveable { mutableStateOf(false) }
    val instructions = talk.instructions ?: TalkSettings.DEFAULT_INSTRUCTIONS
    Panel(tr("Talk prompt"), Icons.Outlined.EditNote, tr("Only for talk threads. Never shared with your chats.")) {
        PanelRow(tr("Talk instructions"), instructions.ifBlank { tr("None") }.lines().joinToString(" ").take(90), Icons.Outlined.EditNote, onClick = { editing = true })
        OptionalSlider(tr("Creativity"), tr("Lower is more focused, higher is more inventive."), talk.temperature, 0f..2f, 0.7) { value -> prefs.update { it.copy(temperature = value) } }
        OptionalSlider(tr("Focus (top-p)"), tr("Only the likeliest words that add up to this share are considered."), talk.topP, 0.01f..1f, 0.9) { value -> prefs.update { it.copy(topP = value) } }
        EffortChoice(talk.reasoningEffort) { effort -> prefs.update { it.copy(reasoningEffort = effort) } }
        NumberField(tr("Context size in tokens (empty for the model's)"), talk.contextSize.takeIf { it > 0 }) { size -> prefs.update { it.copy(contextSize = size ?: 0) } }
        Hint(tr("Set on each new talk thread when it starts. Changing a chat's settings in the app never touches these, and these never touch your chats."))
    }
    if (editing) TextEditor(
        tr("Talk instructions"),
        instructions,
        onDone = { text ->
            prefs.update { it.copy(instructions = text.takeUnless { it == TalkSettings.DEFAULT_INSTRUCTIONS }) }
            editing = false
        },
        onDismiss = { editing = false },
        about = tr("Every new talk thread starts with these. Keep the plain-speech part so replies read well aloud. They apply from the next new talk thread."),
    ) { setText -> TextButton(onClick = { setText(TalkSettings.DEFAULT_INSTRUCTIONS) }) { Text(tr("Reset")) } }
}

/** Where speech runs, reading aloud, the voice and its speed. */
@Composable
private fun SpeechPanel(prefs: TalkPrefs) {
    val talk = prefs.settings
    Panel(tr("Speech"), Icons.Outlined.RecordVoiceOver, tr("How you're heard and answered.")) {
        Choice(listOf(true to tr("On this phone"), false to tr("On the talk server")), talk.onPhone) { phone -> prefs.update { it.copy(onPhone = phone) } }
        Hint(
            if (talk.onPhone) tr("Your voice is turned into text, and replies into speech, right here. Only the words go to the server. The phone understands and speaks English only; for other languages, choose the talk server.")
            else tr("The server's speech models do it: often more accurate, but your recorded voice is sent to it."),
        )
        SwitchRow(
            tr("Read replies aloud"),
            if (talk.readAloud) tr("Each part of a reply is read aloud as soon as it is written.") else tr("Replies show as text only."),
            Icons.AutoMirrored.Outlined.VolumeUp,
            on = talk.readAloud,
            onSet = { on -> prefs.update { it.copy(readAloud = on) } },
        )
        SwitchRow(
            tr("Sound while thinking"),
            tr("A soft, low tick every few seconds, so you know it is working without looking. It stops when the reply is read."),
            Icons.Outlined.MusicNote,
            on = talk.thinkingSound,
            free = talk.readAloud,
            onSet = { on -> prefs.update { it.copy(thinkingSound = on) } },
        )
        if (talk.onPhone) {
            Pick(tr("Voice"), Icons.Outlined.RecordVoiceOver, TalkSettings.phoneVoices.withIndex().map { (index, name) -> index to name }, talk.phoneVoice) { voice -> prefs.update { it.copy(phoneVoice = voice) } }
        } else {
            Field(talk.serverVoice, { name -> prefs.update { it.copy(serverVoice = name) } }, tr("Voice name (empty for the model's own)"), Icons.Outlined.RecordVoiceOver)
        }
        Speed(prefs)
    }
}

/** Reading speed: the phone's voice always takes one; on the server only some voice models do (mockup J). */
@Composable
private fun Speed(prefs: TalkPrefs) {
    val talk = prefs.settings
    val server by produceState<InstalledModel?>(null, talk.onPhone, talk.serverTts) {
        value = if (talk.onPhone) null else runCatching { Speech.serverVoiceModel(talk) }.getOrNull()
    }
    val takes = talk.onPhone || server?.let(Speech::takesSpeed) == true
    Text(tr("Speed · %.1f×").format(talk.speed), style = MaterialTheme.typography.titleSmall, color = if (takes) Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant)
    SettingSlider(talk.speed, TalkSettings.SPEEDS, onChange = { speed -> prefs.update { it.copy(speed = (speed * 10).roundToInt() / 10f) } }, steps = 14, enabled = takes)
    if (!takes) Hint(server?.let { tr("The server's {} model “{}” can't change speed. Choose a kokoro or mlx-audio voice for this.", it.backend.ifBlank { "voice" }, it.id) } ?: tr("The server's voice model can't change speed."))
}

/** How an agent starts a talk: it rings, or speaks at once when it may, and whether what was set up in a talk comes back as one. */
@Composable
private fun CallingPanel(prefs: TalkPrefs) {
    val context = LocalContext.current
    val talk = prefs.settings
    Panel(tr("When an agent starts a talk"), Icons.Outlined.Campaign, if (talk.speakAtOnce) tr("Speak at once") else tr("Ring and wait for me")) {
        Choices(
            listOf(
                false to (tr("Ring and wait for me") to tr("A notification with a Talk button. Nothing is said aloud until you tap it.")),
                true to (tr("Speak at once") to tr("It starts reading by itself while you use the phone. While the phone is locked, in a call or on Do Not Disturb, it rings instead.")),
            ),
            talk.speakAtOnce,
        ) { atOnce -> prefs.update { it.copy(speakAtOnce = atOnce) } }
        if (talk.speakAtOnce && !AssistantService.isDefault(context)) Hint(tr("Android allows this only for the phone's assistant. Until you make LocalAI that, above, it rings."))
        if (talk.speakAtOnce && !talk.readAloud) Hint(tr("Replies aren't read aloud now, so it rings. Turn that on under Speech."))
        HorizontalDivider()
        SwitchRow(tr("Call back what I set up in a talk"), tr("“In ten minutes, tell me to check the oven” comes back as a talk, when Talk uses the app's server."), Icons.Outlined.Schedule, on = talk.callBack, onSet = { on -> prefs.update { it.copy(callBack = on) } })
        NeedsAlerts(Alerts.of(context))
        Hint(tr("You choose which automations may start a talk on each automation's page. Android's notification settings decide the sound."))
    }
}

/** How a reply being read is stopped (mockup I): talking over it, tapping, and the guards against other voices. */
@Composable
private fun InterruptPanel(prefs: TalkPrefs) {
    val context = LocalContext.current
    val talk = prefs.settings
    var enrolling by remember { mutableStateOf(false) }
    val askMicrophone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> enrolling = granted }
    Panel(tr("Interrupting"), Icons.Outlined.PanTool, tr("How you stop a reply that's being read.")) {
        SwitchRow(tr("Talk over the reply"), tr("Speaking stops it, and what you say is heard."), Icons.Outlined.GraphicEq, on = talk.talkOver, onSet = { on -> prefs.update { it.copy(talkOver = on) } })
        SwitchRow(
            tr("Ignore voices in the background"),
            tr("Only a voice clearly louder than the room's own noise counts. In a quiet room you can still talk from across it."),
            Icons.Outlined.Home,
            on = talk.ignoreBackground,
            free = talk.talkOver,
            onSet = { on -> prefs.update { it.copy(ignoreBackground = on) } },
        )
        SwitchRow(
            tr("Only my voice"),
            tr("Other people talking can't stop a reply. A short voice print is made once and kept on this phone only."),
            Icons.Outlined.RecordVoiceOver,
            on = talk.onlyMyVoice && VoicePrint.exists(context),
            free = talk.talkOver,
            onSet = { on ->
                    if (on) askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
                    else prefs.update { it.copy(onlyMyVoice = false) }.also { VoicePrint.forget(context) }
                },
        )
        SwitchRow(tr("Tap to interrupt"), tr("Tap anywhere on the talk window to stop a reply. Handy in loud places."), Icons.Outlined.TouchApp, on = talk.tapToInterrupt, onSet = { on -> prefs.update { it.copy(tapToInterrupt = on) } })
    }
    if (enrolling) VoicePrintSetup(onDone = { made ->
        enrolling = false
        if (made) prefs.update { it.copy(onlyMyVoice = true) }
    })
}

/** Mockup M: the person reads three sentences once, and their voice print is made from them. */
@Composable
private fun VoicePrintSetup(onDone: (Boolean) -> Unit) {
    val context = LocalContext.current
    var sentence by remember { mutableIntStateOf(0) }
    var failure by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        failure = null
        runCatching { VoicePrint.enroll(context) { sentence = it } }
            .onSuccess { onDone(true) }
            .onFailure { if (it is CancellationException) throw it else failure = Errors.plain(it) }
    }
    AlertDialog(
        onDismissRequest = { onDone(false) },
        title = { Text(tr("Teach it your voice")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(tr("Read each sentence in your normal voice. A short voice print is kept on this phone only; your recordings are thrown away."))
                LinearProgressIndicator(progress = { (sentence + 1f) / VoicePrint.SENTENCES.size }, modifier = Modifier.fillMaxWidth())
                Hint(tr("Sentence {} of {}", sentence + 1, VoicePrint.SENTENCES.size))
                Text("“${VoicePrint.SENTENCES[sentence]}”", style = MaterialTheme.typography.titleLarge)
                failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { if (failure != null) TextButton(onClick = { attempt++ }) { Text(tr("Try again")) } },
        dismissButton = { TextButton(onClick = { onDone(false) }) { Text(tr("Cancel")) } },
    )
}

/** Talk threads: how long a talk carries on in the last thread; the threads themselves are in the app's side panel. */
@Composable
private fun ThreadsPanel(prefs: TalkPrefs) {
    val talk = prefs.settings
    Panel(tr("Talk threads"), Icons.Outlined.Forum, tr("Kept on the talk server, in its “{}” project.", TalkThreads.PROJECT)) {
        PanelRow(tr("Continue the last thread"), tr("A talk started within this time of a thread's last message carries on in it."), Icons.Outlined.Schedule)
        Text(if (talk.continueMinutes == 0) tr("Always a new thread") else tr("Within · {} minutes", talk.continueMinutes), style = MaterialTheme.typography.titleSmall)
        SettingSlider(talk.continueMinutes.toFloat(), 0f..120f, onChange = { minutes -> prefs.update { it.copy(continueMinutes = (minutes / 5).roundToInt() * 5) } }, steps = 23)
        Hint(tr("Listed in the side panel under their own folding “Talk threads” heading, apart from your chats. A talk never continues one of your chats."))
    }
}

/** The warning above the always-listening switch: what it costs, in plain words. */
@Composable
private fun Downsides() = Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.tertiaryContainer) {
    Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Outlined.WarningAmber, null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(tr("Before you turn on always listening"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
            Text(
                tr("The microphone stays open in the background to hear your wake phrase. Listening happens on this phone, and nothing is sent until it hears the phrase. It does use more battery, and Android requires a notification while it is on: the app keeps it silent, without a dot on the icon, at the bottom of your notifications. It pauses while you are on a call or using another app's microphone."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        }
    }
}

/** The wake phrase; saved as typed, and listening restarts with it once typing stops. */
@Composable
private fun WakePhraseField(context: Context, saved: String, onSave: (String) -> Unit) {
    var phrase by rememberSaveable { mutableStateOf(saved) }
    val scores by produceState<Map<String, Float>?>(null) { value = withContext(Dispatchers.IO) { runCatching { WakePhrase.scores(VoiceModels.folder(context, Stage.WAKE).bytes("bpe.model")) }.getOrNull() } }
    val valid = remember(phrase, scores) { scores?.let { WakePhrase.pieces(phrase, it) != null } ?: true }
    LaunchedEffect(phrase) {
        if (phrase == saved || !valid) return@LaunchedEffect
        delay(1_500)
        onSave(phrase.trim())
        WakeService.restart(context)
    }
    Field(phrase, { phrase = it }, tr("Wake phrase"), Icons.Outlined.Mic)
    Hint(if (valid) tr("Two or three words you rarely say otherwise work best. English words only for now.") else tr("Use English words, with letters only."))
}

/**
 * Talk's own advanced switch (Q4), apart from the app's Developer mode: which server models do
 * speech, the models on this phone, tuning, thinking tags and error details. Every choice stays when
 * it is turned off.
 */
@Composable
private fun AdvancedPanel(prefs: TalkPrefs) {
    val context = LocalContext.current
    val talk = prefs.settings
    Panel(tr("Advanced"), Icons.Outlined.Code, tr("Kept on this phone only.")) {
        SwitchRow(
            tr("Advanced talk settings"),
            tr("Speech models, phone models, pause length, wake sensitivity, thinking tags, proxy headers and error details."),
            Icons.Outlined.DeveloperMode,
            on = talk.advanced,
            onSet = { on -> prefs.update { it.copy(advanced = on) } },
        )
        Hint(tr("Separate from the app's Developer mode. Your choices stay when you turn it off."))
        if (!talk.advanced) return@Panel
        val hears by produceState(emptyList<String>(), talk.connection) { value = runCatching { Speech.serverModels(talk.http, Speech.HEARS) }.getOrDefault(emptyList()) }
        val speaks by produceState(emptyList<String>(), talk.connection) { value = runCatching { Speech.serverModels(talk.http, Speech.SPEAKS) }.getOrDefault(emptyList()) }
        FormGroup(tr("On the talk server")) {
            Pick(tr("Speech to text"), Icons.Outlined.Dns, listOf("" to tr("First one the server has")) + hears.map { it to it }, talk.serverStt) { model -> prefs.update { it.copy(serverStt = model) } }
            Pick(tr("Voice model"), Icons.Outlined.Dns, listOf("" to tr("First one the server has")) + speaks.map { it to it }, talk.serverTts) { model -> prefs.update { it.copy(serverTts = model) } }
            Hint(tr("Lists only the speech and voice models installed on the server."))
        }
        FormGroup(tr("On this phone")) {
            Stage.entries.forEach { stage -> PhoneModel(prefs, context, stage) }
            Hint(tr("Only addresses on the talk server are accepted, never another site. Give one model file, or a .zip of a model's files like the built-in one's."))
        }
        FormGroup(tr("Tuning")) {
            Text(tr("Pause before sending · %.1f s").format(talk.pauseMs / 1000f), style = MaterialTheme.typography.titleSmall)
            SettingSlider(talk.pauseMs.toFloat(), 300f..2_000f, onChange = { ms -> prefs.update { it.copy(pauseMs = ms.toInt()) } }, steps = 16)
            Text(tr("Wake phrase sensitivity · {}", listOf(tr("Strict"), tr("Normal"), tr("Eager"))[(talk.sensitivity * 2.99f).toInt()]), style = MaterialTheme.typography.titleSmall)
            SettingSlider(talk.sensitivity, 0f..1f, onChange = { value -> prefs.update { it.copy(sensitivity = value) } }, onDone = { WakeService.restart(context) })
            Hint(tr("Eager hears the phrase more easily, and also by mistake more often."))
            SwitchRow(tr("Keep the conversation going"), tr("Listen again after each reply until you stop talking."), null, on = talk.keepGoing, onSet = { on -> prefs.update { it.copy(keepGoing = on) } })
        }
        FormGroup(tr("Thinking")) {
            Field(talk.thinkOpen, { tag -> prefs.update { it.copy(thinkOpen = tag) } }, tr("Thinking start tag, e.g. <think>"), Icons.Outlined.Code)
            Field(talk.thinkClose, { tag -> prefs.update { it.copy(thinkClose = tag) } }, tr("Thinking end tag, e.g. </think>"), Icons.Outlined.Code)
            Hint(tr("How replies mark the model's thinking, which is never shown or read aloud in a talk. Leave empty to detect {} automatically. Never sent to the server.", Thinking.known.joinToString { it.open }))
        }
    }
}

/** One on-phone model: built in, or fetched from an address on the talk server (checked against an optional SHA-256). */
@Composable
private fun PhoneModel(prefs: TalkPrefs, context: Context, stage: Stage) {
    val talk = prefs.settings
    val source = talk.sources[stage]
    var fromServer by rememberSaveable(stage) { mutableStateOf(source != null) }
    var path by rememberSaveable(stage) { mutableStateOf(source.orEmpty()) }
    var sha by rememberSaveable(stage) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(12.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stage.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(if (source != null) tr("From the server") else tr("Built in"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Choice(listOf(false to tr("Built in"), true to tr("From the server")), fromServer) { server ->
                fromServer = server
                if (!server && source != null) {
                    VoiceModels.reset(context, stage)
                    prefs.update { it.copy(sources = it.sources - stage) }
                    status = null
                    if (stage == Stage.WAKE) WakeService.restart(context)
                }
            }
            if (fromServer) {
                Field(path, { path = it }, tr("Address on the server, e.g. /models/voice.zip"), Icons.Outlined.Dns)
                Field(sha, { sha = it }, tr("SHA-256 (optional, checked after download)"), Icons.Outlined.Fingerprint)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilledTonalButton(enabled = !busy && path.isNotBlank(), onClick = {
                        busy = true
                        status = null
                        scope.launch {
                            status = runCatching { VoiceModels.fetch(context, talk.http, stage, path.trim(), sha) }
                                .onSuccess {
                                    prefs.update { it.copy(sources = it.sources + (stage to path.trim())) }
                                    if (stage == Stage.WAKE) WakeService.restart(context)
                                }
                                .fold({ tr("Downloaded and checked · %.1f MB").format(it / 1e6) }, { Errors.describe(it, true) })
                            busy = false
                        }
                    }) {
                        Icon(Icons.Outlined.CloudDownload, null)
                        Text(tr("Get"), Modifier.padding(start = 8.dp))
                    }
                    if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                }
                status?.let { Hint(it) }
            }
        }
    }
}

/** Segmented buttons to pick one of [options] (value to label). */
@Composable
private fun <T> Choice(options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) = SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
    options.forEachIndexed { index, (value, label) ->
        SegmentedButton(selected == value, onClick = { onPick(value) }, shape = SegmentedButtonDefaults.itemShape(index, options.size)) { Text(label, maxLines = 1) }
    }
}

/** A row showing the chosen one of [options] (value to label); tapping lists them all. */
@Composable
private fun <T> Pick(title: String, icon: ImageVector, options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    PanelRow(title, options.firstOrNull { it.first == selected }?.second ?: selected.toString(), icon, onClick = { open = true })
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        options.forEach { (value, label) ->
            DropdownMenuItem(
                text = { Text(label) },
                leadingIcon = { if (value == selected) Icon(Icons.Filled.Check, null) },
                onClick = { onPick(value); open = false },
            )
        }
    }
}

/** The microphone, and on Android 13 and later the right to show the listening notification. */
private fun listeningPermissions() =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
    else arrayOf(Manifest.permission.RECORD_AUDIO)
