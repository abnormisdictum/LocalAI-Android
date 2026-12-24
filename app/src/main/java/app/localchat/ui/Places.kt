package app.localchat.ui

import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import app.localchat.core.Place
import app.localchat.core.tr

/** A page the side panel leads to; the chats themselves are listed under these. */
class Destination(val place: Place, val label: String, val icon: ImageVector)

val DESTINATIONS get() = listOf(
    Destination(Place.CREATE, tr("Create"), Icons.Outlined.AutoAwesome),
    Destination(Place.LIBRARY, tr("Library"), Icons.Outlined.CollectionsBookmark),
    Destination(Place.AGENTS, tr("Agents"), Icons.Outlined.SmartToy),
    Destination(Place.MORE, tr("More"), Icons.Outlined.GridView),
)

/** Whether there is room for the side panel beside every page, as on a tablet. */
val hasPanel @Composable get() = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.toSize().toDpSize() }.let { it.width >= 840.dp && it.height >= 480.dp }

/** Lines longer than this are hard to read, so the content of a wide page stays in its middle. */
val PAGE_WIDTH = 720.dp

/** The way to the side panel while it is closed: how much is [news] there, and how to [open] it. */
class Menu(val news: Int, val open: () -> Unit)

/** For the main pages' ☰; null where the side panel always shows. */
val LocalMenu = compositionLocalOf<Menu?> { null }

/** The ☰ of a main page, with the number of news at its corner; nothing where the side panel always shows. */
@Composable
fun MenuButton() {
    val menu = LocalMenu.current ?: return
    IconButton(onClick = menu.open) {
        BadgedBox(badge = { if (menu.news > 0) CountBadge(menu.news) }) { Icon(Icons.Filled.Menu, tr("Open navigation")) }
    }
}
