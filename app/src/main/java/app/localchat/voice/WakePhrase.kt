package app.localchat.voice

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Turns the wake phrase a person types into the word pieces the wake phrase model listens for. The
 * model splits words with a SentencePiece unigram vocabulary (its bpe.model), so a phrase is split the
 * same way: the split whose pieces are most likely together.
 */
object WakePhrase {

    /** The model's word pieces and how likely each is (log probability), read from a SentencePiece model file. */
    fun scores(model: ByteArray): Map<String, Float> =
        fields(model).filter { it.number == 1 }.associate { piece ->
            val parts = fields(piece.bytes)
            String(parts.first { it.number == 1 }.bytes) to (parts.firstOrNull { it.number == 2 }?.let { ByteBuffer.wrap(it.bytes).order(ByteOrder.LITTLE_ENDIAN).float } ?: 0f)
        }.filterValues { it != 0f } // control pieces such as <unk> score 0 and never stand for speech

    /** The phrase as space-separated pieces, such as "▁HE Y ▁LO C AL", or null when a word can't be spelt with them. */
    fun pieces(phrase: String, scores: Map<String, Float>): String? {
        val words = phrase.uppercase().split(Regex("[^A-Z']+")).filter(String::isNotEmpty)
        if (words.isEmpty()) return null
        return words.map { best("▁$it", scores) ?: return null }.flatten().joinToString(" ")
    }

    /**
     * One line of the model's keyword list: the pieces, then how easily it fires. [sensitivity] runs
     * from 0 (only a clear, careful phrase) to 1 (fires readily, but also by mistake more often).
     */
    fun keyword(pieces: String, sensitivity: Float): String = "$pieces #%.2f @wake".format(java.util.Locale.ROOT, 0.45f - 0.35f * sensitivity.coerceIn(0f, 1f))

    /** The likeliest split of [word] into known pieces (Viterbi over every split), or null when none covers it. */
    private fun best(word: String, scores: Map<String, Float>): List<String>? {
        val longest = scores.keys.maxOf { it.length }
        val score = FloatArray(word.length + 1) { Float.NEGATIVE_INFINITY }.also { it[0] = 0f }
        val from = IntArray(word.length + 1)
        for (end in 1..word.length) for (start in maxOf(0, end - longest) until end) {
            val piece = scores[word.substring(start, end)] ?: continue
            if (score[start] + piece > score[end]) {
                score[end] = score[start] + piece
                from[end] = start
            }
        }
        if (score[word.length] == Float.NEGATIVE_INFINITY) return null
        return generateSequence(word.length) { end -> from[end].takeIf { end > 0 } }.zipWithNext { end, start -> word.substring(start, end) }.toList().reversed()
    }

    /** A protocol buffer field: its [number] and, for a length-delimited or 32-bit field, its [bytes]. */
    private class Field(val number: Int, val bytes: ByteArray)

    /** The top-level fields of a protocol buffer message (varints are skipped; nothing here needs them). */
    private fun fields(message: ByteArray): List<Field> {
        val buffer = ByteBuffer.wrap(message)
        val fields = mutableListOf<Field>()
        while (buffer.hasRemaining()) {
            val key = varint(buffer)
            val number = (key ushr 3).toInt()
            when ((key and 7).toInt()) {
                0 -> varint(buffer)
                1 -> buffer.position(buffer.position() + 8)
                2 -> fields += Field(number, ByteArray(varint(buffer).toInt()).also(buffer::get))
                5 -> fields += Field(number, ByteArray(4).also(buffer::get))
                else -> error("Unreadable model file")
            }
        }
        return fields
    }

    private fun varint(buffer: ByteBuffer): Long {
        var value = 0L
        var shift = 0
        do {
            val byte = buffer.get().toInt()
            value = value or ((byte and 0x7f).toLong() shl shift)
            shift += 7
        } while (byte and 0x80 != 0)
        return value
    }
}
