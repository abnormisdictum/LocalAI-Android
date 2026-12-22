package app.localchat.routing

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.localchat.automations.moment
import app.localchat.core.Http
import app.localchat.core.optional
import app.localchat.core.tr
import app.localchat.server.People
import app.localchat.ui.Field
import app.localchat.ui.Figures
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.ListHeader
import app.localchat.ui.ListPadding
import app.localchat.ui.MainButton
import app.localchat.ui.Picker
import app.localchat.ui.Section
import app.localchat.ui.Stack
import app.localchat.ui.Status
import app.localchat.ui.SwitchRow
import app.localchat.ui.Tabs
import app.localchat.ui.Tray
import app.localchat.ui.rememberRemote
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

/** What the privacy filter hid, a place to try it, and the models it looks after. */
@Composable
fun PrivacyScreen(http: Http, onBack: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val models = rememberRemote { Privacy.models(http) }
    Section(tr("Privacy filter"), onBack, models) {
        Tabs(tab, tr("Found"), tr("Try it"), tr("Models")) { tab = it }
        if (models.data?.second == false) Hint(tr("Nothing on your server finds private words yet. Add a model that does, such as a privacy filter from the gallery."))
        when (tab) {
            0 -> Found(http)
            1 -> Trying(http, models.data?.first.orEmpty().filter(Filtered::on).map(Filtered::model))
            else -> LazyColumn(contentPadding = ListPadding) {
                item { ListHeader(tr("Filtered models")) }
                items(models.data?.first.orEmpty(), key = Filtered::model) { model ->
                    SwitchRow(model.model, when { !model.on -> tr("Sees messages as they are"); model.detectors.size == 1 -> tr("1 detector"); else -> tr("{} detectors", model.detectors.size) }, Icons.Outlined.Memory, model.on) { on ->
                        models.act { Privacy.filter(http, model.model, on) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Found(http: Http) {
    val remote = rememberRemote { Privacy.found(http) to optional(emptyMap()) { People.list(http).associate { it.id to it.name } } }
    Status(remote)
    val (found, people) = remote.data ?: return
    LazyColumn(contentPadding = ListPadding) {
        item { Tray { Figures("${Privacy.week(found)}" to tr("Hidden before a model saw it, this week")) } }
        item { ListHeader(if (found.isEmpty()) tr("Nothing was found yet") else tr("Lately")) }
        items(found.take(200)) { item ->
            Item(item.kind, if (item.stopped) Icons.Outlined.Block else Icons.Outlined.VisibilityOff, listOf(people[item.user].orEmpty(), moment(item.at)).filter(String::isNotEmpty).joinToString(" · ")) {
                Text(item.shown, style = MaterialTheme.typography.labelMedium)
            }
        }
        item { Hint(tr("Only the kind is kept, never the words themselves.")) }
    }
}

@Composable
private fun Trying(http: Http, models: List<String>) {
    var text by rememberSaveable { mutableStateOf("") }
    var model by rememberSaveable { mutableStateOf("") }
    var result by remember { mutableStateOf<Hidden?>(null) }
    val remote = rememberRemote {}
    Status(remote)
    Stack {
        Field(text, { text = it; result = null }, tr("A message to try"), Icons.Outlined.Edit, lines = 3)
        Picker(tr("As for"), Icons.Outlined.Memory, model, mapOf("" to tr("The server's usual filter")) + models.associateWith { it }) { model = it; result = null }
        MainButton(tr("What is hidden?"), Icons.Outlined.VisibilityOff, enabled = text.isNotBlank() && !remote.busy) { remote.act { result = Privacy.hide(http, text, model) } }
        result?.let {
            Tray(if (it.stopped) tr("This message would be stopped") else if (it.kinds.isEmpty()) tr("Nothing is hidden") else tr("What the model would see")) {
                if (!it.stopped) Text(it.text)
                if (it.kinds.isNotEmpty()) Hint(tr("Found: {}", it.kinds.joinToString(", ")))
            }
        }
    }
}
