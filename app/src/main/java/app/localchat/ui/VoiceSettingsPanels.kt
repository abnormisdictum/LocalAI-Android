package app.localchat.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PanTool
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import app.localchat.Agents
import app.localchat.AppViewModel
import app.localchat.Errors
import app.localchat.InstalledModel
import app.localchat.voice.AssistantService
import app.localchat.voice.Speech
import app.localchat.voice.Stage
import app.localchat.voice.Target
import app.localchat.voice.VoiceModels
import app.localchat.voice.VoicePrint
import app.localchat.voice.VoiceSettings
import app.localchat.voice.WakePhrase
import app.localchat.voice.WakeService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Mockup C: the phone's assistant, where speech runs, the voice, and always listening with its downsides above it. */
@Composable
fun VoicePanel(vm: AppViewModel) {
    val context = LocalContext.current
    val voice = vm.session.voice
    val save = { next: VoiceSettings -> vm.session.saveVoice(next) }
    var isDefault by remember { mutableStateOf(AssistantService.isDefault(context)) }
    val assistantSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        isDefault = AssistantService.isDefault(context)
        WakeService.sync(context)
    }
    val askListening = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted[Manifest.permission.RECORD_AUDIO] == true) save(vm.session.voice.copy(alwaysListen = true)).also { WakeService.sync(context) }
    }
    Panel("Voice assistant", Icons.Outlined.Mic, "Talk to LocalAI without opening the app.") {
        PanelRow(
            "Make LocalAI your phone's assistant",
            "Opens Android's setting. After that, hold the power button or swipe up from a bottom corner to talk.",
            Icons.Outlined.PhoneAndroid,
            trailing = { AssistChip(onClick = { assistantSettings.launch(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }, label = { Text(if (isDefault) "On" else "Not set") }) },
        )
        TalkWith(vm)
        TalkInstructions(vm)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Speech runs", style = MaterialTheme.typography.titleSmall)
            Choice(listOf(true to "On this phone", false to "On your server"), voice.onPhone) { save(voice.copy(onPhone = it)) }
            Hint(
                if (voice.onPhone) "Your voice is turned into text, and replies into speech, right here. Only the words go to your server."
                else "Your server's speech models do it: often more accurate, but your recorded voice is sent to it.",
            )
        }
        PanelRow("Read replies aloud", if (voice.readAloud) "Each reply is read aloud once it is written." else "Replies show as text only.", Icons.AutoMirrored.Outlined.VolumeUp, trailing = { Switch(voice.readAloud, onCheckedChange = { save(voice.copy(readAloud = it)) }) })
        if (voice.onPhone) {
            Pick("Voice", Icons.Outlined.RecordVoiceOver, VoiceSettings.phoneVoices.withIndex().map { (index, name) -> index to name }, voice.phoneVoice) { save(voice.copy(phoneVoice = it)) }
        } else {
            Field(voice.serverVoice, { save(vm.session.voice.copy(serverVoice = it)) }, "Voice name (empty for the model's own)", Icons.Outlined.RecordVoiceOver)
        }
        Speed(vm)
        HorizontalDivider()
        Downsides()
        PanelRow(
            "Always listen for the wake phrase",
            if (isDefault) "Start talking with your voice alone." else "Make LocalAI your phone's assistant first.",
            Icons.Outlined.GraphicEq,
            trailing = {
                Switch(voice.alwaysListen && isDefault, enabled = isDefault, onCheckedChange = { on ->
                    if (on) askListening.launch(listeningPermissions())
                    else save(voice.copy(alwaysListen = false)).also { WakeService.sync(context) }
                })
            },
        )
        WakePhraseField(context, voice.wakePhrase) { save(vm.session.voice.copy(wakePhrase = it)) }
    }
}

/** Who answers a talk (mockup I): a saved agent or a model; the talk window can switch it too. */
@Composable
private fun TalkWith(vm: AppViewModel) {
    val voice = vm.session.voice
    val agents by produceState(emptyList<Target>()) { value = runCatching { Agents.list(vm.session.config).map { Target(it.model, it.id, it.name) } }.getOrDefault(emptyList()) }
    val options = listOf(Target("") to "Same as your chats") + agents.map { it to "${it.label} · agent" } + vm.session.models.map { Target(it) to it }
    Pick("Talk with", Icons.Outlined.SmartToy, options, Target(voice.talkModel, voice.talkAgent, voice.talkAgentName)) { target ->
        vm.session.saveVoice(vm.session.voice.copy(talkModel = if (target.isAgent) "" else target.model, talkAgent = target.agentId, talkAgentName = target.agentName))
    }
    Hint("An agent brings its own instructions, tools, knowledge and memory. A model just answers. You can also switch while talking.")
}

/** Ground rules every new talk chat starts with (mockups N and O): one text, the default until the person changes it. */
@Composable
private fun TalkInstructions(vm: AppViewModel) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val voice = vm.session.voice
    PanelRow("Talk instructions", voice.instructions.ifBlank { "None" }.lines().joinToString(" ").take(90), Icons.Outlined.EditNote, onClick = { editing = true })
    Hint("Sent once, when a new talk chat is made. Chats you continue from the app keep their own settings.")
    if (editing) TextEditor(
        "Talk instructions",
        voice.instructions,
        onDone = { text ->
            vm.session.saveVoice(vm.session.voice.copy(talkInstructions = text.takeUnless { it == VoiceSettings.DEFAULT_INSTRUCTIONS }))
            editing = false
        },
        onDismiss = { editing = false },
        about = "Every new talk chat starts with these. Keep the plain-speech part so replies read well aloud. They apply from the next new talk chat.",
    ) { setText -> TextButton(onClick = { setText(VoiceSettings.DEFAULT_INSTRUCTIONS) }) { Text("Reset") } }
}

/** Reading speed: the phone's voice always takes one; on the server only some voice models do (mockup J). */
@Composable
private fun Speed(vm: AppViewModel) {
    val voice = vm.session.voice
    val server by produceState<InstalledModel?>(null, voice.onPhone, voice.serverTts) {
        value = if (voice.onPhone) null else runCatching { Speech.serverVoiceModel(vm.session.config, voice) }.getOrNull()
    }
    val takes = voice.onPhone || server?.let(Speech::takesSpeed) == true
    Text("Speed · %.1f×".format(voice.speed), style = MaterialTheme.typography.titleSmall, color = if (takes) Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant)
    SettingSlider(voice.speed, VoiceSettings.SPEEDS, onChange = { vm.session.saveVoice(vm.session.voice.copy(speed = (it * 10).roundToInt() / 10f)) }, steps = 14, enabled = takes)
    if (!takes) Hint(server?.let { "Your server's ${it.backend.ifBlank { "voice" }} model “${it.id}” can't change speed. Choose a kokoro or mlx-audio voice for this." } ?: "Your server's voice model can't change speed.")
}

/** How a reply being read is stopped (mockup I): talking over it, tapping, and the guards against other voices. */
@Composable
fun InterruptPanel(vm: AppViewModel) {
    val context = LocalContext.current
    val voice = vm.session.voice
    val save = { next: VoiceSettings -> vm.session.saveVoice(next) }
    var enrolling by remember { mutableStateOf(false) }
    val askMicrophone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> enrolling = granted }
    Panel("Interrupting", Icons.Outlined.PanTool, "How you stop a reply that's being read.") {
        PanelRow("Talk over the reply", "Speaking stops it, and what you say is heard.", Icons.Outlined.GraphicEq, trailing = { Switch(voice.talkOver, onCheckedChange = { save(voice.copy(talkOver = it)) }) })
        PanelRow(
            "Ignore voices in the background",
            "Only a voice clearly louder than the room's own noise counts. In a quiet room you can still talk from across it.",
            Icons.Outlined.Home,
            trailing = { Switch(voice.ignoreBackground, enabled = voice.talkOver, onCheckedChange = { save(voice.copy(ignoreBackground = it)) }) },
        )
        PanelRow(
            "Only my voice",
            "Other people talking can't stop a reply. A short voice print is made once and kept on this phone only.",
            Icons.Outlined.RecordVoiceOver,
            trailing = {
                Switch(voice.onlyMyVoice && VoicePrint.exists(context), enabled = voice.talkOver, onCheckedChange = { on ->
                    if (on) askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
                    else save(vm.session.voice.copy(onlyMyVoice = false)).also { VoicePrint.forget(context) }
                })
            },
        )
        PanelRow("Tap to interrupt", "Tap anywhere on the talk window to stop a reply. Handy in loud places.", Icons.Outlined.TouchApp, trailing = { Switch(voice.tapToInterrupt, onCheckedChange = { save(voice.copy(tapToInterrupt = it)) }) })
    }
    if (enrolling) VoicePrintSetup(onDone = { made ->
        enrolling = false
        if (made) save(vm.session.voice.copy(onlyMyVoice = true))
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

/** Where talks are kept (mockup I): the Voice project, and how long a talk carries on in the last one's chat. */
@Composable
fun SavingTalksPanel(vm: AppViewModel) {
    val voice = vm.session.voice
    val save = { next: VoiceSettings -> vm.session.saveVoice(next) }
    Panel("Saving talks", Icons.Outlined.Folder, "Talks are chats on your server.") {
        PanelRow(
            "Keep talks in the “Voice” project",
            "Made for you the first time. Talks started inside a chat stay in that chat.",
            Icons.Outlined.Folder,
            trailing = { Switch(voice.voiceProject, onCheckedChange = { save(voice.copy(voiceProject = it)) }) },
        )
        PanelRow("Continue the last talk", "A talk started within this time of the last talk's last message carries on in the same chat.", Icons.Outlined.Schedule)
        Text(if (voice.continueMinutes == 0) "Always a new chat" else "Within · ${voice.continueMinutes} minutes", style = MaterialTheme.typography.titleSmall)
        SettingSlider(voice.continueMinutes.toFloat(), 0f..120f, onChange = { save(vm.session.voice.copy(continueMinutes = (it / 5).roundToInt() * 5)) }, steps = 23)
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
    val valid = remember(phrase) { runCatching { WakePhrase.pieces(phrase, WakePhrase.scores(VoiceModels.folder(context, Stage.WAKE).bytes("bpe.model"))) != null }.getOrDefault(true) }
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
 * Mockup E, in Developer mode: which server models do speech, the models on this phone (built in or
 * fetched from your server), and tuning. Every choice stays when Developer mode is turned off.
 */
@Composable
fun VoiceModelsPanel(vm: AppViewModel) {
    val context = LocalContext.current
    val voice = vm.session.voice
    val save = { next: VoiceSettings -> vm.session.saveVoice(next) }
    val hears by produceState(emptyList<String>()) { value = runCatching { Speech.serverModels(vm.session.config, Speech.HEARS) }.getOrDefault(emptyList()) }
    val speaks by produceState(emptyList<String>()) { value = runCatching { Speech.serverModels(vm.session.config, Speech.SPEAKS) }.getOrDefault(emptyList()) }
    Panel("Voice models", Icons.Outlined.Tune, "Your choices stay when you leave Developer mode.") {
        FormGroup("On your server") {
            Pick("Speech to text", Icons.Outlined.Dns, listOf("" to "First one the server has") + hears.map { it to it }, voice.serverStt) { save(voice.copy(serverStt = it)) }
            Pick("Voice model", Icons.Outlined.Dns, listOf("" to "First one the server has") + speaks.map { it to it }, voice.serverTts) { save(voice.copy(serverTts = it)) }
            Hint("Lists only the speech and voice models installed on your server.")
        }
        FormGroup("On this phone") {
            Stage.entries.forEach { stage -> PhoneModel(vm, context, stage) }
            Hint("Only addresses on your own server are accepted, never another site. Give one model file, or a .zip of a model's files like the built-in one's.")
        }
        FormGroup("Tuning") {
            Text("Pause before sending · %.1f s".format(voice.pauseMs / 1000f), style = MaterialTheme.typography.titleSmall)
            SettingSlider(voice.pauseMs.toFloat(), 300f..2_000f, onChange = { save(voice.copy(pauseMs = it.toInt())) }, steps = 16)
            Text("Wake phrase sensitivity · ${listOf("Strict", "Normal", "Eager")[(voice.sensitivity * 2.99f).toInt()]}", style = MaterialTheme.typography.titleSmall)
            SettingSlider(voice.sensitivity, 0f..1f, onChange = { save(voice.copy(sensitivity = it)) }, onDone = { WakeService.restart(context) })
            Hint("Eager hears the phrase more easily, and also by mistake more often.")
            PanelRow("Keep the conversation going", "Listen again after each reply until you stop talking.", null, trailing = { Switch(voice.keepGoing, onCheckedChange = { save(voice.copy(keepGoing = it)) }) })
        }
    }
}

/** One on-phone model: built in, or fetched from an address on the server (checked against an optional SHA-256). */
@Composable
private fun PhoneModel(vm: AppViewModel, context: Context, stage: Stage) {
    val voice = vm.session.voice
    val source = voice.sources[stage]
    var fromServer by rememberSaveable(stage) { mutableStateOf(source != null) }
    var path by rememberSaveable(stage) { mutableStateOf(source.orEmpty()) }
    var sha by rememberSaveable(stage) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val dev = LocalDevMode.current
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(12.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stage.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(if (source != null) "From my server" else "Built in", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Choice(listOf(false to "Built in", true to "From my server"), fromServer) { server ->
                fromServer = server
                if (!server && source != null) {
                    VoiceModels.reset(context, stage)
                    vm.session.saveVoice(voice.copy(sources = voice.sources - stage))
                    status = null
                    if (stage == Stage.WAKE) WakeService.restart(context)
                }
            }
            if (fromServer) {
                Field(path, { path = it }, "Address on your server, e.g. /models/voice.zip", Icons.Outlined.Dns)
                Field(sha, { sha = it }, "SHA-256 (optional, checked after download)", Icons.Outlined.Fingerprint)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilledTonalButton(enabled = !busy && path.isNotBlank(), onClick = {
                        busy = true
                        status = null
                        scope.launch {
                            status = runCatching { VoiceModels.fetch(context, vm.session.config, stage, path.trim(), sha) }
                                .onSuccess {
                                    vm.session.saveVoice(vm.session.voice.copy(sources = vm.session.voice.sources + (stage to path.trim())))
                                    if (stage == Stage.WAKE) WakeService.restart(context)
                                }
                                .fold({ "Downloaded and checked · %.1f MB".format(it / 1e6) }, { Errors.describe(it, dev) })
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
