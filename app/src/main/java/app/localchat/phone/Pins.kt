package app.localchat.phone

import android.content.Context
import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.AddToHomeScreen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import app.localchat.MainActivity
import app.localchat.R
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.tr

/** Icons on the home screen that lead to one thing in the app. */
object Pins {
    /** Asks Android to put [name] on the home screen, leading to [page], or to a new chat with [agent]. */
    fun pin(context: Context, name: String, page: Page? = null, agent: String = "") {
        val open = Intent(context, MainActivity::class.java).setAction(if (agent.isEmpty()) MainActivity.OPEN else MainActivity.NEW_CHAT)
        page?.let { open.putExtra(MainActivity.PAGE, it.write()) }
        if (agent.isNotEmpty()) open.putExtra(MainActivity.AGENT, agent)
        val picture = when {
            agent.isNotEmpty() -> R.drawable.ic_pin_agent
            page?.place == Place.PROJECT -> R.drawable.ic_pin_project
            page?.place == Place.MAKE -> R.drawable.ic_pin_create
            else -> R.drawable.ic_pin_automation
        }
        ShortcutManagerCompat.requestPinShortcut(
            context,
            ShortcutInfoCompat.Builder(context, "pin:$agent:${page?.write()}").setShortLabel(name.ifBlank { "LocalAI" }).setIcon(IconCompat.createWithResource(context, picture)).setIntent(open).build(),
            null,
        )
    }
}

/** A button for a page's title bar that pins it; nothing where the home screen can't. */
@Composable
fun PinButton(name: String, page: Page? = null, agent: String = "") {
    val context = LocalContext.current
    if (remember { ShortcutManagerCompat.isRequestPinShortcutSupported(context) }) IconButton(onClick = { Pins.pin(context, name, page, agent) }) { Icon(Icons.AutoMirrored.Outlined.AddToHomeScreen, tr("Add to home screen")) }
}
