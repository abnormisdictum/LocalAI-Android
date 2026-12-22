package app.localchat.create

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.localchat.chat.duration
import app.localchat.core.Errors
import app.localchat.core.Http
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.talk.Mic
import app.localchat.talk.Pcm
import app.localchat.talk.RATE
import app.localchat.talk.Wav
import app.localchat.talk.microphone
import app.localchat.ui.DeleteButton
import app.localchat.ui.ErrorBanner
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.MainButton
import app.localchat.ui.Section
import app.localchat.ui.Stack
import app.localchat.ui.SwitchRow
import app.localchat.ui.Tray
import app.localchat.ui.rememberRemote
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch

/** The voices the person added, and adding one by reading a few sentences. */
@Composable
fun VoicesScreen(http: Http, onBack: () -> Unit) {
    val voices = rememberRemote { Speakers.own(http) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("") }
    var words by rememberSaveable { mutableStateOf(READ) }
    var agreed by rememberSaveable { mutableStateOf(false) }
    var recording by remember { mutableStateOf<Job?>(null) }
    var heard by remember { mutableStateOf(FloatArray(0)) }
    var trouble by remember { mutableStateOf<String?>(null) }
    val seconds = heard.size / RATE
    val record = {
        heard = FloatArray(0)
        trouble = null
        recording = scope.launch {
            try {
                Mic.use { microphone().takeWhile { heard.size < LONGEST * RATE }.collect { heard += it } }
            } catch (stopped: CancellationException) {
                throw stopped
            } catch (failure: Exception) {
                trouble = Errors.plain(failure)
            } finally {
                recording = null
            }
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) record() }
    Section(tr("Your voices"), onBack, voices) {
        Stack {
            Tray(tr("Add your voice")) {
                OutlinedTextField(name, { name = it }, label = { Text(tr("Name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Hint(tr("Record 10 to 30 seconds: read this aloud, in a quiet room. Change it to the language you speak in."))
                OutlinedTextField(words, { words = it }, label = { Text(tr("What you read")) }, minLines = 3, modifier = Modifier.fillMaxWidth(), enabled = recording == null)
                trouble?.let { ErrorBanner(it, tr("Dismiss")) { trouble = null } }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (recording != null) tr("Recording · {}", duration(seconds)) else if (seconds > 0) tr("Recorded · {}", duration(seconds)) else tr("Nothing recorded yet"), Modifier.weight(1f))
                    if (recording != null) Button(onClick = { recording?.cancel() }) { Text(tr("Stop")) }
                    else OutlinedButton(onClick = { if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) record() else ask.launch(Manifest.permission.RECORD_AUDIO) }) { Text(if (seconds > 0) tr("Record again") else tr("Record")) }
                }
                if (recording == null && seconds in 1 until SHORTEST) Hint(tr("That is too short: read on for at least {} seconds.", SHORTEST))
                SwitchRow(tr("This is my voice, or I may use it"), "", on = agreed) { agreed = it }
                MainButton(tr("Add voice"), Icons.Outlined.Add, enabled = agreed && name.isNotBlank() && words.isNotBlank() && recording == null && seconds >= SHORTEST && !voices.busy) {
                    voices.act {
                        Speakers.add(http, name.trim(), Locale.getDefault().language, words.trim(), Wav.encode(Pcm(heard, RATE)))
                        name = ""
                        heard = FloatArray(0)
                        agreed = false
                    }
                }
                Hint(tr("The recording is kept on your server. Only a model that can copy voices speaks with it."))
            }
            voices.data.orEmpty().forEach { voice ->
                Item(voice.name, Icons.Outlined.RecordVoiceOver) { if (voice.deletable) DeleteButton(voice.name) { voices.act { Speakers.delete(http, voice.id) } } }
            }
        }
    }
}

private const val SHORTEST = 10
private const val LONGEST = 30
private val READ get() = tr("Good morning. Today I read a few sentences aloud, calmly and clearly, the way I usually speak. It takes about fifteen seconds, and then this voice can read any text to me.")
