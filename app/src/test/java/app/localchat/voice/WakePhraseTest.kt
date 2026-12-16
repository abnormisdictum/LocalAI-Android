package app.localchat.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WakePhraseTest {
    /** Log probabilities from the bundled model's vocabulary, enough to spell the phrases below. */
    private val scores = mapOf(
        "▁HE" to -7.2f, "Y" to -6.4f, "▁LO" to -8.9f, "C" to -6.9f, "AL" to -8.0f, "▁" to -5.1f, "H" to -7.0f, "E" to -6.0f,
        "L" to -6.5f, "O" to -6.6f, "A" to -6.1f, "▁HI" to -9.0f, "I" to -6.2f, "▁S" to -6.0f, "RI" to -9.4f, "S" to -3.0f,
    )

    @Test
    fun splitsAPhraseIntoTheLikeliestPieces() {
        assertEquals("▁HE Y ▁LO C AL", WakePhrase.pieces("Hey Local", scores))
        assertEquals("▁HE Y ▁S I RI", WakePhrase.pieces("hey, siri!", scores))
    }

    @Test
    fun refusesWhatTheVocabularyCannotSpell() {
        assertNull(WakePhrase.pieces("Hey Zed", scores))
        assertNull(WakePhrase.pieces("  ", scores))
    }

    @Test
    fun sensitivityLowersTheThreshold() {
        assertEquals("▁HE Y #0.45 @wake", WakePhrase.keyword("▁HE Y", 0f))
        assertEquals("▁HE Y #0.10 @wake", WakePhrase.keyword("▁HE Y", 1f))
    }

    @Test
    fun readsPiecesAndScoresFromASentencePieceModel() {
        val model = message(piece("<unk>", null), piece("▁HE", -7.25f), piece("Y", -6.5f))
        assertEquals(mapOf("▁HE" to -7.25f, "Y" to -6.5f), WakePhrase.scores(model))
    }

    /** A ModelProto with [pieces] as field 1, after an unrelated varint field the reader must skip. */
    private fun message(vararg pieces: ByteArray) = ByteArrayOutputStream().apply {
        write(byteArrayOf(0x18, 0x96.toByte(), 0x01)) // field 3, varint 150
        pieces.forEach { write(0x0a); write(it.size); write(it) }
    }.toByteArray()

    private fun piece(text: String, score: Float?) = ByteArrayOutputStream().apply {
        val bytes = text.toByteArray()
        write(0x0a); write(bytes.size); write(bytes)
        if (score != null) { write(0x15); write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat(score).array()) }
        write(0x18); write(2) // type: control or normal
    }.toByteArray()
}
