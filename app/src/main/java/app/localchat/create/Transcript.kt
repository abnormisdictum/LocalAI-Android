package app.localchat.create

import app.localchat.core.objects
import app.localchat.core.text
import app.localchat.core.tr
import java.util.Locale
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import org.json.JSONObject

/** Something said: by [speaker] ("" when unknown), from [start] to [end], in seconds. */
data class Said(val start: Double, val end: Double, val speaker: String, val text: String)

/**
 * Speech, written down. It is kept as subtitles (SRT), which other apps read too: who speaks stands
 * before the words, as "Marta: Let us start."
 */
data class Transcript(val parts: List<Said>) {
    val speakers = parts.map(Said::speaker).filter(String::isNotEmpty).distinct()
    val seconds get() = parts.lastOrNull()?.end ?: 0.0

    /** With [speaker] called [name] everywhere. */
    fun named(speaker: String, name: String) = Transcript(parts.map { if (it.speaker == speaker) it.copy(speaker = name.replace(':', ' ').trim()) else it })

    fun srt() = parts.withIndex().joinToString("\n") { (index, said) -> "${index + 1}\n${clock(said.start)} --> ${clock(said.end)}\n${line(said)}\n" }

    /** To read: a paragraph for each time someone else speaks. */
    fun text() = turns().joinToString("\n\n", transform = ::line)

    /** What each one said until another spoke. */
    fun turns() = parts.fold(emptyList<Said>()) { turns, said ->
        val last = turns.lastOrNull()
        if (last != null && last.speaker == said.speaker && said.speaker.isNotEmpty()) turns.dropLast(1) + last.copy(end = said.end, text = last.text + " " + said.text) else turns + said
    }

    private fun line(said: Said) = if (said.speaker.isEmpty()) said.text else "${said.speaker}: ${said.text}"

    companion object {
        private val TIMES = Regex("(\\d+):(\\d\\d):(\\d\\d)[,.](\\d{3}) --> (\\d+):(\\d\\d):(\\d\\d)[,.](\\d{3}).*")
        private val SPEAKER = Regex("^([^:.!?]{1,40}): (.+)$", RegexOption.DOT_MATCHES_ALL)

        /** What the server heard; its speakers are "Speaker 1" and so on until the person names them. */
        fun of(json: JSONObject): Transcript {
            val segments = json.objects("segments")
            val speakers = segments.map { it.text("speaker") }.filter(String::isNotEmpty).distinct()
            val parts = segments.map { Said(it.optDouble("start", 0.0), it.optDouble("end", 0.0), speakers.indexOf(it.text("speaker")).let { at -> if (at < 0) "" else tr("Speaker {}", at + 1) }, it.text("text").trim()) }
            return Transcript(parts.filter { it.text.isNotEmpty() }.ifEmpty { listOf(Said(0.0, json.optDouble("duration", 0.0), "", json.text("text").trim())).filter { it.text.isNotEmpty() } })
        }

        /** The transcript kept as subtitles in [srt]. */
        fun read(srt: String) = Transcript(
            srt.replace("\r\n", "\n").split(Regex("\n\\s*\n")).mapNotNull { block ->
                val lines = block.trim().lines()
                val at = lines.indexOfFirst(TIMES::matches)
                if (at < 0) return@mapNotNull null
                val time = TIMES.matchEntire(lines[at])!!.groupValues.drop(1).map(String::toInt)
                val said = lines.drop(at + 1).joinToString("\n")
                val named = SPEAKER.matchEntire(said)
                Said(seconds(time.take(4)), seconds(time.drop(4)), named?.groupValues?.get(1).orEmpty(), named?.groupValues?.get(2) ?: said)
            },
        )

        private fun seconds(time: List<Int>) = time[0] * 3600 + time[1] * 60 + time[2] + time[3] / 1000.0

        private fun clock(seconds: Double) = Math.round(seconds * 1000).let { "%02d:%02d:%02d,%03d".format(Locale.ROOT, it / 3_600_000, it / 60_000 % 60, it / 1000 % 60, it % 1000) }
    }
}
