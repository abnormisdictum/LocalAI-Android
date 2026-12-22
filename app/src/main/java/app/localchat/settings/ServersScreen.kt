package app.localchat.settings

import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Badge
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import app.localchat.AppViewModel
import app.localchat.chat.Now
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.Route
import app.localchat.core.ServerConfig
import app.localchat.core.tr
import app.localchat.core.whole
import app.localchat.inbox.answer
import app.localchat.ui.ActionButton
import app.localchat.ui.DeleteButton
import app.localchat.ui.Field
import app.localchat.ui.Hint
import app.localchat.ui.LocalDevMode
import app.localchat.ui.PanelRow
import app.localchat.ui.SecretField
import app.localchat.ui.Section
import app.localchat.ui.Stack
import app.localchat.ui.Tray
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty
import kotlinx.coroutines.delay

/** What the person filled in about a server. The key and the headers are never written to the screen's saved state. */
class ServerFields(start: ServerConfig, val key: TextFieldState, val headers: TextFieldState, private val text: MutableState<List<String>>) {
    private val model = start.model
    var name by at(0)
    var address by at(1)
    var away by at(2)

    val config get() = ServerConfig(address.trim(), key.text.toString().trim(), model, headers.text.toString().trim(), away.trim(), name.trim())

    private fun at(index: Int) = object : ReadWriteProperty<Any?, String> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = text.value[index]

        override fun setValue(thisRef: Any?, property: KProperty<*>, value: String) {
            text.value = text.value.mapIndexed { place, old -> if (place == index) value else old }
        }
    }
}

@Composable
fun rememberServerFields(start: ServerConfig): ServerFields {
    val key = remember { TextFieldState(start.apiKey) }
    val headers = remember { TextFieldState(start.headers) }
    val text = rememberSaveable { mutableStateOf(listOf(start.name, start.baseUrl, start.away)) }
    return remember { ServerFields(start, key, headers, text) }
}

/** The fields of one server; a first one ([whole] false) needs no name and no second address. */
@Composable
fun ServerForm(fields: ServerFields, whole: Boolean) {
    if (whole) Field(fields.name, { fields.name = it }, tr("Name"), Icons.Outlined.Dns)
    AddressField(fields.address, { fields.address = it }, if (whole) tr("Address at home") else tr("Server address"), "https://localai.example.com")
    if (whole) {
        AddressField(fields.away, { fields.away = it }, tr("Address when away (optional)"), "https://ai.example.com")
        Hint(tr("With two addresses, the one at home is tried first, and the other is used when home does not answer."))
    }
    SecretField(fields.key, tr("API key (if your server needs one)"), Icons.Outlined.Key, singleLine = true)
    if (LocalDevMode.current) {
        SecretField(fields.headers, tr("Proxy headers, one \"Name: value\" per line"), Icons.Outlined.Shield, singleLine = false)
        Hint(tr("Sent with every request, for a reverse proxy that checks a header (for example CF-Access-Client-Id, or Authorization: Basic …). A header here replaces one of the same name, the API key's included."))
    }
}

@Composable
fun AddressField(value: String, onChange: (String) -> Unit, label: String, example: String) = OutlinedTextField(
    value, onChange,
    label = { Text(label) },
    placeholder = { Text(example) },
    leadingIcon = { Icon(Icons.Outlined.Link, null) },
    singleLine = true,
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
    modifier = Modifier.fillMaxWidth(),
)

/** Every server the person uses, of which one is in use. */
@Composable
fun ServersScreen(vm: AppViewModel, go: (Page) -> Unit, onBack: () -> Unit) = Section(tr("Servers"), onBack, actions = {
    IconButton(onClick = { go(Page(Place.SERVER, "")) }) { Icon(Icons.Outlined.Add, tr("Add a server")) }
}) {
    val now = vm.session.config
    val using by produceState(Route.now(now), now) { while (true) { value = Route.now(now); delay(2_000) } }
    Stack {
        Tray {
            PanelRow(now.label, tr("In use"), Icons.Outlined.Dns, onClick = { go(Page(Place.SERVER, now.baseUrl)) })
            if (now.away.isNotEmpty()) {
                PanelRow(tr("At home: {}", now.baseUrl), tr("Tried first on every network"), Icons.Outlined.Link) { if (using != now.away) Badge { Text(tr("Now")) } }
                PanelRow(tr("Away: {}", now.away), tr("Used when home does not answer"), Icons.Outlined.Public) { if (using == now.away) Badge { Text(tr("Now")) } }
            }
        }
        vm.session.others.forEach { other ->
            Tray {
                PanelRow(other.config.label, tr("Last used {}", DateUtils.getRelativeTimeSpanString(other.used)), Icons.Outlined.Dns) {
                    Row {
                        FilledTonalButton(onClick = { vm.connect(other.config) }) { Text(tr("Switch")) }
                        DeleteButton(other.config.label) { vm.session.forget(other) }
                    }
                }
            }
        }
        Tray(tr("Add a server")) { PanelRow(tr("Type an address"), tr("You need its address and an API key."), Icons.Outlined.Key, onClick = { go(Page(Place.SERVER, "")) }) }
        Tray(tr("Safety")) { PanelRow(tr("Lock and hide the app"), tr("Fingerprint or face to open"), Icons.Outlined.Lock, onClick = { go(Page(Place.PHONE)) }) }
    }
}

/** The server in use, or a new one, which is then the one in use. */
@Composable
fun ServerScreen(vm: AppViewModel, page: Page, onBack: () -> Unit) {
    val start = if (page.isNew) ServerConfig("", "", "") else vm.session.config
    val fields = rememberServerFields(start)
    Section(if (page.isNew) tr("Add a server") else start.label, onBack, edited = fields.config != start, button = {
        if (fields.config != start && fields.address.isNotBlank()) ActionButton(if (page.isNew) tr("Connect") else tr("Save"), Icons.Outlined.Link) { vm.connect(fields.config, edited = !page.isNew); onBack() }
    }) { Stack { Tray { ServerForm(fields, whole = true) } } }
}
