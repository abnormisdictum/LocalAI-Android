package app.localchat.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.core.graphics.toColorInt

// Material 3 colour roles in a warm, quiet palette with a green accent.
// Only system fonts and bundled icons are used, so nothing is fetched at runtime.
private val Light = lightColorScheme(
    primary = Color(0xFF3D6B5E),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC4E8DA),
    onPrimaryContainer = Color(0xFF0B2A21),
    secondary = Color(0xFF6B5E4F),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE8E0D2),
    onSecondaryContainer = Color(0xFF2A241B),
    tertiary = Color(0xFF8A5A44),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDBCA),
    onTertiaryContainer = Color(0xFF331206),
    background = Color(0xFFFAF8F3),
    onBackground = Color(0xFF29261F),
    surface = Color(0xFFFAF8F3),
    onSurface = Color(0xFF29261F),
    surfaceVariant = Color(0xFFEFEBE2),
    onSurfaceVariant = Color(0xFF6B665C),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFEEEAE1),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFE6E2D9),
    outline = Color(0xFF8D877B),
    outlineVariant = Color(0xFFE4DFD3),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    inverseSurface = Color(0xFF34312A),
    inverseOnSurface = Color(0xFFF5F1E8),
    inversePrimary = Color(0xFF8CC2B1),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF8CC2B1),
    onPrimary = Color(0xFF0F2A22),
    primaryContainer = Color(0xFF244F43),
    onPrimaryContainer = Color(0xFFC4E8DA),
    secondary = Color(0xFFD2C5B3),
    onSecondary = Color(0xFF392F23),
    secondaryContainer = Color(0xFF443B30),
    onSecondaryContainer = Color(0xFFEDE1CF),
    tertiary = Color(0xFFE5B9A2),
    onTertiary = Color(0xFF442A1B),
    tertiaryContainer = Color(0xFF5E4030),
    onTertiaryContainer = Color(0xFFFFDBCA),
    background = Color(0xFF1F1E1B),
    onBackground = Color(0xFFECE8DF),
    surface = Color(0xFF1F1E1B),
    onSurface = Color(0xFFECE8DF),
    surfaceVariant = Color(0xFF34322D),
    onSurfaceVariant = Color(0xFFB3ADA1),
    surfaceContainerLowest = Color(0xFF181715),
    surfaceContainerLow = Color(0xFF2A2925),
    surfaceContainer = Color(0xFF2A2925),
    surfaceContainerHigh = Color(0xFF302E2A),
    surfaceContainerHighest = Color(0xFF3A3833),
    outline = Color(0xFF7D786E),
    outlineVariant = Color(0xFF403E38),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
    inverseSurface = Color(0xFFECE8DF),
    inverseOnSurface = Color(0xFF34312A),
    inversePrimary = Color(0xFF3D6B5E),
)

/** Menus and text fields have the smallest corners, cards the large ones. */
private val Rounded = Shapes(extraSmall = RoundedCornerShape(12.dp), large = RoundedCornerShape(22.dp))

/**
 * What a colour behind an icon says. The places of the app keep theirs, so they are found at a glance;
 * [GREEN] is also what went well, [CLAY] what needs the person and [RED] what failed. [STONE] says nothing.
 */
enum class Tint(private val light: Pair<Long, Long>, private val dark: Pair<Long, Long>) {
    STONE(0xFFE8E0D2 to 0xFF4A4234, 0xFF443B30 to 0xFFEDE1CF),
    GREEN(0xFFD5ECE2 to 0xFF24513F, 0xFF24493E to 0xFFC4E8DA),
    CLAY(0xFFFBE0D3 to 0xFF7A4329, 0xFF5E4030 to 0xFFFFDBCA),
    BLUE(0xFFDCE6F4 to 0xFF2E4C78, 0xFF2F4260 to 0xFFD5E3F8),
    GOLD(0xFFF6E7BF to 0xFF654B0B, 0xFF51421A to 0xFFF6E7BF),
    PLUM(0xFFEBDDEB to 0xFF643B66, 0xFF4F3A51 to 0xFFF0DDF0),
    RED(0xFFF9DEDC to 0xFF8C1D18, 0xFF6B1F1B to 0xFFF9DEDC);

    /** The colour behind the icon, and the icon's own, in the light or [dark] look. */
    fun pair(dark: Boolean) = (if (dark) this.dark else light).let { (behind, icon) -> Color(behind) to Color(icon) }
}

/**
 * The app's colours, those of the phone's light or [dark] look; an accent colour set on the server
 * ("#rrggbb") replaces the main one, as in the web interface.
 */
@Composable
fun AppTheme(accentLight: String = "", accentDark: String = "", dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = remember(accentLight, accentDark, dark) { colours(colour(accentLight), colour(accentDark), dark) }, shapes = Rounded, content = content)

/** The light or [dark] colours with the server's accents; what is shown inverted takes the other look's accent. */
internal fun colours(accentLight: Color?, accentDark: Color?, dark: Boolean): ColorScheme {
    val base = if (dark) Dark else Light
    val (own, other) = if (dark) accentDark to accentLight else accentLight to accentDark
    return base.copy(
        primary = own ?: base.primary,
        onPrimary = own?.let { if (it.luminance() > 0.5f) Color.Black else Color.White } ?: base.onPrimary,
        inversePrimary = other ?: base.inversePrimary,
    )
}

private fun colour(hex: String): Color? = runCatching { Color(hex.toColorInt()) }.getOrNull()
