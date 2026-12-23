package app.localchat.settings

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.localchat.core.Branding
import app.localchat.core.tr
import app.localchat.ui.Section
import app.localchat.ui.SettingSlider
import app.localchat.ui.Stack
import app.localchat.ui.SwitchRow
import app.localchat.ui.Tray
import app.localchat.ui.colour
import app.localchat.ui.isDark
import app.localchat.ui.isLight
import app.localchat.ui.rememberColours

/** The app's look on this phone: light or dark, the main colour, and how large chats are written. */
@Composable
fun AppearanceScreen(branding: Branding, onBack: () -> Unit) {
    val look = Look.of(LocalContext.current)
    Section(tr("Appearance"), onBack) {
        Stack {
            Tray(tr("Theme")) {
                Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Shade.entries.forEach { shade -> Preview(shade.label, rememberColours(branding.accentLight, branding.accentDark, isDark(shade)), shade == look.shade, Modifier.weight(1f)) { look.choose(shade) } }
                }
            }
            Tray(tr("Colour")) {
                val dark = isDark(look.shade)
                val own = colour(if (dark) branding.accentDark else branding.accentLight)
                FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    own?.let { Swatch(tr("Your server's colour"), it, !look.wallpaper && look.accent == null) { look.choose(null) } }
                    Accent.entries.forEach { accent ->
                        val chosen = look.accent ?: Accent.GREEN.takeIf { own == null }
                        Swatch(accent.label, if (dark) accent.dark else accent.light, !look.wallpaper && chosen == accent) { look.choose(accent) }
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) SwitchRow(tr("Colour of my wallpaper"), "", Icons.Outlined.Wallpaper, on = look.wallpaper, onSet = look::useWallpaper)
            }
            Tray(tr("Text size in chats")) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("A", style = MaterialTheme.typography.bodyMedium)
                    SettingSlider(look.text, 0.85f..1.45f, look::size, steps = 3, modifier = Modifier.weight(1f).semantics { contentDescription = tr("Text size in chats") })
                    Text("A", style = MaterialTheme.typography.headlineMedium)
                }
                Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.background) {
                    Reading { Text(tr("This is how the words of your chats will look."), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyLarge) }
                }
            }
        }
    }
}

/** A small chat in [colours], over its [label]. */
@Composable
private fun Preview(label: String, colours: ColorScheme, chosen: Boolean, modifier: Modifier, onChoose: () -> Unit) = Column(
    modifier.selectable(chosen, role = Role.RadioButton, onClick = onChoose), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    val edge = if (chosen) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.medium) else Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
    Column(Modifier.fillMaxWidth().height(112.dp).clip(MaterialTheme.shapes.medium).background(colours.background).then(edge).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Line(0.6f, 16.dp, colours.surfaceContainer, Modifier.align(Alignment.End))
        Line(0.9f, 6.dp, colours.onSurfaceVariant)
        Line(0.7f, 6.dp, colours.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        Line(0.4f, 14.dp, colours.primary)
    }
    Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
}

@Composable
private fun Line(part: Float, height: Dp, color: Color, modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth(part).height(height).background(color, CircleShape))

/** One main [color] to choose. */
@Composable
private fun Swatch(label: String, color: Color, chosen: Boolean, onChoose: () -> Unit) = Box(
    Modifier.size(48.dp).clip(CircleShape).selectable(chosen, role = Role.RadioButton, onClick = onChoose).semantics { contentDescription = label }.padding(4.dp).background(color, CircleShape),
    contentAlignment = Alignment.Center,
) { if (chosen) Icon(Icons.Outlined.Check, null, tint = if (color.isLight) Color.Black else Color.White) }
