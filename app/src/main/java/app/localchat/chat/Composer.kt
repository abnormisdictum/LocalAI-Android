package app.localchat.chat

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.core.tr
import app.localchat.ui.Dot
import app.localchat.ui.ErrorBanner
import app.localchat.ui.NoticeBanner
import app.localchat.ui.TextEditor
import kotlinx.coroutines.delay

/** Bars the recording waveform keeps. */
private const val WAVE_BARS = 40

/**
 * The rounded message box: the message it replies to and what waits to be sent above the words, then +
 * to attach, the chat's tools ([onTools]), the microphone to dictate, and the button that sends. While
 * a reply runs a button stops it, and a message sent meanwhile waits for its next step.
 * [onLive] turns an empty box into a spoken conversation. [trailing] sits to its right (the folded dock in an open chat).
 */
@Composable
fun Composer(
    draft: Draft,
    busy: Boolean,
    canSend: Boolean,
    canAttach: Boolean,
    error: String?,
    notice: String?,
    reply: Reply?,
    onReply: (Reply?) -> Unit,
    dictation: Dictation,
    onTools: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onLive: (() -> Unit)?,
    trailing: @Composable () -> Unit = {},
) = Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
    val context = LocalContext.current
    val touch = LocalHapticFeedback.current
    var attaching by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Int?>(null) }
    var dictating by remember { mutableStateOf(false) } // what the microphone was asked for, while Android asks to allow it
    var recorder by remember { mutableStateOf<VoiceRecorder?>(null) }
    val record = {
        recorder = runCatching { VoiceRecorder(context) }.getOrNull()
        if (recorder == null) Toast.makeText(context, tr("The microphone couldn't start"), Toast.LENGTH_SHORT).show()
    }
    val askMicrophone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed -> if (allowed) { if (dictating) dictation.start() else record() } }
    val listen = { words: Boolean ->
        dictating = words
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) { if (words) dictation.start() else record() }
        else askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
    }
    DisposableEffect(Unit) { onDispose { recorder?.discard() } }

    error?.let { ErrorBanner(it) } ?: notice?.let { NoticeBanner(it) }
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 2.dp,
            modifier = Modifier.weight(1f),
        ) {
            Column(Modifier.padding(6.dp)) {
                reply?.let { ReplyChip(it, onReply) }
                if (draft.files.isNotEmpty() || draft.pastes.isNotEmpty()) {
                    DraftChips(draft.files, draft.pastes, draft::remove, { editing = it }, { draft.editPaste(it, "") })
                }
                val recording = recorder
                if (recording != null) {
                    RecordingBar(
                        recording,
                        onDiscard = { recording.discard(); recorder = null },
                        onDone = { recording.finish()?.let(draft::add); recorder = null },
                    )
                } else {
                    TextField(
                        value = draft.text,
                        onValueChange = draft::type,
                        placeholder = { Text(if (canAttach) tr("Message, or / for commands") else tr("Ask anything"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        maxLines = 6,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (dictation.phase != Dictation.Phase.OFF) DictationBar(dictation) else Row(verticalAlignment = Alignment.CenterVertically) {
                        if (canAttach) {
                            IconButton(onClick = { attaching = true }) { Icon(Icons.Outlined.Add, tr("Add photos, files or a voice note")) }
                            IconButton(onClick = onTools) { Icon(Icons.Outlined.Tune, tr("What this chat can use")) }
                        }
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { listen(true) }) { Icon(Icons.Outlined.Mic, tr("Dictate")) }
                        if (busy) FilledTonalIconButton(onClick = onStop) { Icon(Icons.Filled.Stop, tr("Stop")) }
                        if (!busy && draft.isEmpty && onLive != null) FilledTonalIconButton(onClick = onLive, enabled = canSend) { Icon(Icons.Outlined.GraphicEq, tr("Talk in this chat")) }
                        else if (!busy || (canAttach && !draft.isEmpty)) FilledIconButton(onClick = { touch.performHapticFeedback(HapticFeedbackType.Confirm); onSend() }, enabled = canSend && !draft.isEmpty) { Icon(Icons.AutoMirrored.Filled.Send, tr("Send")) }
                    }
                }
            }
        }
        trailing()
    }
    if (attaching) AttachMenu(onAdd = draft::add, onVoice = { listen(false) }, onDismiss = { attaching = false })
    editing?.let { index ->
        TextEditor(tr("Pasted text"), draft.pastes[index], onDone = { draft.editPaste(index, it); editing = null }, onDismiss = { editing = null }, monospace = true) {
            IconButton(onClick = { draft.editPaste(index, ""); editing = null }) { Icon(Icons.Outlined.Delete, tr("Remove from the message")) }
        }
    }
}

/** Dictation under way: the sound as it comes in, and a button that ends it; the last words may still be on their way then. */
@Composable
private fun DictationBar(dictation: Dictation) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    val listening = dictation.phase == Dictation.Phase.LISTENING
    IconButton(onClick = dictation::cancel) { Icon(Icons.Outlined.Close, tr("Stop dictating")) }
    Dot(MaterialTheme.colorScheme.error, pulsing = listening)
    Text(if (listening) tr("Listening") else tr("Writing"), style = MaterialTheme.typography.labelLarge)
    Waveform(dictation, Modifier.weight(1f)) { if (listening) dictation.level else 0f }
    FilledIconButton(onClick = dictation::finish, enabled = listening) { Icon(Icons.Outlined.Check, tr("Done")) }
}

/** The last [WAVE_BARS] tenths of a second of sound as bars, from the [level] of each; it starts afresh with another [source]. */
@Composable
private fun Waveform(source: Any, modifier: Modifier, level: () -> Float) {
    var levels by remember(source) { mutableStateOf(List(WAVE_BARS) { 0f }) }
    val now by rememberUpdatedState(level)
    LaunchedEffect(source) {
        while (true) {
            delay(100)
            levels = levels.drop(1) + now()
        }
    }
    val bar = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(modifier.height(28.dp)) {
        val step = size.width / WAVE_BARS
        levels.forEachIndexed { index, level ->
            val height = size.height * (0.12f + 0.88f * level)
            drawRoundRect(bar, Offset(index * step, (size.height - height) / 2), Size(step * 0.55f, height), CornerRadius(step))
        }
    }
}

/** A voice note being recorded: a blinking dot, the time, the sound as it comes in, and buttons to throw it away or keep it. */
@Composable
private fun RecordingBar(recorder: VoiceRecorder, onDiscard: () -> Unit, onDone: () -> Unit) =
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        var seconds by remember { mutableIntStateOf(0) }
        LaunchedEffect(recorder) {
            while (true) {
                delay(100)
                seconds = recorder.seconds
            }
        }
        IconButton(onClick = onDiscard) { Icon(Icons.Outlined.Delete, tr("Discard the voice note")) }
        Dot(MaterialTheme.colorScheme.error, pulsing = true, label = tr("Recording"))
        Text(duration(seconds), style = MaterialTheme.typography.labelLarge)
        Waveform(recorder, Modifier.weight(1f), recorder::level)
        FilledIconButton(onClick = onDone) { Icon(Icons.Outlined.Check, tr("Add the voice note")) }
    }
