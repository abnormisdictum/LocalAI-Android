package app.localchat.chat

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.localchat.AppViewModel
import app.localchat.core.start
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.inbox.asks
import app.localchat.talk.Spoken
import app.localchat.talk.Talk
import app.localchat.talk.Talk.Phase
import app.localchat.talk.TalkStore
import app.localchat.ui.AppTheme
import kotlinx.coroutines.launch

/** A spoken conversation in the open chat [id]: it listens, answers aloud, and all of it is in the chat. Always dark, as a call is. */
@Composable
fun LiveScreen(vm: AppViewModel, id: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val talk = remember(id) {
        Talk(context.applicationContext, scope, id, chatSpeech(TalkStore.of(context).load(), vm.session.config).copy(serverUrl = vm.session.config.baseUrl, apiKey = vm.session.config.apiKey, headers = vm.session.config.headers, awayUrl = vm.session.config.away, model = "", agentId = "", keepGoing = true))
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) talk.start() else onBack() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { talk.show(context.contentResolver.pending(it).upload(context.contentResolver)) } }
    DisposableEffect(talk) {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) talk.start() else ask.launch(Manifest.permission.RECORD_AUDIO)
        onDispose { talk.stop() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { talk.stop() } // listening never goes on out of sight
    LaunchedEffect(talk.saidGoodbye) { if (talk.saidGoodbye) onBack() }
    BackHandler(onBack = onBack)
    val resting = talk.phase == Talk.Phase.DONE
    LightBarIcons()
    AppTheme(vm.session.branding.accentLight, vm.session.branding.accentDark, dark = true) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(vm.conversation.current?.title.orEmpty().ifBlank { tr("New chat") }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(vm.conversation.current?.model ?: vm.session.config.model, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = onBack) { Icon(Icons.Outlined.Close, tr("Close")) }
                }
                Spacer(Modifier.weight(1f))
                Orb(talk.level.takeIf { talk.phase == Talk.Phase.LISTENING && !talk.muted } ?: 0f) { if (resting) talk.start() else talk.interrupt() }
                Text(
                    when {
                        resting -> tr("Tap to talk")
                        talk.muted && talk.phase == Talk.Phase.LISTENING -> tr("Microphone off")
                        else -> talk.doing?.label ?: tr("Starting")
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
                Column(Modifier.weight(2f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (talk.heard.isNotEmpty()) Text("“${talk.heard}”", Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    if (talk.reply.isNotEmpty()) Text(Spoken.text(talk.reply), Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                    listOfNotNull(talk.problem, talk.note, tr("Something waits for your answer: say yes or no, or answer it in the chat.").takeIf { talk.asks.isNotEmpty() }).forEach { Text(it, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall) }
                }
                Text(tr("Your words and the answers are saved in this chat.") + " " + if (talk.talkOver) tr("Speak while it talks to interrupt.") else tr("Tap the circle to interrupt."), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    val colours = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest, contentColor = MaterialTheme.colorScheme.onSurface)
                    FilledIconButton(onClick = { talk.muted = !talk.muted }, Modifier.size(56.dp), colors = colours) { if (talk.muted) Icon(Icons.Outlined.MicOff, tr("Turn the microphone on")) else Icon(Icons.Outlined.Mic, tr("Turn the microphone off")) }
                    FilledIconButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Modifier.size(56.dp), colors = colours) { Icon(Icons.Outlined.Image, tr("Show it a picture")) }
                    FilledIconButton(onClick = onBack, Modifier.size(56.dp), colors = colours) { Icon(Icons.AutoMirrored.Outlined.Chat, tr("Go on in writing")) }
                    FilledIconButton(onClick = onBack, Modifier.size(56.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer)) { Icon(Icons.Outlined.Close, tr("End the talk")) }
                }
            }
        }
    }
}

/** Light icons in the phone's own bars while this is shown, whatever look the phone has. */
@Composable
private fun LightBarIcons() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        val before = bars.isAppearanceLightStatusBars to bars.isAppearanceLightNavigationBars
        bars.isAppearanceLightStatusBars = false
        bars.isAppearanceLightNavigationBars = false
        onDispose {
            bars.isAppearanceLightStatusBars = before.first
            bars.isAppearanceLightNavigationBars = before.second
        }
    }
}

/** Three circles that grow with the [level] of what is heard. */
@Composable
private fun Orb(level: Float, onClick: () -> Unit) {
    val size by animateFloatAsState(0.75f + 0.25f * level, label = "level")
    val colour = MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(200.dp).clip(CircleShape).clickable(onClickLabel = tr("Talk or interrupt"), onClick = onClick).semantics { contentDescription = tr("Talk") }) {
        listOf(1f to 0.2f, 0.72f to 0.45f, 0.45f to 1f).forEach { (part, alpha) -> drawCircle(colour.copy(alpha = alpha), this.size.minDimension / 2 * part * size) }
    }
}
