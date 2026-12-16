package app.localchat.voice

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class WavTest {
    @Test
    fun roundTripsSixteenBitSound() {
        val samples = floatArrayOf(0f, 0.5f, -0.5f, 0.25f)
        val pcm = Wav.decode(Wav.encode(Pcm(samples, 16_000)))
        assertEquals(16_000, pcm.rate)
        assertArrayEquals(samples, pcm.samples, 1e-4f)
    }

    @Test
    fun readsAStreamedFileWithoutSizes() {
        val file = Wav.encode(Pcm(floatArrayOf(0.5f, -0.5f), 24_000))
        // A server streaming its answer can't know the length: it writes 0xFFFFFFFF.
        for (at in listOf(4, 40)) for (i in 0..3) file[at + i] = 0xFF.toByte()
        assertArrayEquals(floatArrayOf(0.5f, -0.5f), Wav.decode(file).samples, 1e-4f)
    }
}
