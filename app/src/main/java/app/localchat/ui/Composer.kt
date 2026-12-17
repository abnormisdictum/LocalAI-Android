package app.localchat.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.FilledIconButton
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.localchat.Draft
import app.localchat.Reply
import app.localchat.VoiceRecorder
import kotlinx.coroutines.delay

/** Bars the recording waveform keeps. */
private const val WAVE_BARS = 40

/**
 * The rounded message box: the message it replies to and what waits to be sent above the words, + to
 * attach, and a button that sends, stops a reply, or records a voice note while the box is empty.
 * [trailing] sits to its right (the folded dock in an open chat).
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
    onSend: () -> Unit,
    onStop: () -> Unit,
    onTalk: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) = Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
    val context = LocalContext.current
    var attaching by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Int?>(null) }
    var recorder by remember { mutableStateOf<VoiceRecorder?>(null) }
    val record = {
        recorder = runCatching { VoiceRecorder(context) }.getOrNull()
        if (recorder == null) Toast.makeText(context, "The microphone couldn't start", Toast.LENGTH_SHORT).show()
    }
    val askMicrophone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed -> if (allowed) record() }
    val voice = {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) record()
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
                    Row(verticalAlignment = Alignment.Bottom) {
                        if (canAttach) IconButton(onClick = { attaching = true }, enabled = !busy) { Icon(Icons.Outlined.Add, "Add photos, files or a voice note") }
                        TextField(
                            value = draft.text,
                            onValueChange = draft::type,
                            placeholder = { Text("Ask anything") },
                            maxLines = 6,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        when {
                            busy -> FilledIconButton(onClick = onStop) { Icon(Icons.Filled.Stop, "Stop") }
                            draft.isEmpty && (canAttach || onTalk != null) -> {
                                if (canAttach) IconButton(onClick = voice) { Icon(Icons.Outlined.Mic, "Record a voice note") }
                                onTalk?.let { FilledIconButton(onClick = it, enabled = canSend) { Icon(Icons.Outlined.GraphicEq, "Talk") } }
                            }
                            else -> FilledIconButton(onClick = onSend, enabled = canSend && !draft.isEmpty) { Icon(Icons.AutoMirrored.Filled.Send, "Send") }
                        }
                    }
                }
            }
        }
        trailing()
    }
    if (attaching) AttachMenu(onAdd = draft::add, onVoice = voice, onDismiss = { attaching = false })
    editing?.let { index ->
        TextEditor("Pasted text", draft.pastes[index], onDone = { draft.editPaste(index, it); editing = null }, onDismiss = { editing = null }, monospace = true) {
            IconButton(onClick = { draft.editPaste(index, ""); editing = null }) { Icon(Icons.Outlined.Delete, "Remove from the message") }
        }
    }
}

/** A voice note being recorded: a blinking dot, the time, the sound as it comes in, and buttons to throw it away or keep it. */
@Composable
private fun RecordingBar(recorder: VoiceRecorder, onDiscard: () -> Unit, onDone: () -> Unit) =
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        var seconds by remember { mutableIntStateOf(0) }
        var levels by remember { mutableStateOf(List(WAVE_BARS) { 0f }) }
        LaunchedEffect(recorder) {
            while (true) {
                delay(100)
                seconds = recorder.seconds
                levels = levels.drop(1) + recorder.level()
            }
        }
        IconButton(onClick = onDiscard) { Icon(Icons.Outlined.Delete, "Discard the voice note") }
        Dot(MaterialTheme.colorScheme.error, pulsing = true, label = "Recording")
        Text(duration(seconds), style = MaterialTheme.typography.labelLarge)
        val bar = MaterialTheme.colorScheme.onSurfaceVariant
        Canvas(Modifier.weight(1f).height(28.dp)) {
            val step = size.width / WAVE_BARS
            levels.forEachIndexed { index, level ->
                val height = size.height * (0.12f + 0.88f * level)
                drawRoundRect(bar, Offset(index * step, (size.height - height) / 2), Size(step * 0.55f, height), CornerRadius(step))
            }
        }
        FilledIconButton(onClick = onDone) { Icon(Icons.Outlined.Check, "Add the voice note") }
    }
