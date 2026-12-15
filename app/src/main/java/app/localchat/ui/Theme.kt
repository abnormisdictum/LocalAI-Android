package app.localchat.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Warm, quiet palette. Only system fonts are used, so nothing is fetched at runtime.
private val Light = lightColorScheme(
    primary = Color(0xFF3D6B5E),
    onPrimary = Color.White,
    background = Color(0xFFFAF8F3),
    onBackground = Color(0xFF29261F),
    surface = Color(0xFFFAF8F3),
    onSurface = Color(0xFF29261F),
    surfaceVariant = Color(0xFFEFEBE2),
    onSurfaceVariant = Color(0xFF6B665C),
    surfaceContainerLow = Color(0xFFF3F0E8),
    surfaceContainerHigh = Color.White,
    outline = Color(0xFFDDD8CC),
    error = Color(0xFFB3261E),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF8CC2B1),
    onPrimary = Color(0xFF0F2A22),
    background = Color(0xFF1F1E1B),
    onBackground = Color(0xFFECE8DF),
    surface = Color(0xFF1F1E1B),
    onSurface = Color(0xFFECE8DF),
    surfaceVariant = Color(0xFF34322D),
    onSurfaceVariant = Color(0xFFB3ADA1),
    surfaceContainerLow = Color(0xFF262521),
    surfaceContainerHigh = Color(0xFF302E2A),
    outline = Color(0xFF4A4740),
    error = Color(0xFFF2B8B5),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
