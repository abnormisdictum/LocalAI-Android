package app.localchat.talk

import android.os.SystemClock
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Hexagon
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.chat.AskCard
import app.localchat.chat.Replies
import app.localchat.core.Branding
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.tr
import app.localchat.core.webPage
import app.localchat.talk.Talk.Phase
import app.localchat.ui.BrandLogo
import app.localchat.ui.Hint
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.delay

/**
 * The talk sheet: what it is doing at the moment, what was heard, the reply as it is written and then read aloud, and
 * buttons to stop, to quieten the voice, or to close. Talk threads are read in the app's side panel.
 */
@Composable
fun TalkSheet(talk: Talk, onClose: () -> Unit) {
    // Nothing was said and nothing went wrong: there is nothing to show, so the sheet goes away.
    // Also when the model said goodbye and it was heard: the talk is over (hands-free, as when driving).
    LaunchedEffect(talk.phase) { if (talk.phase == Phase.DONE && talk.problem == null && (talk.heard.isEmpty() || talk.saidGoodbye)) onClose() }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClose),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.navigationBarsPadding().padding(8.dp).fillMaxWidth()
                // Taps on the sheet don't close it; while a reply is read they stop it, when the person chose that.
                .clickable(remember { MutableInteractionSource() }, indication = null) { if (talk.phase == Phase.ANSWERING && talk.tapToInterrupt) talk.interrupt() }
                .animateContentSize(),
        ) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Header(talk)
                if (talk.phase == Phase.THINKING || talk.phase == Phase.ANSWERING || talk.reply.isNotEmpty()) Answer(talk) else Listening(talk)
                talk.note?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
                talk.problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                Buttons(talk, onClose)
            }
        }
    }
}

/** The name, the thread the talk is in, and who answers (mockup K): tap to pick an agent or a model. */
@Composable
private fun Header(talk: Talk) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    BrandLogo(Branding(), 28.dp)
    Column(Modifier.weight(1f)) {
        Text("LocalAI", style = MaterialTheme.typography.titleSmall)
        talk.thread?.title?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
    TargetPicker(talk)
}

/** Who answers, as a chip; the list holds the saved agents, then the models, and a pick answers from the next thing said, in this talk and the next ones. */
@Composable
private fun TargetPicker(talk: Talk) = Box {
    var open by remember { mutableStateOf(false) }
    val targets by produceState(emptyList<Target>(), open) { if (open && value.isEmpty()) value = runCatching { talk.targets() }.getOrDefault(emptyList()) }
    AssistChip(
        onClick = { open = true },
        label = { Text(talk.target.label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp)) },
        leadingIcon = { Icon(if (talk.target.isAgent) Icons.Outlined.SmartToy else Icons.Outlined.Hexagon, null, Modifier.size(16.dp)) },
        trailingIcon = { Icon(Icons.Filled.ArrowDropDown, tr("Choose who answers"), Modifier.size(18.dp)) },
    )
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        if (targets.isEmpty()) DropdownMenuItem(text = { Text(tr("Loading…")) }, onClick = {}, enabled = false)
        targets.groupBy { it.isAgent }.toSortedMap(compareBy { !it }).forEach { (agents, group) ->
            Text(if (agents) "AGENTS" else "MODELS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            group.forEach { target ->
                DropdownMenuItem(
                    text = { Text(target.label) },
                    leadingIcon = { if (target == talk.target) Icon(Icons.Filled.Check, null) },
                    trailingIcon = { if (target.isAgent && target.model.isNotBlank()) Text(target.model, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    onClick = { talk.choose(target); open = false },
                )
            }
        }
    }
}

/** Mockup A: the breathing microphone while listening, and the words once heard. */
@Composable
private fun Listening(talk: Talk) = Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
    val listening = talk.phase == Phase.LISTENING || talk.phase == Phase.STARTING
    val breath by rememberInfiniteTransition(label = "breath").animateFloat(1f, if (listening) 1.12f else 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "scale")
    Box(Modifier.size(96.dp).scale(breath).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
        Box(Modifier.size(64.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Mic, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(28.dp))
        }
    }
    Text(
        when (talk.phase) {
            Phase.STARTING -> tr("Getting ready…")
            Phase.LISTENING -> tr("Listening…")
            else -> tr("Tap Talk to say something else.")
        },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (talk.heard.isNotEmpty()) Text(talk.heard, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    if (talk.phase == Phase.LISTENING) Hint(tr("Stop talking and it sends by itself."))
}

/** The person's words as a bubble, then the reply, with what the talk is doing: large until there are words, a line under them after. */
@Composable
private fun Answer(talk: Talk) = Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    val reply = Spoken.shown(talk.reply)
    if (talk.heard.isNotEmpty()) Surface(shape = RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.align(Alignment.End).padding(start = 48.dp)) {
        Text(talk.heard, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
    }
    if (reply.isNotEmpty()) Text(
        reply,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState(), reverseScrolling = true),
    )
    talk.doing?.let { if (reply.isEmpty() && it.waits) Waiting(it, talk) else DoingRow(it, talk) }
    talk.asks.forEach { ask ->
        AskCard(ask, talk.connection.webPage(Page(Place.CHAT, talk.thread?.id.orEmpty()).web.orEmpty()).orEmpty(), onYes = { talk.decide(ask, yes = true) }, onNo = { talk.decide(ask, yes = false) }, onReply = { talk.decide(ask, it) })
    }
    if (talk.phase == Phase.ANSWERING) Hint(
        when {
            talk.tapToInterrupt && talk.talkOver -> tr("Tap anywhere or talk to interrupt.")
            talk.tapToInterrupt -> tr("Tap anywhere to interrupt.")
            talk.talkOver -> tr("Talk to interrupt. It listens again when it is done.")
            else -> tr("It listens again when it is done.")
        },
    )
}

/** What the talk is doing, large enough to see at arm's length: moving dots in a circle that ripples, the words for it under them. */
@Composable
private fun Waiting(doing: Doing, talk: Talk) = Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
    val moving = rememberInfiniteTransition(label = "waiting")
    val ripple by moving.animateFloat(0f, 1f, infiniteRepeatable(tween(1_800)), label = "ripple")
    val turn by moving.animateFloat(0f, 1f, infiniteRepeatable(tween(1_200, easing = LinearEasing)), label = "dots")
    val halo = MaterialTheme.colorScheme.primaryContainer
    val dots = MaterialTheme.colorScheme.onPrimary
    Box(Modifier.size(96.dp).drawBehind { drawCircle(halo, radius = size.minDimension / 2 * (1 + 0.3f * ripple), alpha = 0.7f * (1 - ripple)) }.background(halo, CircleShape), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(64.dp).background(MaterialTheme.colorScheme.primary, CircleShape)) {
            repeat(3) { dot ->
                val lift = sin(2 * PI * (turn - dot * 0.14f)).toFloat().coerceAtLeast(0f)
                drawCircle(dots, radius = 5.dp.toPx(), center = center + Offset((dot - 1) * 16.dp.toPx(), -6.dp.toPx() * lift))
            }
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(doing.label, style = MaterialTheme.typography.titleMedium)
        // The line stays when there is nothing to add, so the sheet doesn't jump.
        Text(listOfNotNull(doing.detail(talk.advanced), waited(doing, talk)).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/** What the talk is doing, in a line under the reply's words. */
@Composable
private fun DoingRow(doing: Doing, talk: Talk) = Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
    Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        when (doing) {
            Doing.Listening -> Icon(Icons.Outlined.Mic, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Doing.Reading -> Bars()
            else -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        Column {
            Text(listOfNotNull(doing.label, waited(doing, talk)).joinToString(" · "), style = MaterialTheme.typography.titleSmall)
            doing.detail(talk.advanced)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/** How long the person has waited since they spoke, such as "8s", while the model thinks; null when that isn't worth showing. */
@Composable
private fun waited(doing: Doing, talk: Talk): String? {
    val now by produceState(SystemClock.elapsedRealtime(), talk.askedAt) {
        while (true) {
            value = SystemClock.elapsedRealtime()
            delay(1_000)
        }
    }
    return if (doing.timed) Replies.duration((now - talk.askedAt).coerceAtLeast(0)) else null
}

/** Bars that move like a voice. */
@Composable
private fun Bars() {
    val turn by rememberInfiniteTransition(label = "bars").animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "turn")
    val color = MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(20.dp)) {
        repeat(4) { bar ->
            val height = size.height * (0.6f + 0.4f * sin(2 * PI * (turn + bar * 0.3f)).toFloat())
            drawRoundRect(color, Offset(size.width * (bar + 0.2f) / 4, (size.height - height) / 2), Size(size.width * 0.15f, height), CornerRadius(size.width))
        }
    }
}

/** The main action of the moment, in the middle, and close. */
@Composable
private fun Buttons(talk: Talk, onClose: () -> Unit) = Box(Modifier.fillMaxWidth()) {
    Box(Modifier.align(Alignment.Center)) { MainAction(talk) }
    FilledTonalIconButton(onClick = onClose, modifier = Modifier.size(48.dp).align(Alignment.CenterEnd)) { Icon(Icons.Outlined.Close, tr("Close")) }
}

/** Quiet while a reply is read, Talk once the talk is done, otherwise Stop. */
@Composable
private fun MainAction(talk: Talk) {
    when (talk.phase) {
        Phase.ANSWERING -> FilledTonalButton(onClick = talk::quiet) { Icon(Icons.AutoMirrored.Outlined.VolumeOff, null); Text(tr("Quiet"), Modifier.padding(start = 8.dp)) }
        Phase.DONE -> FilledTonalButton(onClick = talk::start) { Icon(Icons.Outlined.Mic, null); Text(tr("Talk"), Modifier.padding(start = 8.dp)) }
        else -> FilledTonalButton(onClick = talk::stop) { Icon(Icons.Outlined.Stop, null); Text(tr("Stop"), Modifier.padding(start = 8.dp)) }
    }
}
