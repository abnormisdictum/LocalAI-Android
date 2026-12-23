package app.localchat.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.core.app.ActivityScenario
import app.localchat.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The frame of every page: pulling it down reads it again, but never at the cost of what is being typed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class SectionTest {
    @get:Rule val rule = createEmptyComposeRule()
    private var loads by mutableIntStateOf(0)

    @Test fun pullingAPageDownLoadsItAgain() = show {
        rule.waitUntil { loads == 1 }
        pull()
        rule.waitUntil { loads == 2 }
        rule.onNode(hasText("Load 2")).fetchSemanticsNode()
    }

    @Test fun aPageBeingFilledInKeepsItsWordsAndIsNotPulled() = show {
        rule.onNode(hasSetTextAction()).performTextInput("a")
        rule.onNode(hasSetTextAction()).performTextInput("b")
        rule.onNode(hasSetTextAction() and hasText("ab")).fetchSemanticsNode()
        pull()
        rule.waitForIdle()
        assertEquals(1, loads)
    }

    private fun pull() = rule.onRoot().performTouchInput { swipeDown(startY = height * 0.4f, endY = height * 0.9f) }

    private fun show(test: () -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { app ->
            app.onActivity {
                it.setContent {
                    AppTheme {
                        val remote = rememberRemote { ++loads }
                        var edited by remember { mutableStateOf(false) }
                        Section("Page", remote = remote, edited = edited) {
                            var words by remember { mutableStateOf("") } // lost if the first change moved the page to another frame
                            TextField(words, { words = it; edited = true })
                            LazyColumn(Modifier.fillMaxSize()) { items(3) { Text("Load ${remote.data}".takeIf { _ -> it == 0 } ?: "Row $it") } }
                        }
                    }
                }
            }
            test()
        }
    }
}
