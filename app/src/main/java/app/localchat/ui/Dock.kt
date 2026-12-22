package app.localchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Close
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/** A place the dock leads to: its screen, label and icon. */
class Destination(val screen: String, val label: String, val icon: ImageVector)

/** The floating bar of the main places, with the current one highlighted and [news], how much is new, on More. */
@Composable
fun Dock(current: String, news: Int, onGo: (String) -> Unit) = Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), Alignment.Center) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp,
        modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
    ) {
        Row(Modifier.padding(6.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Screens.dock.filter { LocalAccess.current.shows(it.screen) }.forEach { place -> DockItem(place, place.screen == current, news.at(place), Modifier.weight(1f)) { onGo(place.screen) } }
        }
    }
}

/**
 * The dock folded into one round button, beside the message box of an open chat. Tapped, the places
 * open above it; a place, the × or a tap anywhere else folds it again. [open] is held by the screen,
 * which dims itself behind the open dock.
 */
@Composable
fun FoldedDock(current: String, news: Int, open: Boolean, onOpen: (Boolean) -> Unit, onGo: (String) -> Unit) = Box {
    DockButton(open = false, news) { onOpen(true) }
    if (open) {
        Popup(alignment = Alignment.BottomEnd, onDismissRequest = { onOpen(false) }, properties = PopupProperties(focusable = true)) {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Screens.dock.filter { LocalAccess.current.shows(it.screen) }.forEach { place ->
                    FoldedItem(place, place.screen == current, news.at(place)) { onOpen(false); onGo(place.screen) }
                }
                DockButton(open = true, news = 0) { onOpen(false) }
            }
        }
    }
}

/** The news of the place that has any: they are in the inbox, behind More. */
private fun Int.at(place: Destination) = if (place.screen == Screens.MORE) this else 0

/** [icon] with the number of [news] at its corner, when there are any. */
@Composable
private fun Marked(news: Int, icon: @Composable () -> Unit) = BadgedBox(badge = { if (news > 0) CountBadge(news) }) { icon() }

@Composable
private fun DockButton(open: Boolean, news: Int, onClick: () -> Unit) = Surface(
    onClick = onClick,
    shape = CircleShape,
    color = if (open) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
    shadowElevation = 2.dp,
    modifier = Modifier.size(56.dp),
) {
    Box(contentAlignment = Alignment.Center) {
        Marked(news) { Icon(if (open) Icons.Outlined.Close else Icons.Outlined.Apps, if (open) "Close navigation" else "Open navigation") }
    }
}

/** One place of the open dock: its name on a pill, then its round icon, lined up above the button. */
@Composable
private fun FoldedItem(place: Destination, selected: Boolean, news: Int, onClick: () -> Unit) = Row(
    Modifier.clip(CircleShape).selectable(selected, onClick = onClick, role = Role.Tab).padding(end = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Text(place.label, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge)
    }
    Surface(shape = CircleShape, color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh) {
        Box(Modifier.padding(12.dp)) { Marked(news) { Icon(place.icon, null, Modifier.size(24.dp)) } }
    }
}

@Composable
private fun DockItem(place: Destination, selected: Boolean, news: Int, modifier: Modifier, onClick: () -> Unit) {
    val tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier
            .clip(CircleShape)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .selectable(selected, onClick = onClick, role = Role.Tab)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Marked(news) { Icon(place.icon, null, tint = tint) }
        Text(place.label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
    }
}
