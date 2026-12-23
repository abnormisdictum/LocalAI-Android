package app.localchat.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.localchat.settings.Accent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The app's colours can be told apart, in both looks. */
class ThemeTest {
    @Test fun wordsAndOutlinesStandOut() = listOf(false, true).map { colours(null, null, it) }.forEach { look ->
        with(look) {
            listOf(onBackground to background, onSurfaceVariant to surfaceVariant, inverseOnSurface to inverseSurface, inversePrimary to inverseSurface, error to surfaceContainer)
                .forEach { (words, behind) -> assertTrue("$words on $behind", contrast(words, behind) >= 4.5f) }
            assertTrue(contrast(outline, background) >= 3f)
        }
    }

    @Test fun theServersAccentsReplaceTheMainColours() {
        val look: ColorScheme = colours(Color.Blue, Color.Yellow, dark = false)
        assertEquals(listOf(Color.Blue, Color.White, Color.Yellow), listOf(look.primary, look.onPrimary, look.inversePrimary))
        assertEquals(colours(null, null, dark = true).primary, colours(Color.Blue, null, dark = true).primary)
    }

    @Test fun everyMainColourCanBeRead() = Accent.entries.forEach { accent ->
        listOf(false, true).map { colours(accent.light, accent.dark, it) }.forEach { look ->
            with(look) {
                listOf(primary to background, primary to surfaceContainerLow, onPrimary to primary, onPrimaryContainer to primaryContainer, inversePrimary to inverseSurface)
                    .forEach { (words, behind) -> assertTrue("$accent: $words on $behind", contrast(words, behind) >= 4.5f) }
            }
        }
    }

    private fun contrast(one: Color, other: Color) = listOf(one.luminance(), other.luminance()).let { (it.max() + 0.05f) / (it.min() + 0.05f) }
}
