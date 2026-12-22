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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Check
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
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.localchat.agents.Agents
import app.localchat.chat.Thinking
import app.localchat.core.Errors
import app.localchat.core.models
import app.localchat.server.InstalledModel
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
fun TalkSettingsScreen(prefs: TalkPrefs, onBack: () -> Unit) = Section("Talk assistant", onBack = onBack) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp).imePadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Hint("Talk is separate from your chats: it keeps its own connection and settings, and its talks never mix with the chats in the app.")
        AssistantPanel(prefs)
        ConnectionPanel(prefs)
        // Lists come from the server set now: a new connection reads them afresh.
        key(prefs.settings.http) {
            WhoAnswersPanel(prefs)
            PromptPanel(prefs)
            SpeechPanel(prefs)
        }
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
    Panel("Phone assistant", Icons.Outlined.PhoneAndroid, "Start a talk without opening the app.") {
        PanelRow(
            "Make LocalAI your phone's assistant",
            "Opens Android's setting. After that, hold the power button or swipe up from a bottom corner to talk.",
            Icons.Outlined.PhoneAndroid,
            trailing = { AssistChip(onClick = { assistantSettings.launch(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }, label = { Text(if (isDefault) "On" else "Not set") }) },
        )
        HorizontalDivider()
        Downsides()
        SwitchRow(
            "Always listen for the wake phrase",
            if (isDefault) "Start talking with your voice alone." else "Make LocalAI your phone's assistant first.",
            Icons.Outlined.GraphicEq,
            on = talk.alwaysListen && isDefault,
            free = isDefault,
            onSet = { on ->
                    if (on) askListening.launch(listeningPermissions())
                    else prefs.update { it.copy(alwaysListen = false) }.also { WakeService.sync(context) }
                },
        )
        if (talk.alwaysListen && isDefault && prefs.pausedUntil > 0) PanelRow("Paused until ${WakeService.clock(prefs.pausedUntil)}", "It then listens again by itself.", Icons.Outlined.Pause, trailing = {
            TextButton(onClick = { prefs.unpause(); WakeService.listenNow(context) }) { Text("Listen now") }
        })
        SwitchRow(
            "Answer on the lock screen",
            if (talk.onLockScreen) "Anyone near the phone who says the phrase can talk to your server. Each such talk starts a new thread, and approvals still need the phone unlocked."
            else "The phone must be unlocked before the wake phrase starts a talk.",
            Icons.Outlined.Lock,
            on = talk.onLockScreen,
            free = talk.alwaysListen && isDefault,
            onSet = { on -> prefs.update { it.copy(onLockScreen = on) } },
        )
        WakePhraseField(context, talk.wakePhrase) { phrase -> prefs.update { it.copy(wakePhrase = phrase) } }
        FilledTonalButton(onClick = { context.startActivity(TalkActivity.intent(context)) }) {
            Icon(Icons.Outlined.PlayArrow, null)
            Text("Try a talk", Modifier.padding(start = 8.dp))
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
    val key = rememberTextFieldState(saved.apiKey)
    val headers = rememberTextFieldState(saved.headers)
    val edited = url != saved.serverUrl || key.text.toString() != saved.apiKey || headers.text.toString() != saved.headers
    Panel("Talk connection", Icons.Outlined.Dns, "Talk uses only this server.") {
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text("Server address") },
            placeholder = { Text("https://localai.example.com") },
            leadingIcon = { Icon(Icons.Outlined.Dns, null) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        SecretField(key, "API key (if your server needs one)", Icons.Outlined.Key, singleLine = true)
        if (saved.advanced) {
            SecretField(headers, "Proxy headers, one \"Name: value\" per line", Icons.Outlined.Shield, singleLine = false)
            Hint("Sent with every request Talk makes, for a reverse proxy that checks a header. A header here replaces one of the same name, the API key's included.")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = {
                val app = app.localchat.settings.Settings(context).load()
                url = app.baseUrl
                key.setTextAndPlaceCursorAtEnd(app.apiKey)
                headers.setTextAndPlaceCursorAtEnd(app.headers)
            }) {
                Icon(Icons.Outlined.ContentCopy, null, Modifier.size(18.dp))
                Text("Copy from the app", Modifier.padding(start = 8.dp))
            }
            if (edited && url.isNotBlank()) FilledTonalButton(onClick = {
                prefs.update { it.copy(serverUrl = url.trim(), apiKey = key.text.toString().trim(), headers = headers.text.toString().trim()) }
                WakeService.restart(context)
            }) { Text("Save") }
        }
        Hint("Filled in from the app's connection the first time. After that, changing one never changes the other.")
    }
}

/** Who answers (mockup I): a saved agent or a model on Talk's server; the talk window can switch it too. */
@Composable
private fun WhoAnswersPanel(prefs: TalkPrefs) {
    val connection = prefs.settings.http
    val agents by produceState(emptyList<Target>()) { value = runCatching { Agents.list(connection).map { Target(it.model, it.id, it.name) } }.getOrDefault(emptyList()) }
    val models by produceState(emptyList<String>()) { value = runCatching { connection.models() }.getOrDefault(emptyList()) }
    val chosen = prefs.settings.target
    val listed = listOf(Target("") to "The server's first model") + agents.map { it to "${it.label} · agent" } + models.map { Target(it) to it }
    // An agent is kept by its id alone, so it is found in the list by that; one the server no longer lists still shows by name.
    val selected = listed.firstOrNull { (it, _) -> it.agentId == chosen.agentId && (chosen.isAgent || it.model == chosen.model) }?.first ?: chosen
    val options = if (listed.any { it.first == selected }) listed else listed + (chosen to chosen.label)
    Panel("Who answers", Icons.Outlined.SmartToy, "From the talk server's agents and models.") {
        Pick("Talk with", Icons.Outlined.SmartToy, options, selected) { target -> prefs.update { it.answeredBy(target) } }
        Hint("An agent brings its own instructions, tools, knowledge and memory. A model just answers. You can also switch while talking.")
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
    Panel("Talk prompt", Icons.Outlined.EditNote, "Only for talk threads. Never shared with your chats.") {
        PanelRow("Talk instructions", instructions.ifBlank { "None" }.lines().joinToString(" ").take(90), Icons.Outlined.EditNote, onClick = { editing = true })
        OptionalSlider("Creativity", "Lower is more focused, higher is more inventive.", talk.temperature, 0f..2f, 0.7) { value -> prefs.update { it.copy(temperature = value) } }
        OptionalSlider("Focus (top-p)", "Only the likeliest words that add up to this share are considered.", talk.topP, 0.01f..1f, 0.9) { value -> prefs.update { it.copy(topP = value) } }
        EffortChoice(talk.reasoningEffort) { effort -> prefs.update { it.copy(reasoningEffort = effort) } }
        NumberField("Context size in tokens (empty for the model's)", talk.contextSize.takeIf { it > 0 }) { size -> prefs.update { it.copy(contextSize = size ?: 0) } }
        Hint("Set on each new talk thread when it starts. Changing a chat's settings in the app never touches these, and these never touch your chats.")
    }
    if (editing) TextEditor(
        "Talk instructions",
        instructions,
        onDone = { text ->
            prefs.update { it.copy(instructions = text.takeUnless { it == TalkSettings.DEFAULT_INSTRUCTIONS }) }
            editing = false
        },
        onDismiss = { editing = false },
        about = "Every new talk thread starts with these. Keep the plain-speech part so replies read well aloud. They apply from the next new talk thread.",
    ) { setText -> TextButton(onClick = { setText(TalkSettings.DEFAULT_INSTRUCTIONS) }) { Text("Reset") } }
}

/** Where speech runs, reading aloud, the voice and its speed. */
@Composable
private fun SpeechPanel(prefs: TalkPrefs) {
    val talk = prefs.settings
    Panel("Speech", Icons.Outlined.RecordVoiceOver, "How you're heard and answered.") {
        Choice(listOf(true to "On this phone", false to "On the talk server"), talk.onPhone) { phone -> prefs.update { it.copy(onPhone = phone) } }
        Hint(
            if (talk.onPhone) "Your voice is turned into text, and replies into speech, right here. Only the words go to the server. The phone understands and speaks English only; for other languages, choose the talk server."
            else "The server's speech models do it: often more accurate, but your recorded voice is sent to it.",
        )
        SwitchRow(
            "Read replies aloud",
            if (talk.readAloud) "Each part of a reply is read aloud as soon as it is written." else "Replies show as text only.",
            Icons.AutoMirrored.Outlined.VolumeUp,
            on = talk.readAloud,
            onSet = { on -> prefs.update { it.copy(readAloud = on) } },
        )
        SwitchRow(
            "Sound while thinking",
            "A soft, low tick every few seconds, so you know it is working without looking. It stops when the reply is read.",
            Icons.Outlined.MusicNote,
            on = talk.thinkingSound,
            free = talk.readAloud,
            onSet = { on -> prefs.update { it.copy(thinkingSound = on) } },
        )
        if (talk.onPhone) {
            Pick("Voice", Icons.Outlined.RecordVoiceOver, TalkSettings.phoneVoices.withIndex().map { (index, name) -> index to name }, talk.phoneVoice) { voice -> prefs.update { it.copy(phoneVoice = voice) } }
        } else {
            Field(talk.serverVoice, { name -> prefs.update { it.copy(serverVoice = name) } }, "Voice name (empty for the model's own)", Icons.Outlined.RecordVoiceOver)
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
    Text("Speed · %.1f×".format(talk.speed), style = MaterialTheme.typography.titleSmall, color = if (takes) Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant)
    SettingSlider(talk.speed, TalkSettings.SPEEDS, onChange = { speed -> prefs.update { it.copy(speed = (speed * 10).roundToInt() / 10f) } }, steps = 14, enabled = takes)
    if (!takes) Hint(server?.let { "The server's ${it.backend.ifBlank { "voice" }} model “${it.id}” can't change speed. Choose a kokoro or mlx-audio voice for this." } ?: "The server's voice model can't change speed.")
}

/** How a reply being read is stopped (mockup I): talking over it, tapping, and the guards against other voices. */
@Composable
private fun InterruptPanel(prefs: TalkPrefs) {
    val context = LocalContext.current
    val talk = prefs.settings
    var enrolling by remember { mutableStateOf(false) }
    val askMicrophone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> enrolling = granted }
    Panel("Interrupting", Icons.Outlined.PanTool, "How you stop a reply that's being read.") {
        SwitchRow("Talk over the reply", "Speaking stops it, and what you say is heard.", Icons.Outlined.GraphicEq, on = talk.talkOver, onSet = { on -> prefs.update { it.copy(talkOver = on) } })
        SwitchRow(
            "Ignore voices in the background",
            "Only a voice clearly louder than the room's own noise counts. In a quiet room you can still talk from across it.",
            Icons.Outlined.Home,
            on = talk.ignoreBackground,
            free = talk.talkOver,
            onSet = { on -> prefs.update { it.copy(ignoreBackground = on) } },
        )
        SwitchRow(
            "Only my voice",
            "Other people talking can't stop a reply. A short voice print is made once and kept on this phone only.",
            Icons.Outlined.RecordVoiceOver,
            on = talk.onlyMyVoice && VoicePrint.exists(context),
            free = talk.talkOver,
            onSet = { on ->
                    if (on) askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
                    else prefs.update { it.copy(onlyMyVoice = false) }.also { VoicePrint.forget(context) }
                },
        )
        SwitchRow("Tap to interrupt", "Tap anywhere on the talk window to stop a reply. Handy in loud places.", Icons.Outlined.TouchApp, on = talk.tapToInterrupt, onSet = { on -> prefs.update { it.copy(tapToInterrupt = on) } })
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
        title = { Text("Teach it your voice") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Read each sentence in your normal voice. A short voice print is kept on this phone only; your recordings are thrown away.")
                LinearProgressIndicator(progress = { (sentence + 1f) / VoicePrint.SENTENCES.size }, modifier = Modifier.fillMaxWidth())
                Hint("Sentence ${sentence + 1} of ${VoicePrint.SENTENCES.size}")
                Text("“${VoicePrint.SENTENCES[sentence]}”", style = MaterialTheme.typography.titleLarge)
                failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { if (failure != null) TextButton(onClick = { attempt++ }) { Text("Try again") } },
        dismissButton = { TextButton(onClick = { onDone(false) }) { Text("Cancel") } },
    )
}

/** Talk threads: how long a talk carries on in the last thread; the threads themselves are in the app's side panel. */
@Composable
private fun ThreadsPanel(prefs: TalkPrefs) {
    val talk = prefs.settings
    Panel("Talk threads", Icons.Outlined.Forum, "Kept on the talk server, in its “${TalkThreads.PROJECT}” project.") {
        PanelRow("Continue the last thread", "A talk started within this time of a thread's last message carries on in it.", Icons.Outlined.Schedule)
        Text(if (talk.continueMinutes == 0) "Always a new thread" else "Within · ${talk.continueMinutes} minutes", style = MaterialTheme.typography.titleSmall)
        SettingSlider(talk.continueMinutes.toFloat(), 0f..120f, onChange = { minutes -> prefs.update { it.copy(continueMinutes = (minutes / 5).roundToInt() * 5) } }, steps = 23)
        Hint("Listed in the side panel under their own folding “Talk threads” heading, apart from your chats. A talk never continues one of your chats.")
    }
}

/** The warning above the always-listening switch: what it costs, in plain words. */
@Composable
private fun Downsides() = Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.tertiaryContainer) {
    Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Outlined.WarningAmber, null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Before you turn on always listening", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
            Text(
                "The microphone stays open in the background to hear your wake phrase. Listening happens on this phone, and nothing is sent " +
                    "until it hears the phrase. It does use more battery, and Android requires a notification while it is on: the app keeps it " +
                    "silent, without a dot on the icon, at the bottom of your notifications. It pauses while you are on a call or using another " +
                    "app's microphone.",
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
    Field(phrase, { phrase = it }, "Wake phrase", Icons.Outlined.Mic)
    Hint(if (valid) "Two or three words you rarely say otherwise work best. English words only for now." else "Use English words, with letters only.")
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
    Panel("Advanced", Icons.Outlined.Code, "Kept on this phone only.") {
        SwitchRow(
            "Advanced talk settings",
            "Speech models, phone models, pause length, wake sensitivity, thinking tags, proxy headers and error details.",
            Icons.Outlined.DeveloperMode,
            on = talk.advanced,
            onSet = { on -> prefs.update { it.copy(advanced = on) } },
        )
        Hint("Separate from the app's Developer mode. Your choices stay when you turn it off.")
        if (!talk.advanced) return@Panel
        val hears by produceState(emptyList<String>(), talk.connection) { value = runCatching { Speech.serverModels(talk.http, Speech.HEARS) }.getOrDefault(emptyList()) }
        val speaks by produceState(emptyList<String>(), talk.connection) { value = runCatching { Speech.serverModels(talk.http, Speech.SPEAKS) }.getOrDefault(emptyList()) }
        FormGroup("On the talk server") {
            Pick("Speech to text", Icons.Outlined.Dns, listOf("" to "First one the server has") + hears.map { it to it }, talk.serverStt) { model -> prefs.update { it.copy(serverStt = model) } }
            Pick("Voice model", Icons.Outlined.Dns, listOf("" to "First one the server has") + speaks.map { it to it }, talk.serverTts) { model -> prefs.update { it.copy(serverTts = model) } }
            Hint("Lists only the speech and voice models installed on the server.")
        }
        FormGroup("On this phone") {
            Stage.entries.forEach { stage -> PhoneModel(prefs, context, stage) }
            Hint("Only addresses on the talk server are accepted, never another site. Give one model file, or a .zip of a model's files like the built-in one's.")
        }
        FormGroup("Tuning") {
            Text("Pause before sending · %.1f s".format(talk.pauseMs / 1000f), style = MaterialTheme.typography.titleSmall)
            SettingSlider(talk.pauseMs.toFloat(), 300f..2_000f, onChange = { ms -> prefs.update { it.copy(pauseMs = ms.toInt()) } }, steps = 16)
            Text("Wake phrase sensitivity · ${listOf("Strict", "Normal", "Eager")[(talk.sensitivity * 2.99f).toInt()]}", style = MaterialTheme.typography.titleSmall)
            SettingSlider(talk.sensitivity, 0f..1f, onChange = { value -> prefs.update { it.copy(sensitivity = value) } }, onDone = { WakeService.restart(context) })
            Hint("Eager hears the phrase more easily, and also by mistake more often.")
            SwitchRow("Keep the conversation going", "Listen again after each reply until you stop talking.", null, on = talk.keepGoing, onSet = { on -> prefs.update { it.copy(keepGoing = on) } })
        }
        FormGroup("Thinking") {
            Field(talk.thinkOpen, { tag -> prefs.update { it.copy(thinkOpen = tag) } }, "Thinking start tag, e.g. <think>", Icons.Outlined.Code)
            Field(talk.thinkClose, { tag -> prefs.update { it.copy(thinkClose = tag) } }, "Thinking end tag, e.g. </think>", Icons.Outlined.Code)
            Hint("How replies mark the model's thinking, which is never shown or read aloud in a talk. Leave empty to detect " + Thinking.known.joinToString { it.open } + " automatically. Never sent to the server.")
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
                Text(if (source != null) "From the server" else "Built in", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Choice(listOf(false to "Built in", true to "From the server"), fromServer) { server ->
                fromServer = server
                if (!server && source != null) {
                    VoiceModels.reset(context, stage)
                    prefs.update { it.copy(sources = it.sources - stage) }
                    status = null
                    if (stage == Stage.WAKE) WakeService.restart(context)
                }
            }
            if (fromServer) {
                Field(path, { path = it }, "Address on the server, e.g. /models/voice.zip", Icons.Outlined.Dns)
                Field(sha, { sha = it }, "SHA-256 (optional, checked after download)", Icons.Outlined.Fingerprint)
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
                                .fold({ "Downloaded and checked · %.1f MB".format(it / 1e6) }, { Errors.describe(it, true) })
                            busy = false
                        }
                    }) {
                        Icon(Icons.Outlined.CloudDownload, null)
                        Text("Get", Modifier.padding(start = 8.dp))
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
