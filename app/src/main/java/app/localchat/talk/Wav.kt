package app.localchat.talk

import app.localchat.core.tr
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Sound as numbers from -1 to 1, one channel, at [rate] samples a second. */
class Pcm(val samples: FloatArray, val rate: Int)

/** WAV files: what the server's speech endpoints take and give. */
object Wav {

    /** A 16-bit PCM WAV file of [pcm]. */
    fun encode(pcm: Pcm): ByteArray {
        val data = pcm.samples.size * 2
        return ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + data); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(pcm.rate); putInt(pcm.rate * 2); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(data)
            pcm.samples.forEach { putShort((it.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()) }
        }.array()
    }

    /** The first channel of a 16-bit or 32-bit float PCM WAV file. */
    fun decode(file: ByteArray): Pcm {
        val buffer = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN)
        check(file.size >= 12 && String(file, 0, 4) == "RIFF" && String(file, 8, 4) == "WAVE") { tr("The server's voice is not a WAV file") }
        buffer.position(12)
        var format = 0
        var channels = 1
        var rate = 0
        var bits = 16
        while (buffer.remaining() >= 8) {
            val id = String(ByteArray(4).also(buffer::get))
            // Streamed WAVs leave the size unknown (0 or all ones): then the data runs to the end of the file.
            val size = buffer.int.toLong().let { if (it <= 0 || it > buffer.remaining()) buffer.remaining().toLong() else it }.toInt()
            val chunk = buffer.slice().order(ByteOrder.LITTLE_ENDIAN).limit(size) as ByteBuffer
            when (id) {
                "fmt " -> { format = chunk.short.toInt(); channels = chunk.short.toInt(); rate = chunk.int; chunk.position(14); bits = chunk.short.toInt() }
                "data" -> return Pcm(samples(chunk, format, bits, channels), rate)
            }
            buffer.position(buffer.position() + size + size % 2)
        }
        error(tr("The server's voice has no sound in it"))
    }

    private fun samples(data: ByteBuffer, format: Int, bits: Int, channels: Int): FloatArray = when {
        format == 1 && bits == 16 -> FloatArray(data.remaining() / 2 / channels) { data.getShort(it * 2 * channels) / 32768f }
        format == 3 && bits == 32 -> FloatArray(data.remaining() / 4 / channels) { data.getFloat(it * 4 * channels) }
        else -> error(tr("The server's voice uses a WAV format the app can't play ({}, {} bits)", format, bits))
    }
}
