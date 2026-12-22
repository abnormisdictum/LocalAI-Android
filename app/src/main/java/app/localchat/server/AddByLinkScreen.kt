package app.localchat.server

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextOverflow
import app.localchat.chat.finish
import app.localchat.core.Http
import app.localchat.core.start
import app.localchat.core.tr
import app.localchat.ui.Choice
import app.localchat.ui.Field
import app.localchat.ui.Hint
import app.localchat.ui.MainButton
import app.localchat.ui.Panel
import app.localchat.ui.Section
import app.localchat.ui.SideButton
import app.localchat.ui.Stack
import app.localchat.ui.Tray
import app.localchat.ui.amount
import app.localchat.ui.rememberRemote
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

/** Adds a model from an address: the server looks at what is there, and downloads it. */
@Composable
fun AddByLinkScreen(http: Http, start: String, onAdded: () -> Unit, onBack: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(start) }
    var link by rememberSaveable { mutableStateOf(start) }
    val remote = rememberRemote { link.takeIf { it.isNotEmpty() && Adding.canLook(it) }?.let { Adding.look(http, it) } }
    var variant by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var engine by rememberSaveable { mutableStateOf("") }
    var about by rememberSaveable { mutableStateOf("") }
    var engines by remember { mutableStateOf(emptyList<String>()) }
    Section(tr("Add by link"), onBack, remote) {
        Stack {
            Field(text, { text = it }, tr("Link"), Icons.Outlined.Link)
            Hint(tr("From Hugging Face, Ollama, an OCI registry, or the address of a file."))
            val typed = Adding.link(text)
            if (typed != link && typed.isNotEmpty()) SideButton(if (Adding.canLook(typed)) tr("Look at it") else tr("Use it"), Icons.Outlined.Search, enabled = !remote.busy) { link = typed; variant = ""; remote.reload() }
            val found = remote.data?.takeIf { it.link == link }
            if (found != null) FoundCard(found, variant) { variant = it }
            if (link.isEmpty() || typed != link || (found == null && Adding.canLook(link))) return@Stack
            Panel(tr("More settings"), Icons.Outlined.Tune, tr("Name, engine, description"), startOpen = engines.isNotEmpty()) {
                Field(name, { name = it }, tr("Name"), Icons.Outlined.Badge)
                if (engines.isEmpty()) Field(engine, { engine = it }, tr("Engine"), Icons.Outlined.Settings) else Choice(tr("Engine"), engines.map { it to it }, engine, { engine = it })
                Field(about, { about = it }, tr("Description"), Icons.Outlined.Description, lines = 2)
            }
            MainButton(tr("Import"), Icons.Outlined.Download, enabled = !remote.busy) {
                remote.finish {
                    try {
                        Adding.add(http, link, variant, name, engine, about)
                    } catch (many: ManyEngines) {
                        engines = many.engines
                        throw many
                    }
                    onAdded()
                }
            }
            Hint(tr("Your server downloads it. This phone downloads nothing."))
        }
    }
}

@Composable
private fun FoundCard(found: Offered, variant: String, onPick: (String) -> Unit) = Tray(tr("Found")) {
    Text(found.title, style = MaterialTheme.typography.titleMedium)
    Hint(listOf(found.engine, found.license, if (found.memory > 0) tr("needs {}", amount(found.memory)) else "", if (found.installed) tr("already installed") else "").filter(String::isNotEmpty).joinToString(" · "))
    if (found.about.isNotEmpty()) Text(found.about, maxLines = 4, overflow = TextOverflow.Ellipsis)
    if (found.gated) Text(tr("Its makers ask you to accept their terms first, and your server needs a key for it."))
    if (found.trouble.isNotEmpty()) Text(found.trouble, color = MaterialTheme.colorScheme.error)
    val named = found.variants.filter { it.keep.isNotEmpty() }
    if (named.isNotEmpty()) Choice(tr("Size and quality"), named.map { it.keep to it.label + if (it.bytes > 0) " · ${amount(it.bytes)}" else "" }, variant.ifEmpty { (named.find(Variant::best) ?: named.first()).keep }, onPick)
}
