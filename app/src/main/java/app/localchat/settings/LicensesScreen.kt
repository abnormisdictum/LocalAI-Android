package app.localchat.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.unit.dp
import app.localchat.core.tr
import app.localchat.ui.Hint
import app.localchat.ui.ListHeader
import app.localchat.ui.ListPadding
import app.localchat.ui.PanelRow
import app.localchat.ui.Section
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The open-source licenses: every project the app is built with, grouped, and each one's license texts.
 * Everything shown is inside the app.
 */
@Composable
fun LicensesScreen(onBack: () -> Unit) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var extra by rememberSaveable { mutableStateOf<String?>(null) }
    val notice = Notices.all.firstOrNull { it.name == open }
    when {
        extra == Notices.ENGINE -> EngineNotices(onBack = { extra = null })
        extra != null -> TextPage(notice?.name.orEmpty(), extra!!, onBack = { extra = null })
        notice != null -> NoticePage(notice, onMore = { extra = notice.notices }, onBack = { open = null })
        else -> Section(tr("Open-source licenses"), onBack) {
            LazyColumn(contentPadding = ListPadding) {
                item { Hint(tr("This app is built with the work of these projects. Tap one to read its license. Every text here is inside the app.")) }
                Notices.all.groupBy { it.group }.forEach { (group, notices) ->
                    item(group) { ListHeader(tr(group)) }
                    items(notices, key = { it.name }) { NoticeRow(it) { open = it.name } }
                }
            }
        }
    }
}

/** One project in the list: its name, who made it and its license. */
@Composable
private fun NoticeRow(notice: Notice, onClick: () -> Unit) = ListItem(
    supportingContent = { Text(notice.author) },
    trailingContent = { LicenseChip(notice.license) },
    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    modifier = Modifier.padding(vertical = 3.dp).clip(MaterialTheme.shapes.large).clickable(onClick = onClick),
) { Text(notice.name) }

@Composable
private fun LicenseChip(license: String) = Surface(
    shape = MaterialTheme.shapes.small,
    border = CardDefaults.outlinedCardBorder(),
    color = Color.Transparent,
) { Text(license, Modifier.padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.labelMedium) }

/** One project: its facts and copyright, a way to its own notices if it has them, then its license texts. */
@Composable
private fun NoticePage(notice: Notice, onMore: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val texts by produceState(emptyList<String>(), notice) { value = withContext(Dispatchers.IO) { notice.licenses.map { Notices.text(context, it) } } }
    Section(notice.name, onBack) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Card(shape = MaterialTheme.shapes.extraLarge, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                SelectionContainer {
                    Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Fact(tr("License"), notice.license)
                        if (notice.version.isNotBlank()) Fact(tr("Version"), notice.version)
                        Fact(tr("Source"), notice.source)
                        Text(notice.copyright, style = MaterialTheme.typography.bodyMedium)
                        if (notice.about.isNotBlank()) Hint(notice.about)
                    }
                }
            }
            if (notice.notices.isNotBlank()) {
                val engine = notice.notices == Notices.ENGINE
                PanelRow(
                    if (engine) tr("The engine's own notices") else tr("Its own third-party notices"),
                    if (engine) tr("Every part of the engine and its license, read from the engine inside the app.") else tr("The licenses of the parts it is built with."),
                    Icons.AutoMirrored.Outlined.Notes,
                    onClick = onMore,
                )
            }
            texts.forEach { LicenseText(it) }
        }
    }
}

@Composable
private fun Fact(label: String, value: String) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.bodyMedium)
}

/** A license text as written, in a fixed-width font. */
@Composable
private fun LicenseText(text: String) = OutlinedCard(shape = MaterialTheme.shapes.large) {
    SelectionContainer {
        Text(text, Modifier.padding(14.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
    }
}

/** A further notices file of a project (such as ONNX Runtime's), shown whole. */
@Composable
private fun TextPage(title: String, name: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val text by produceState<String?>(null, name) { value = withContext(Dispatchers.IO) { Notices.text(context, name) } }
    Section(title, onBack) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) { text?.let { LicenseText(it) } }
    }
}

/** The browser engine's own notices page, one card per license, read from the engine inside the app. */
@Composable
private fun EngineNotices(onBack: () -> Unit) {
    val context = LocalContext.current
    val pages by produceState(emptyList<AnnotatedString>()) {
        value = withContext(Dispatchers.IO) { Notices.engine(context).map { AnnotatedString.fromHtml(it) } }
    }
    Section(tr("Browser engine notices"), onBack) {
        LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(pages) { page ->
                OutlinedCard(shape = MaterialTheme.shapes.large) {
                    SelectionContainer { Text(page, Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
}
