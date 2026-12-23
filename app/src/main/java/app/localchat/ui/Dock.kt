package app.localchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import app.localchat.core.Branding
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.tr

/** A place the dock leads to. */
private class Destination(val place: Place, val label: String, val icon: ImageVector)

private val DOCK get() = listOf(
    Destination(Place.CHAT, tr("Chat"), Icons.AutoMirrored.Outlined.Chat),
    Destination(Place.CREATE, tr("Create"), Icons.Outlined.AutoAwesome),
    Destination(Place.LIBRARY, tr("Library"), Icons.Outlined.CollectionsBookmark),
    Destination(Place.AGENTS, tr("Agents"), Icons.Outlined.SmartToy),
    Destination(Place.MORE, tr("More"), Icons.Outlined.GridView),
)

/** Whether the window is wide enough for the main places to stand at its side ([Rail]) instead of in the dock: a tablet, or a phone held sideways. */
val hasRail @Composable get() = window().width >= 600.dp

/** Whether there is room for the list of chats beside the open one as well. */
val hasPanel @Composable get() = window().let { it.width >= 840.dp && it.height >= 480.dp }

@Composable
private fun window() = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.toSize().toDpSize() }

/** Lines longer than this are hard to read, so the content of a wide page stays in its middle. */
val PAGE_WIDTH = 720.dp

/** The main places down the side of a wide window, under the server's [branding] where there is room. */
@Composable
fun Rail(branding: Branding, current: Place, news: Int, onGo: (Page) -> Unit) = Column(
    Modifier.fillMaxHeight().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
        .verticalScroll(rememberScrollState()).selectableGroup().width(80.dp).padding(vertical = 12.dp),
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    if (hasPanel) Box(Modifier.padding(bottom = 16.dp)) { BrandLogo(branding, 44.dp) }
    val touch = LocalHapticFeedback.current
    DOCK.filter { it.place.opensFor(LocalAccess.current) }.forEach { place ->
        NavigationRailItem(
            place.place == current, onClick = { touch.performHapticFeedback(HapticFeedbackType.SegmentTick); onGo(Page(place.place)) },
            icon = { Marked(news.at(place)) { Icon(place.icon, null) } }, label = { Text(place.label, maxLines = 1) },
            colors = NavigationRailItemDefaults.colors(selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer, indicatorColor = MaterialTheme.colorScheme.primaryContainer),
        )
    }
}

/** The floating bar of the main places, with the current one highlighted and [news], how much is new, on More. */
@Composable
fun Dock(current: Place, news: Int, onGo: (Page) -> Unit) = Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), Alignment.Center) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp,
        modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
    ) {
        Row(Modifier.padding(6.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            DOCK.filter { it.place.opensFor(LocalAccess.current) }.forEach { place -> DockItem(place, place.place == current, news.at(place), Modifier.weight(1f)) { onGo(Page(place.place)) } }
        }
    }
}

/**
 * The dock folded into one round button, beside the message box of an open chat. Tapped, the places
 * open above it; a place, the × or a tap anywhere else folds it again. [open] is held by the screen,
 * which dims itself behind the open dock.
 */
@Composable
fun FoldedDock(current: Place, news: Int, open: Boolean, onOpen: (Boolean) -> Unit, onGo: (Page) -> Unit) = Box {
    DockButton(open = false, news) { onOpen(true) }
    if (open) {
        Popup(alignment = Alignment.BottomEnd, onDismissRequest = { onOpen(false) }, properties = PopupProperties(focusable = true)) {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DOCK.filter { it.place.opensFor(LocalAccess.current) }.forEach { place ->
                    FoldedItem(place, place.place == current, news.at(place)) { onOpen(false); onGo(Page(place.place)) }
                }
                DockButton(open = true, news = 0) { onOpen(false) }
            }
        }
    }
}

/** The news of the place that has any: they are in the inbox, behind More. */
private fun Int.at(place: Destination) = if (place.place == Place.MORE) this else 0

/** [icon] with the number of [news] at its corner, when there are any. The number grows with the phone's text only as far as the button has room. */
@Composable
private fun Marked(news: Int, icon: @Composable () -> Unit) = BadgedBox(badge = {
    val density = LocalDensity.current
    if (news > 0) CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.2f))) { CountBadge(news) }
}) { icon() }

@Composable
private fun DockButton(open: Boolean, news: Int, onClick: () -> Unit) = Surface(
    onClick = onClick,
    shape = CircleShape,
    color = if (open) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
    shadowElevation = 2.dp,
    modifier = Modifier.size(52.dp), // as tall as the message box beside it
) {
    Box(contentAlignment = Alignment.Center) {
        Marked(news) { Icon(if (open) Icons.Outlined.Close else Icons.Outlined.Apps, if (open) tr("Close navigation") else tr("Open navigation")) }
    }
}

/** One place of the open dock: its name on a pill, then its round icon, lined up above the button. */
@Composable
private fun FoldedItem(place: Destination, selected: Boolean, news: Int, onClick: () -> Unit) = Row(
    Modifier.clip(CircleShape).selectable(selected, onClick = onClick, role = Role.Tab).padding(end = 2.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Text(place.label, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge)
    }
    Surface(shape = CircleShape, color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh) {
        Box(Modifier.padding(12.dp)) { Marked(news) { Icon(place.icon, null, Modifier.size(24.dp)) } }
    }
}

@Composable
private fun DockItem(place: Destination, selected: Boolean, news: Int, modifier: Modifier, onClick: () -> Unit) {
    val tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    val touch = LocalHapticFeedback.current
    Column(
        modifier
            .clip(RoundedCornerShape(20.dp)) // rounder corners would cut into a long name
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .selectable(selected, role = Role.Tab) { touch.performHapticFeedback(HapticFeedbackType.SegmentTick); onClick() }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Marked(news) { Icon(place.icon, null, tint = tint) }
        val style = MaterialTheme.typography.labelSmall
        Text(place.label, Modifier.padding(horizontal = 4.dp), style = style, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = style.fontSize))
    }
}
