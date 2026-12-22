package app.localchat.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The word files have every text of the code, each with the same gaps, and nothing the code no longer says. */
@RunWith(RobolectricTestRunner::class)
class WordsTest {
    private val languages = Words.LANGUAGES.map { it.first } - "en"
    private val code = File("src/main/java").walk().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }

    /** What tr() is asked for by name. */
    private val texts = Regex("""\btr\(\s*"((?:[^"\\]|\\.)*)"""").findAll(code).map { plain(it.groupValues[1]) }.toSet()

    private fun words(language: String) = Words.read(File("src/main/assets/words/$language.json").readText())

    @Test fun everyTextIsTranslated() {
        languages.forEach { assertEquals(it, emptySet<String>(), texts - words(it).keys) }
    }

    @Test fun noTranslationIsLeftOver() {
        val literals = Regex(""""((?:[^"\\]|\\.)*)"""").let { literal -> code.lineSequence().flatMap { line -> literal.findAll(line).map { plain(it.groupValues[1]) } }.toSet() }
        languages.forEach { assertEquals(it, emptySet<String>(), words(it).keys - literals - texts) }
    }

    @Test fun aTranslationHasTheSameGaps() = languages.forEach { language ->
        words(language).forEach { (english, other) ->
            assertEquals("$language: $english", gaps(english), gaps(other))
        }
    }

    /** The {} of [text], numbered or not, by how many there are, and its %s and the like in order. */
    private fun gaps(text: String): Pair<Int, List<String>> {
        val numbers = Regex("""\{(\d*)\}""").findAll(text).map { it.groupValues[1] }.toList()
        if (numbers.any { it.isNotEmpty() }) assertEquals(text, (1..numbers.size).map(Int::toString), numbers.sorted())
        return numbers.size to Regex("""%%|%[,.\d]*[a-z]""").findAll(text).map { it.value }.filter { it != "%%" }.toList()
    }

    private fun plain(literal: String) = literal.replace("\\n", "\n").replace(Regex("""\\(.)"""), "$1")
}
