package app.localchat.ui

import android.content.ClipData
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.PriorityHigh
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.localchat.core.start
import app.localchat.core.tr
import app.localchat.create.icon
import app.localchat.files.what
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/**
 * The frame every screen shares: a short header with its title, a back arrow or the [dock], actions,
 * an optional floating [button], progress and errors. In a wide window its content stays in the middle,
 * unless it [fills] the page. Pulling the page down loads its [remote] again.
 * The arrow and Android's Back both do [onBack], after asking when there are [edited] fields that
 * weren't saved.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Section(
    title: String,
    onBack: (() -> Unit)? = null,
    remote: Remote<*>? = null,
    dock: (@Composable () -> Unit)? = null,
    edited: Boolean = false,
    fills: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    button: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    var leaving by remember { mutableStateOf(false) }
    val back = onBack?.let { { if (edited) leaving = true else it() } }
    BackHandler(enabled = back != null) { back?.invoke() }
    if (leaving) Confirm(tr("Discard your changes?"), tr("You changed something here and haven't saved it."), tr("Discard"), onConfirm = { leaving = false; onBack?.invoke() }, onDismiss = { leaving = false }, keep = tr("Keep editing"))
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = button,
        bottomBar = { dock?.let { Box(Modifier.navigationBarsPadding()) { it() } } },
        topBar = {
            TopAppBar(
                title = {
                    // The main places have a larger title than the pages below them.
                    val style = if (back == null) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge
                    Text(title, Modifier.semantics { heading() }, style = style, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                navigationIcon = { back?.let { IconButton(onClick = it) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Back")) } } },
                actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        // Fields being filled in are not swept away by a careless pull.
        Pulled(remote, enabled = !edited, Modifier.fillMaxSize().padding(padding)) {
            Column(Modifier.fillMaxSize().then(if (fills) Modifier else Modifier.wrapContentWidth().widthIn(max = PAGE_WIDTH).fillMaxWidth())) {
                remote?.let { Problem(it) }
                content()
            }
        }
    }
}

/** A page whose [remote] is loaded again when it is pulled down, while that is [enabled]; other work of the remote shows as a line at the top that moves nothing. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Pulled(remote: Remote<*>?, enabled: Boolean, modifier: Modifier, page: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val touch = LocalHapticFeedback.current
    val state = rememberPullToRefreshState()
    var pulled by remember { mutableStateOf(false) }
    val reload = {
        touch.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        scope.launch { pulled = true; remote?.reload()?.join(); pulled = false }
        Unit
    }
    Box(modifier.pullToRefresh(pulled, state, enabled = enabled && remote != null, onRefresh = reload)) {
        page()
        if (remote?.busy == true && !pulled) LinearProgressIndicator(Modifier.fillMaxWidth())
        PullToRefreshDefaults.Indicator(state, pulled, Modifier.align(Alignment.TopCenter))
    }
}

/** A screen's main action, floating over its content. Material leaves its words out for screen readers, so they are given again. */
@Composable
fun ActionButton(label: String, icon: ImageVector, onClick: () -> Unit) =
    ExtendedFloatingActionButton(onClick = onClick, icon = { Icon(icon, null) }, text = { Text(label) }, modifier = Modifier.semantics { contentDescription = label })

/** Room left under a list so its last entry is not hidden by a floating button. */
val ListPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp)

/** The progress line and error of a [Remote], with a way to try again when there is nothing to show without it. */
@Composable
fun Status(remote: Remote<*>) {
    if (remote.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    Problem(remote)
}

@Composable
private fun Problem(remote: Remote<*>) = remote.error?.let { ErrorBanner(it, onAction = { remote.reload(); Unit }.takeIf { remote.data == null }) } ?: Unit

/** An error, in the theme's error colours with its icon; [onAction] adds a button, named [action]. */
@Composable
fun ErrorBanner(text: String, action: String = tr("Try again"), onAction: (() -> Unit)? = null) = Surface(
    color = MaterialTheme.colorScheme.errorContainer,
    contentColor = MaterialTheme.colorScheme.onErrorContainer,
    shape = MaterialTheme.shapes.medium,
    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
) {
    ListItem(
        leadingContent = { Icon(Icons.Outlined.ErrorOutline, null) },
        trailingContent = onAction?.let { { TextButton(onClick = it) { Text(action, color = MaterialTheme.colorScheme.onErrorContainer) } } },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) { Text(text, style = MaterialTheme.typography.bodyMedium) }
}

/** A calm note (not an error), such as a browser ad blocker that didn't load; [onAction] adds a button, named [action]. */
@Composable
fun NoticeBanner(text: String, action: String = "", onAction: (() -> Unit)? = null) = Surface(
    color = MaterialTheme.colorScheme.secondaryContainer,
    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    shape = MaterialTheme.shapes.medium,
    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
) {
    ListItem(
        leadingContent = { Icon(Icons.Outlined.Info, null) },
        trailingContent = onAction?.let { { TextButton(onClick = it) { Text(action, color = MaterialTheme.colorScheme.onSecondaryContainer) } } },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) { Text(text, style = MaterialTheme.typography.bodyMedium) }
}

/** One entry of a list: an icon in a [tint]ed circle, a title, an optional detail line and trailing controls. In a [Group] it shares the card with its neighbours. */
@Composable
fun Item(
    title: String,
    icon: ImageVector,
    detail: String = "",
    onClick: (() -> Unit)? = null,
    onHold: (() -> Unit)? = null,
    picked: Boolean = false,
    tint: Tint = meaning(icon),
    trailing: @Composable () -> Unit = {},
) = ListItem(
    supportingContent = detail.takeIf { it.isNotBlank() }?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
    leadingContent = { Badge(if (picked) Icons.Outlined.Check else icon, tint) },
    trailingContent = trailing,
    verticalAlignment = Alignment.CenterVertically,
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    modifier = Modifier
        .tile(if (picked) MaterialTheme.colorScheme.secondaryContainer else Color.Unspecified)
        .then(onClick?.let { Modifier.combinedClickable(onLongClickLabel = tr("Choose several").takeIf { onHold != null }, onLongClick = onHold, onClick = it) } ?: Modifier)
        .then(if (picked) Modifier.semantics { selected = true } else Modifier),
) { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }

/** A card with a header that folds its [content] away when tapped. [summary] says what is inside. */
@Composable
fun Panel(title: String, icon: ImageVector, summary: String = "", startOpen: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable(title) { mutableStateOf(startOpen) }
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "chevron")
    Plate(Modifier.fillMaxWidth().animateContentSize()) {
        ListItem(
            leadingContent = { Badge(icon) },
            supportingContent = summary.takeIf { it.isNotBlank() }?.let { { Text(it) } },
            trailingContent = { Icon(Icons.Filled.ExpandMore, if (open) tr("Fold") else tr("Unfold"), Modifier.rotate(turn)) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.clickable { open = !open },
        ) { Text(title, style = MaterialTheme.typography.titleMedium) }
        if (open) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

/** A row inside a [Panel]: a title with an explanation and a control (or an arrow when [onClick] opens a page). */
@Composable
fun PanelRow(title: String, detail: String, icon: ImageVector? = null, onClick: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) = ListItem(
    leadingContent = icon?.let { { Icon(it, null) } },
    supportingContent = detail.takeIf { it.isNotBlank() }?.let { { Text(it) } },
    trailingContent = { if (onClick != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) else trailing() },
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    modifier = Modifier.tile().then(onClick?.let { Modifier.clickable(onClick = it) } ?: Modifier),
) { Text(title) }

/** A row that is a switch as a whole: tapping it anywhere sets it, and a screen reader reads its [title] with it. One that isn't [free] can't be moved. */
@Composable
fun SwitchRow(title: String, detail: String, icon: ImageVector? = null, on: Boolean, free: Boolean = true, onSet: (Boolean) -> Unit) = ListItem(
    leadingContent = icon?.let { { Icon(it, null) } },
    supportingContent = detail.takeIf { it.isNotBlank() }?.let { { Text(it) } },
    trailingContent = { Switch(on, onCheckedChange = null, enabled = free) },
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    modifier = Modifier.toggle(on, free, onSet),
) { Text(title) }

/** Makes a whole row a switch that is [on]; one that isn't [free] can't be moved. */
@Composable
fun Modifier.toggle(on: Boolean, free: Boolean = true, onSet: (Boolean) -> Unit): Modifier {
    val touch = LocalHapticFeedback.current
    return tile().toggleable(on, enabled = free, role = Role.Switch) {
        touch.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
        onSet(it)
    }
}

/** An icon on a soft circle of its [tint]. */
@Composable
fun Badge(icon: ImageVector, tint: Tint = meaning(icon)) {
    val (behind, front) = tint.pair(MaterialTheme.colorScheme.isDark)
    Icon(icon, null, Modifier.background(behind, CircleShape).padding(8.dp).size(24.dp), tint = front)
}

/** The colour of an icon that says how something is. */
private fun meaning(icon: ImageVector) = when (icon) {
    Icons.Outlined.ErrorOutline, Icons.Outlined.ReportProblem -> Tint.RED
    Icons.Outlined.PriorityHigh -> Tint.CLAY
    Icons.Outlined.CheckCircle -> Tint.GREEN
    else -> Tint.STONE
}

/** What an empty list shows: a large icon and a hint. */
@Composable
fun EmptyState(icon: ImageVector, text: String) = Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Text(text, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A delete icon that asks before deleting [what]. */
@Composable
fun DeleteButton(what: String, onConfirm: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    IconButton(onClick = { asking = true }) { Icon(Icons.Outlined.Delete, tr("Delete {}", what)) }
    if (asking) Confirm(tr("Delete {}?", what), tr("This removes it from the server."), tr("Delete"), onConfirm = { asking = false; onConfirm() }, onDismiss = { asking = false })
}

/** Asks before a change that can't be undone; [keep] names the way out. */
@Composable
fun Confirm(title: String, text: String, action: String, onConfirm: () -> Unit, onDismiss: () -> Unit, keep: String = tr("Cancel")) = AlertDialog(
    onDismissRequest = onDismiss,
    icon = { Icon(Icons.Outlined.ErrorOutline, null) },
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = { TextButton(onClick = onConfirm) { Text(action) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(keep) } },
)

/** A search field that narrows a list as you type. */
@Composable
fun FilterField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) = OutlinedTextField(
    value, onChange,
    placeholder = { Text(label) },
    leadingIcon = { Icon(Icons.Outlined.Search, null) },
    singleLine = true,
    shape = CircleShape,
    modifier = modifier.fillMaxWidth().padding(vertical = 8.dp),
)

/** A small heading inside a list. */
@Composable
fun ListHeader(text: String) = Text(
    text,
    style = MaterialTheme.typography.titleSmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(start = 6.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
)

/** A dialog asking for one line of text, such as a new name; with [suggest], a button fills it in. */
@Composable
fun AskText(
    title: String, label: String, icon: ImageVector, onDone: (String) -> Unit, onDismiss: () -> Unit,
    initial: String = "", action: String = tr("Create"), lines: Int = 1, suggest: (suspend () -> String)? = null,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    var thinking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(icon, null) },
        title = { Text(title) },
        text = {
            OutlinedTextField(
                text, { text = it }, label = { Text(label) }, singleLine = lines == 1, minLines = lines, maxLines = maxOf(lines, 8),
                trailingIcon = suggest?.let { ask ->
                    {
                        if (thinking) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else IconButton(onClick = {
                            thinking = true
                            scope.launch { runCatching { ask() }.getOrNull()?.takeIf(String::isNotEmpty)?.let { text = it }; thinking = false }
                        }) { Icon(Icons.Outlined.AutoAwesome, tr("Suggest a name")) }
                    }
                },
            )
        },
        confirmButton = { TextButton(onClick = { onDone(text.trim()) }, enabled = text.isNotBlank()) { Text(action) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}

/** Chips to pick any number of [options] (value to label); [selected] holds the values picked now, also those the server doesn't offer (any more). */
@Composable
fun MultiPick(label: String, icon: ImageVector, options: Map<String, String>, selected: List<String>, onChange: (List<String>) -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        val gone = selected.filter { it !in options }.associateWith { tr("{} (not on the server now)", it) }
        if (options.isEmpty()) Text(tr("None on the server yet."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (options + gone).forEach { (value, text) ->
                val picked = value in selected
                FilterChip(
                    selected = picked,
                    onClick = { onChange(if (picked) selected - value else selected + value) },
                    label = { Text(text) },
                    leadingIcon = { Icon(if (picked) Icons.Filled.Check else icon, null, Modifier.size(FilterChipDefaults.IconSize)) },
                )
            }
        }
    }

/** A short explanation under a field or group, in the quieter text colour. */
@Composable
fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** A titled group of form fields. */
@Composable
fun FormGroup(title: String, content: @Composable ColumnScope.() -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    content()
}

/** A small round dot; it breathes while [pulsing], for something that is working. */
@Composable
fun Dot(color: Color, pulsing: Boolean, size: Dp = 8.dp, label: String? = null) {
    val glow = if (pulsing) {
        rememberInfiniteTransition(label = "dot").animateFloat(1f, 0.25f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "glow").value
    } else 1f
    Box(Modifier.size(size).alpha(glow).background(color, CircleShape).semantics { label?.let { contentDescription = it } })
}

/** A form field with an icon; [lines] above one makes it a multi-line field. */
@Composable
fun Field(value: String, onChange: (String) -> Unit, label: String, icon: ImageVector, lines: Int = 1) = OutlinedTextField(
    value = value,
    onValueChange = onChange,
    label = { Text(label) },
    leadingIcon = { Icon(icon, null) },
    singleLine = lines == 1,
    minLines = lines,
    modifier = Modifier.fillMaxWidth(),
)

/** A text field that shows dots (keeping line breaks) until the eye icon is tapped. */
@Composable
fun SecretField(state: TextFieldState, label: String, icon: ImageVector, singleLine: Boolean) {
    var shown by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(
        state = state,
        label = { Text(label) },
        leadingIcon = { Icon(icon, null) },
        trailingIcon = {
            IconButton(onClick = { shown = !shown }) {
                Icon(if (shown) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (shown) tr("Hide") else tr("Show"))
            }
        },
        lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(minHeightInLines = 3),
        outputTransformation = if (shown) null else Dots,
        keyboardOptions = KeyboardOptions(keyboardType = if (singleLine) KeyboardType.Password else KeyboardType.Ascii, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Shows every character but line breaks as a dot. */
private val Dots = OutputTransformation {
    (0 until length).filter { charAt(it) != '\n' }.forEach { replace(it, it + 1, "•") }
}

/** A slider for a setting: shows [value], reports each move to [onChange] and the end of a drag to [onDone]. */
@Composable
fun SettingSlider(value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit, steps: Int = 0, onDone: () -> Unit = {}, enabled: Boolean = true, modifier: Modifier = Modifier) {
    val state = remember(range, steps) { SliderState(value, steps, range) }
    SideEffect { state.value = value }
    Slider(state, onValueChange = onChange, modifier = modifier, enabled = enabled, onValueChangeFinished = onDone)
}

/** Puts text on the clipboard; Android 13 and newer confirm it themselves, older ones get a short note. */
@Composable
fun rememberCopy(): (String) -> Unit {
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return { text ->
        scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(tr("Text"), text))) }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(context, tr("Copied"), Toast.LENGTH_SHORT).show()
    }
}

/** Hands text to another app the person picks on Android's own share sheet. */
@Composable
fun rememberShare(): (String) -> Unit {
    val context = LocalContext.current
    return { text -> context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)) }
}

/** A slider that can be left at the model's default with its switch. */
@Composable
fun OptionalSlider(title: String, help: String, value: Double?, range: ClosedFloatingPointRange<Float>, start: Double, onChange: (Double?) -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title + (value?.let { " · %.2f".format(it) } ?: (" · " + tr("default"))), style = MaterialTheme.typography.titleSmall)
                Hint(help)
            }
            Switch(value != null, onCheckedChange = { onChange(if (it) start else null) }, Modifier.semantics { contentDescription = tr("Set {}", title.lowercase()) })
        }
        if (value != null) SettingSlider(value.toFloat(), range, onChange = { onChange(it.toDouble()) })
    }

@Composable
fun NumberField(label: String, value: Int?, onChange: (Int?) -> Unit) = OutlinedTextField(
    value?.toString().orEmpty(), { text -> onChange(text.filter(Char::isDigit).toIntOrNull()) },
    label = { Text(label) },
    singleLine = true,
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    modifier = Modifier.fillMaxWidth(),
)

/** How long a thinking model thinks before it answers: the model's default, off, low, medium or high. */
@Composable
fun EffortChoice(effort: String, onPick: (String) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(tr("Thinking effort"), style = MaterialTheme.typography.titleSmall)
    Hint(tr("How long a thinking model thinks before it answers."))
    val choices = listOf("" to tr("Default"), "none" to tr("Off"), "low" to tr("Low"), "medium" to tr("Medium"), "high" to tr("High"))
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        choices.forEachIndexed { index, (value, label) ->
            SegmentedButton(effort == value, onClick = { onPick(value) }, shape = SegmentedButtonDefaults.itemShape(index, choices.size)) {
                Text(label, maxLines = 1, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
