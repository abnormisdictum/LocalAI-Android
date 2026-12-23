@file:OptIn(ExperimentalMaterial3Api::class)

package app.localchat.browser

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.localchat.core.tr
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.temporal.IsoFields
import java.util.Locale
import kotlinx.coroutines.launch
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoSession.PromptDelegate

/** What the page asks the person, as a dialog over it. */
@Composable
fun PromptDialog(asked: PagePrompt) = key(asked) {
    when (val prompt = asked.prompt) {
        is PromptDelegate.AlertPrompt -> Words(asked, prompt.message.orEmpty(), yes = tr("OK"), no = null) { prompt.dismiss() }
        is PromptDelegate.ButtonPrompt -> Words(asked, prompt.message.orEmpty(), no = tr("Cancel"), onNo = { prompt.confirm(PromptDelegate.ButtonPrompt.Type.NEGATIVE) }) { prompt.confirm(PromptDelegate.ButtonPrompt.Type.POSITIVE) }
        is PromptDelegate.BeforeUnloadPrompt -> Words(asked, tr("Leave this page? What you filled in may be lost."), yes = tr("Leave"), no = tr("Stay")) { prompt.confirm(AllowOrDeny.ALLOW) }
        is PromptDelegate.RepostConfirmPrompt -> Words(asked, tr("Send the form again?"), yes = tr("Send"), no = tr("Cancel")) { prompt.confirm(AllowOrDeny.ALLOW) }
        is PromptDelegate.TextPrompt -> Typed(asked, prompt.message.orEmpty(), prompt.defaultValue.orEmpty()) { prompt.confirm(it) }
        is PromptDelegate.ColorPrompt -> Typed(asked, tr("Colour, such as #3d6b5e"), prompt.defaultValue.orEmpty(), Regex("#[0-9a-fA-F]{6}")::matches) { prompt.confirm(it.lowercase()) }
        is PromptDelegate.AuthPrompt -> SignIn(asked, prompt)
        is PromptDelegate.ChoicePrompt -> Choices(asked, prompt)
        is PromptDelegate.DateTimePrompt -> Moment(asked, prompt)
        is PromptDelegate.FilePrompt -> PickFiles(asked, prompt)
    }
}

/** The page's own words, with a yes and maybe a no. */
@Composable
private fun Words(asked: PagePrompt, text: String, yes: String = tr("OK"), no: String?, onNo: () -> PromptDelegate.PromptResponse = asked.prompt::dismiss, onYes: () -> PromptDelegate.PromptResponse) = AlertDialog(
    onDismissRequest = { asked.give(onNo) },
    title = asked.prompt.title?.takeIf(String::isNotBlank)?.let { { Text(it) } },
    text = { Text(text, Modifier.verticalScroll(rememberScrollState())) },
    confirmButton = { TextButton(onClick = { asked.give(onYes) }) { Text(yes) } },
    dismissButton = no?.let { { TextButton(onClick = { asked.give(onNo) }) { Text(it) } } },
)

@Composable
private fun Typed(asked: PagePrompt, label: String, initial: String, fits: (String) -> Boolean = { true }, onDone: (String) -> PromptDelegate.PromptResponse) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = asked::dismiss,
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Text(label); OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), singleLine = true) } },
        confirmButton = { TextButton(onClick = { asked.give { onDone(text) } }, enabled = fits(text)) { Text(tr("OK")) } },
        dismissButton = { TextButton(onClick = asked::dismiss) { Text(tr("Cancel")) } },
    )
}

/** The sign-in a server asks for before it shows a page at all. */
@Composable
private fun SignIn(asked: PagePrompt, prompt: PromptDelegate.AuthPrompt) {
    var name by remember { mutableStateOf(prompt.authOptions.username.orEmpty()) }
    var password by remember { mutableStateOf("") }
    val onlyPassword = prompt.authOptions.flags and PromptDelegate.AuthPrompt.AuthOptions.Flags.ONLY_PASSWORD != 0
    AlertDialog(
        onDismissRequest = asked::dismiss,
        title = { Text(tr("Sign in")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                prompt.message?.takeIf(String::isNotBlank)?.let { Text(it) }
                if (!onlyPassword) OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(tr("User name")) }, singleLine = true)
                OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text(tr("Password")) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            }
        },
        confirmButton = { TextButton(onClick = { asked.give { if (onlyPassword) prompt.confirm(password) else prompt.confirm(name, password) } }) { Text(tr("Sign in")) } },
        dismissButton = { TextButton(onClick = asked::dismiss) { Text(tr("Cancel")) } },
    )
}

/** A line of a list to choose from: a choice, or the heading of a group. */
private class Offered(val choice: PromptDelegate.ChoicePrompt.Choice, val heading: Boolean)

private fun offered(choices: Array<PromptDelegate.ChoicePrompt.Choice>): List<Offered> =
    choices.filter { !it.separator }.flatMap { choice -> choice.items?.let { listOf(Offered(choice, true)) + offered(it) } ?: listOf(Offered(choice, false)) }

/** A list to choose from: one tap picks when there is one to pick, several wait for OK. */
@Composable
private fun Choices(asked: PagePrompt, prompt: PromptDelegate.ChoicePrompt) {
    val lines = remember { offered(prompt.choices) }
    val several = prompt.type == PromptDelegate.ChoicePrompt.Type.MULTIPLE
    var picked by remember { mutableStateOf(lines.filter { !it.heading && it.choice.selected }.map { it.choice.id }.toSet()) }
    AlertDialog(
        onDismissRequest = asked::dismiss,
        title = (prompt.title ?: prompt.message)?.takeIf(String::isNotBlank)?.let { { Text(it) } },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(lines) { line ->
                    val id = line.choice.id
                    if (line.heading) Text(line.choice.label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else Row(
                        Modifier.fillMaxWidth().toggleable(id in picked, enabled = !line.choice.disabled, role = if (several) Role.Checkbox else Role.RadioButton) { on ->
                            if (several) picked = if (on) picked + id else picked - id else asked.give { prompt.confirm(id) }
                        }.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (several) Checkbox(id in picked, onCheckedChange = null, enabled = !line.choice.disabled) else RadioButton(id in picked, onClick = null, enabled = !line.choice.disabled)
                        Text(line.choice.label)
                    }
                }
            }
        },
        confirmButton = { if (several) TextButton(onClick = { asked.give { prompt.confirm(picked.toTypedArray()) } }) { Text(tr("OK")) } },
        dismissButton = { TextButton(onClick = asked::dismiss) { Text(tr("Cancel")) } },
    )
}

/** A day, a time or both, in the form the page's kind of field takes. */
@Composable
private fun Moment(asked: PagePrompt, prompt: PromptDelegate.DateTimePrompt) {
    val before = prompt.defaultValue.orEmpty()
    var day by remember { mutableStateOf<LocalDate?>(null) }
    if (prompt.type != PromptDelegate.DateTimePrompt.Type.TIME && day == null) {
        val state = rememberDatePickerState((runCatching { LocalDate.parse(before.take(10)) }.getOrNull() ?: LocalDate.now()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = asked::dismiss,
            confirmButton = {
                TextButton(onClick = {
                    val chosen = Instant.ofEpochMilli(state.selectedDateMillis!!).atZone(ZoneOffset.UTC).toLocalDate()
                    if (prompt.type == PromptDelegate.DateTimePrompt.Type.DATETIME_LOCAL) day = chosen else asked.give { prompt.confirm(fieldValue(prompt.type, chosen)) }
                }, enabled = state.selectedDateMillis != null) { Text(tr("OK")) }
            },
            dismissButton = { TextButton(onClick = asked::dismiss) { Text(tr("Cancel")) } },
        ) { DatePicker(state) }
    } else {
        val time = remember { runCatching { LocalTime.parse(before.substringAfter('T')) }.getOrNull() ?: LocalTime.now() }
        val state = rememberTimePickerState(time.hour, time.minute)
        AlertDialog(
            onDismissRequest = asked::dismiss,
            title = { Text(tr("Time")) },
            text = { TimeInput(state) },
            confirmButton = {
                TextButton(onClick = { asked.give { prompt.confirm(listOfNotNull(day?.toString(), String.format(Locale.ROOT, "%02d:%02d", state.hour, state.minute)).joinToString("T")) } }) { Text(tr("OK")) }
            },
            dismissButton = { TextButton(onClick = asked::dismiss) { Text(tr("Cancel")) } },
        )
    }
}

/** [day] as a date, month or week field of a page holds it. */
internal fun fieldValue(type: Int, day: LocalDate): String = when (type) {
    PromptDelegate.DateTimePrompt.Type.MONTH -> day.toString().take(7)
    PromptDelegate.DateTimePrompt.Type.WEEK -> String.format(Locale.ROOT, "%04d-W%02d", day.get(IsoFields.WEEK_BASED_YEAR), day.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR))
    else -> day.toString()
}

/** Android's own file picker, for a field that takes files. */
@Composable
private fun PickFiles(asked: PagePrompt, prompt: PromptDelegate.FilePrompt) {
    val context = LocalContext.current
    // A page may name endings such as ".pdf" instead of kinds, which the picker doesn't know.
    val kinds = prompt.mimeTypes.orEmpty().filter { '/' in it }.toTypedArray().ifEmpty { arrayOf("*/*") }
    val scope = rememberCoroutineScope()
    val one = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { scope.launch { asked.files(context, listOfNotNull(it)) } }
    val several = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { scope.launch { asked.files(context, it) } }
    LaunchedEffect(asked) { if (prompt.type == PromptDelegate.FilePrompt.Type.MULTIPLE) several.launch(kinds) else one.launch(kinds) }
}
