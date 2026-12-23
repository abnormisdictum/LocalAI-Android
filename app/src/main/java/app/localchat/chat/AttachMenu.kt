package app.localchat.chat

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.localchat.core.tr
import app.localchat.ui.Hint
import app.localchat.ui.Item
import java.io.File

/**
 * Adding to a message: photos and videos, a new photo, any file, or a voice note. Each uses
 * Android's own picker or camera app, so the app needs no permission to see your files; only a
 * voice note asks for the microphone, the first time.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttachMenu(onAdd: (PendingFile) -> Unit, onVoice: () -> Unit, onTools: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val resolver = context.contentResolver
    val picked = { uris: List<Uri> -> onDismiss(); uris.forEach { onAdd(resolver.pending(it)) } }
    val media = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(), picked)
    val documents = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), picked)
    var photo by remember { mutableStateOf<File?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        onDismiss()
        photo?.let { file ->
            if (taken && file.length() > 0) onAdd(PendingFile(uri(context, file), file.name, "image/jpeg", file.length(), temporary = file)) else file.delete()
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(tr("Add to your message"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tile(tr("Photos"), Icons.Outlined.PhotoLibrary, Modifier.weight(1f)) {
                    media.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                }
                Tile(tr("Camera"), Icons.Outlined.PhotoCamera, Modifier.weight(1f)) {
                    val file = File(outbox(context.cacheDir), "Photo ${stamp()}.jpg").also { photo = it }
                    runCatching { camera.launch(uri(context, file)) }.onFailure { onDismiss() } // no camera app
                }
                Tile(tr("Files"), Icons.Outlined.Folder, Modifier.weight(1f)) { documents.launch(arrayOf("*/*")) }
                Tile(tr("Voice note"), Icons.Outlined.Mic, Modifier.weight(1f)) { onDismiss(); onVoice() }
            }
            Hint(tr("Photos covers pictures and videos. Files go to the chat's folder on your server; nothing is kept on this phone."))
            Item(tr("What this chat can use"), Icons.Outlined.Tune, tr("Tools, skills, helpers and phone"), onClick = { onDismiss(); onTools() }) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null) }
        }
    }
}

/** A file of the outbox as the camera app may write it: shared for that one request only. */
private fun uri(context: Context, file: File): Uri = FileProvider.getUriForFile(context, context.packageName + ".outbox", file)

@Composable
private fun Tile(label: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) = Surface(
    onClick = onClick,
    shape = RoundedCornerShape(18.dp),
    color = MaterialTheme.colorScheme.surfaceContainerHighest,
    modifier = modifier.height(92.dp),
) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) { Icon(icon, null, Modifier.padding(11.dp).size(22.dp)) }
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}
