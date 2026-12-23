package app.localchat.training

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.localchat.automations.Saved
import app.localchat.chat.finish
import app.localchat.chat.pending
import app.localchat.core.Http
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.Upload
import app.localchat.core.optional
import app.localchat.core.start
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.projects.ago
import app.localchat.ui.Choice
import app.localchat.ui.DeleteButton
import app.localchat.ui.Field
import app.localchat.ui.Group
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.ListHeader
import app.localchat.ui.LocalAccess
import app.localchat.ui.MainButton
import app.localchat.ui.Meter
import app.localchat.ui.NumberField
import app.localchat.ui.OneOf
import app.localchat.ui.Panel
import app.localchat.ui.Section
import app.localchat.ui.SideButton
import app.localchat.ui.Stack
import app.localchat.ui.Status
import app.localchat.ui.Tray
import app.localchat.ui.WhileSeen
import app.localchat.ui.rememberRemote
import java.io.FileNotFoundException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

private const val PACE_MS = 5_000L

/** The trainings, and a form for a new one. */
@Composable
fun TrainScreen(http: Http, onOpen: (Page) -> Unit, onBack: () -> Unit) {
    val access = LocalAccess.current
    val remote = rememberRemote { Training.trainings(http) }
    val engines = rememberRemote { Training.engines(http, shrink = false) }
    WhileSeen(remote, { PACE_MS }) { if (remote.data.orEmpty().any(Work::going)) remote.renew() }
    Section(tr("Train a model"), onBack, remote) {
        Stack {
            Status(engines)
            if (engines.data?.isEmpty() == true) Hint(tr("Your server has no engine that can train yet. An administrator can install one, such as “trl”."))
            engines.data?.firstOrNull()?.let { engine -> NewTraining(http, !remote.busy) { remote.act { Training.start(http, it.copy(engine = engine)) } } }
            if (remote.data.orEmpty().isNotEmpty()) ListHeader(tr("Trainings"))
            Group(remote.data.orEmpty()) { work ->
                Item(work.name, if (work.failed) Icons.Outlined.ErrorOutline else Icons.Outlined.School, listOf(work.shown, ago(work.since)).filter(String::isNotEmpty).joinToString(" · "), onClick = { onOpen(Page(Place.TRAINING, work.id)) })
            }
            if (access.can("quantization")) Item(tr("Make a model smaller"), Icons.Outlined.Compress, tr("For less memory, a little less exact"), onClick = { onOpen(Page(Place.SHRINK)) })
        }
    }
}

@Composable
private fun NewTraining(http: Http, free: Boolean, onStart: (Lesson) -> Unit) = Tray(tr("New training")) {
    val context = LocalContext.current
    val sending = rememberRemote {}
    var name by rememberSaveable { mutableStateOf("") }
    var model by rememberSaveable { mutableStateOf("") }
    var data by rememberSaveable { mutableStateOf("") }
    var file by rememberSaveable { mutableStateOf("") }
    var whole by rememberSaveable { mutableStateOf(false) }
    var rounds by rememberSaveable { mutableStateOf<Int?>(3) }
    var rate by rememberSaveable { mutableStateOf("0.0002") }
    var batch by rememberSaveable { mutableStateOf<Int?>(2) }
    var method by rememberSaveable { mutableStateOf("sft") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) sending.act {
            val picked = context.contentResolver.pending(uri)
            data = Training.send(http, Upload(picked.name, picked.mime, picked.size) { context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException(picked.name) })
            file = picked.name
        }
    }
    Status(sending)
    Field(name, { name = it }, tr("Its name"), Icons.Outlined.Badge)
    Field(model, { model = it.trim() }, tr("Start from, such as Qwen/Qwen3-1.7B"), Icons.Outlined.Memory)
    Item(file.ifEmpty { tr("Learn from") }, Icons.Outlined.Description, if (file.isEmpty()) tr("Pick a file with examples (JSON, JSONL or CSV)") else tr("Sent to your server"), onClick = { picker.launch(arrayOf("*/*")) })
    Choice(tr("How"), listOf(false to tr("Add-on to the model"), true to tr("Whole model")), whole, { whole = it })
    Hint(tr("An add-on (LoRA) is small and quick. The whole model needs far more memory."))
    NumberField(tr("Rounds"), rounds) { rounds = it }
    Panel(tr("More settings"), Icons.Outlined.Tune, tr("Learning rate, batch size, method"), startOpen = false) {
        Field(rate, { rate = it }, tr("Learning rate"), Icons.Outlined.Speed)
        NumberField(tr("Batch size"), batch) { batch = it }
        Choice(tr("Method"), listOf("sft" to tr("Examples"), "dpo" to tr("Better and worse answers"), "orpo" to tr("Both at once")), method, { method = it })
        Hint(tr("The method must fit the file: examples of good answers, or pairs of a better and a worse one."))
    }
    val speed = rate.trim().toDoubleOrNull()?.takeIf { it > 0 }
    MainButton(tr("Start training"), Icons.Outlined.School, enabled = free && !sending.busy && name.isNotBlank() && model.isNotEmpty() && data.isNotEmpty() && speed != null && (rounds ?: 0) > 0 && (batch ?: 0) > 0) {
        onStart(Lesson(name.trim(), model, data, whole, rounds ?: 3, speed ?: 0.0, batch ?: 2, method))
    }
}

/** One training: how far it is, and the copies it saved, each of which can be used as a model. */
@Composable
fun TrainingScreen(http: Http, id: String, onBack: () -> Unit) {
    val remote = rememberRemote { Training.training(http, id).let { it to if (it.status == "queued") emptyList() else optional(emptyList()) { Training.copies(http, id) } } }
    val work = remote.data?.first
    var progress by remember { mutableStateOf<Progress?>(null) }
    var using by remember { mutableStateOf<Copy?>(null) }
    WhileSeen(remote, { PACE_MS }) { if (work == null || work.going || work.use == "exporting") remote.renew() }
    LaunchedEffect(work?.going) { if (work?.going == true) Training.follow(http, id).catch { }.collect { progress = it } }
    Section(work?.name ?: tr("Training"), onBack, remote, actions = { if (work?.going == false) DeleteButton(work.name) { remote.finish { Training.remove(http, id); onBack() } } }) {
        if (work == null) return@Section
        Stack {
            val now = progress
            if (work.going && now != null) Tray { Going(now) } else Hint(work.shown)
            if (work.going) SideButton(tr("Stop and keep what it has"), Icons.Outlined.Stop, enabled = !remote.busy) { remote.act { Training.stop(http, id) } }
            val copies = remote.data?.second.orEmpty()
            if (copies.isNotEmpty()) ListHeader(tr("Saved copies"))
            Group(copies) { copy ->
                Item(tr("Step {}", copy.step), Icons.Outlined.Save, if (copy.error > 0) tr("Saved copy · error %.2g").format(copy.error) else tr("Saved copy")) {
                    TextButton(onClick = { using = copy }, enabled = work.use != "exporting" && !remote.busy) { Text(tr("Use")) }
                }
            }
        }
    }
    using?.let { copy -> UseDialog(work?.name.orEmpty(), { using = null }) { name, whole -> using = null; remote.act { Training.use(http, id, copy, name, whole) } } }
}

@Composable
private fun Going(progress: Progress) {
    val title = if (progress.rounds > 0) tr("Round {} of {}", (progress.round.toInt() + 1).coerceAtMost(progress.rounds.toInt()), progress.rounds.toInt()) else progress.message.ifEmpty { tr("Getting ready") }
    Meter(title, "%.0f%%".format(progress.percent), progress.percent / 100)
    val left = (progress.left / 60).toInt()
    Hint(listOf(if (progress.left > 0) (if (left > 0) tr("about {} min left", left) else tr("less than a minute left")) else "", if (progress.error > 0) tr("error %.2g, which should fall").format(progress.error) else "").filter(String::isNotEmpty).joinToString(" · "))
}

@Composable
private fun UseDialog(name: String, onDismiss: () -> Unit, onUse: (String, Boolean) -> Unit) {
    var title by rememberSaveable { mutableStateOf(name.trim().replace(Regex("[^A-Za-z0-9._-]+"), "-").lowercase()) }
    var whole by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Use this copy")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Field(title, { title = it }, tr("Name of the model"), Icons.Outlined.Badge)
                OneOf(listOf(false to tr("Add-on to its base"), true to tr("A model of its own")), whole, { whole = it })
                Hint(tr("Your server then makes it ready. You can pick it in chats once that is done."))
            }
        },
        confirmButton = { TextButton(onClick = { onUse(title.trim(), whole) }, enabled = title.isNotBlank()) { Text(tr("Use")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}

/** Makes a model smaller, and lists those that were. */
@Composable
fun ShrinkScreen(http: Http, onBack: () -> Unit) {
    val remote = rememberRemote { Training.shrinks(http) }
    val engines = rememberRemote { Training.engines(http, shrink = true) }
    var model by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf("q4_k_m") }
    WhileSeen(remote, { PACE_MS }) { if (remote.data.orEmpty().any { it.going || it.use == "importing" }) remote.renew() }
    Section(tr("Make a model smaller"), onBack, remote) {
        Stack {
            Status(engines)
            if (engines.data?.isEmpty() == true) Hint(tr("Your server has no engine for this yet. An administrator can install one, such as “llama-cpp-quantization”."))
            engines.data?.firstOrNull()?.let { engine ->
                Tray {
                    Field(model, { model = it.trim() }, tr("Model on Hugging Face, or a folder on the server"), Icons.Outlined.Memory)
                    OneOf(listOf("q4_k_m" to tr("Q4 · smallest"), "q5_k_m" to "Q5", "q8_0" to tr("Q8 · closest")), type, { type = it })
                    MainButton(tr("Make it smaller"), Icons.Outlined.Compress, enabled = model.isNotEmpty() && !remote.busy) { remote.act { Training.shrink(http, model, type, engine) } }
                }
            }
            Group(remote.data.orEmpty()) { work ->
                Item(work.name, if (work.failed) Icons.Outlined.ErrorOutline else Icons.Outlined.Compress, work.shown) {
                    Row {
                        if (work.done && work.model.isEmpty() && work.use != "importing") TextButton(onClick = { remote.act { Training.useShrunk(http, work.id, "") } }) { Text(tr("Use")) }
                        if (work.going) TextButton(onClick = { remote.act { Training.stopShrink(http, work.id) } }) { Text(tr("Stop")) } else DeleteButton(work.name) { remote.act { Training.removeShrunk(http, work.id) } }
                    }
                }
            }
        }
    }
}
