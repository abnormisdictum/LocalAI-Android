package app.localchat.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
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
import androidx.compose.runtime.setValue
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Hexagon
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.Branding
import app.localchat.voice.Talk
import app.localchat.voice.Target
import app.localchat.voice.Talk.Phase

/**
 * The talk sheet (mockups A and B): what was heard, the reply as it is written and then read aloud, and
 * buttons to stop, to quieten the voice, to carry on in the app, or to close.
 */
@Composable
fun TalkSheet(talk: Talk, onOpen: () -> Unit, onClose: () -> Unit) {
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
                if (talk.phase == Phase.ANSWERING || talk.reply.isNotEmpty()) Answer(talk) else Listening(talk)
                talk.note?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
                talk.problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                Buttons(talk, onOpen, onClose)
            }
        }
    }
}

/** The name, the chat the talk is saved in, and who answers (mockup K): tap to pick an agent or a model. */
@Composable
private fun Header(talk: Talk) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    BrandLogo(Branding(), 28.dp)
    Column(Modifier.weight(1f)) {
        Text("LocalAI", style = MaterialTheme.typography.titleSmall)
        val where = talk.chat?.let { chat ->
            if (chat.id == talk.continuing?.id) "Continuing “${chat.title.ifBlank { "this chat" }}”" else chat.title.takeIf(String::isNotBlank)?.let { "Voice · $it" }
        }
        where?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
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
        trailingIcon = { Icon(Icons.Filled.ArrowDropDown, "Choose who answers", Modifier.size(18.dp)) },
    )
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        if (targets.isEmpty()) DropdownMenuItem(text = { Text("Loading…") }, onClick = {}, enabled = false)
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
            Phase.STARTING -> "Getting ready…"
            Phase.LISTENING -> "Listening…"
            Phase.THINKING -> "Working it out…"
            else -> "Tap Talk to say something else."
        },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (talk.heard.isNotEmpty()) Text(talk.heard, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    if (talk.phase == Phase.LISTENING) Hint("Stop talking and it sends by itself.")
}

/** Mockup B: the person's words as a bubble, then the reply. */
@Composable
private fun Answer(talk: Talk) = Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    Surface(shape = RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.align(Alignment.End).padding(start = 48.dp)) {
        Text(talk.heard, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
    }
    Text(
        talk.reply.ifEmpty { "…" },
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState(), reverseScrolling = true),
    )
    if (talk.phase == Phase.ANSWERING) Hint(
        when {
            talk.tapToInterrupt && talk.talkOver -> "Tap anywhere or talk to interrupt."
            talk.tapToInterrupt -> "Tap anywhere to interrupt."
            talk.talkOver -> "Talk to interrupt. It listens again when it is done."
            else -> "It listens again when it is done."
        },
    )
}

/** Type instead (open the chat in the app), the main action of the moment, and close. */
@Composable
private fun Buttons(talk: Talk, onOpen: () -> Unit, onClose: () -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
    FilledTonalIconButton(onClick = onOpen, modifier = Modifier.size(48.dp)) { Icon(Icons.Outlined.Keyboard, "Type instead") }
    when (talk.phase) {
        Phase.ANSWERING -> FilledTonalButton(onClick = talk::quiet) { Icon(Icons.AutoMirrored.Outlined.VolumeOff, null); Text("Quiet", Modifier.padding(start = 8.dp)) }
        Phase.DONE -> FilledTonalButton(onClick = talk::start) { Icon(Icons.Outlined.Mic, null); Text("Talk", Modifier.padding(start = 8.dp)) }
        else -> FilledTonalButton(onClick = talk::stop) { Icon(Icons.Outlined.Stop, null); Text("Stop", Modifier.padding(start = 8.dp)) }
    }
    FilledTonalIconButton(onClick = onClose, modifier = Modifier.size(48.dp)) { Icon(Icons.Outlined.Close, "Close") }
}
