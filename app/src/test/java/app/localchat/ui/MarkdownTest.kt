package app.localchat.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import app.localchat.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** How a reply's Markdown is laid out. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // words as wide as on a phone
class MarkdownTest {
    @get:Rule val rule = createEmptyComposeRule()

    @Test fun theColumnsOfATableLineUpHoweverLongTheirWords() {
        val table = "| Day | What to do |\n|---|---|\n| Fri | Tram |\n| Saturday morning | Walk |\n| Sun | ${"A long day at the beach ".repeat(6)}|"
        ActivityScenario.launch(MainActivity::class.java).use { app ->
            app.onActivity { (it as ComponentActivity).setContent { AppTheme { Markdown(table) } } }
            val second = listOf("What to do", "Tram", "Walk", "A long day").map(::cell)
            assertEquals(1, second.map { it.positionInRoot.x }.toSet().size)
            assertTrue(second[0].positionInRoot.x > cell("Saturday").run { positionInRoot.x + size.width })
            assertTrue(second[3].size.height > second[2].size.height) // long words wrap instead of widening the table for ever
        }
    }

    private fun cell(words: String): SemanticsNode = rule.onNode(hasText(words, substring = true)).fetchSemanticsNode()
}
