package app.localchat.ratings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.localchat.AppViewModel
import app.localchat.chat.Chat
import app.localchat.core.tr
import app.localchat.ui.PanelRow
import app.localchat.ui.Plate
import app.localchat.ui.Status
import app.localchat.ui.SwitchRow
import app.localchat.ui.rememberRemote

/**
 * Asks what was wrong with a reply of [chat], whose [rating] is saved already. Everything here is up to the
 * person: a reason, words of their own, and a note the model reads from then on. [again] when the reply can be
 * written once more. Swiped away, it keeps the reason but remembers nothing.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RatingSheet(vm: AppViewModel, chat: Chat, rating: Rating, again: Boolean) {
    val http = vm.session.http
    val remote = rememberRemote { listOfNotNull(Notes.of(http, chat)) }
    var reason by rememberSaveable { mutableStateOf(rating.reason) }
    var words by rememberSaveable { mutableStateOf(rating.words) }
    var remember by rememberSaveable { mutableStateOf(false) }
    var own by rememberSaveable { mutableStateOf<String?>(null) } // the note, once the person changed it
    val note = (own ?: words.ifBlank { reason?.note.orEmpty() }).take(Notes.LONGEST)
    val book = remote.data?.firstOrNull()
    val told = rating.copy(reason = reason, words = words.trim())
    val close = { vm.ratings.asked = null }
    val finish = { rewrite: Boolean ->
        remote.finish {
            if (told != rating) vm.ratings.save(chat, told)
            if (remember && book != null) Notes.add(http, Note(book, note))
            close()
            if (rewrite) vm.conversation.regenerate()
        }
    }
    val typing = WindowInsets.isImeVisible
    ModalBottomSheet(
        onDismissRequest = { if (told != rating) vm.ratings.rate(chat, told); close() },
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
    ) {
        Status(remote)
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("What was wrong?"), style = MaterialTheme.typography.titleLarge)
                    Text(tr("Your thumbs down is saved already."), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { vm.ratings.takeBack(chat, rating); close() }) { Text(tr("Undo")) }
            }
            // The keyboard leaves room for the fields only.
            if (!typing) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Reason.entries.forEach { option ->
                    FilterChip(
                        option == reason, onClick = { reason = option.takeIf { it != reason } }, label = { Text(option.title) },
                        leadingIcon = if (option == reason) { { Icon(Icons.Outlined.Check, null, Modifier.size(FilterChipDefaults.IconSize)) } } else null,
                    )
                }
            }
            OutlinedTextField(words, { words = it }, Modifier.fillMaxWidth(), label = { Text(tr("Or in your own words")) }, shape = MaterialTheme.shapes.medium, maxLines = 4)
            if (remote.data != null) Plate(Modifier.fillMaxWidth()) {
                if (book == null) PanelRow(tr("Nothing is remembered from this chat"), tr("Memory is off here. Your rating is saved."), Icons.Outlined.Psychology) else {
                    SwitchRow(tr("Remember this"), if (book.agent.isEmpty()) tr("As a note for every chat") else tr("As a note for {}", book.agent), Icons.Outlined.Psychology, remember) { remember = it }
                    if (remember) OutlinedTextField(
                        note, { own = it }, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        label = { Text(tr("What to remember")) }, trailingIcon = { Icon(Icons.Outlined.Edit, null) }, shape = MaterialTheme.shapes.medium, maxLines = 4,
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val free = !remote.busy && !(remember && note.isBlank())
            if (again) OutlinedButton(onClick = { finish(true) }, Modifier.weight(1f), enabled = free) {
                Text(tr("Write it again"))
            }
            Button(onClick = { finish(false) }, Modifier.weight(1f), enabled = free) { Text(tr("Done")) }
        }
    }
}
