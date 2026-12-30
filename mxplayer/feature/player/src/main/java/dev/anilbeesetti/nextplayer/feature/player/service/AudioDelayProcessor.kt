package dev.anilbeesetti.nextplayer.feature.player.service

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import java.nio.ByteBuffer

/**
 * Shared holder so the UI (embedded ExoPlayer) and the playback service
 * (MediaController commands) can both drive the same audio delay value.
 */
object AudioDelayProcessorHolder {
    val processor: AudioDelayAudioProcessor = AudioDelayAudioProcessor()
}

/**
 * Delays PCM16 audio by [delayMs] milliseconds by buffering samples.
 *
 * When [delayMs] is 0 (the default) the processor reports itself inactive
 * so the audio sink bypasses it completely: no copies, and the sink chain
 * falls back to the stock SilenceSkipping + Sonic processors. Note the
 * sink only re-checks [isActive] when it reconfigures (track/format
 * change), so a delay engaged mid-playback applies from the next
 * reconfiguration.
 */
class AudioDelayAudioProcessor : AudioProcessor {

    @Volatile
    var delayMs: Long = 0L

    private var inputFormat: AudioProcessor.AudioFormat? = null
    private val pendingChunks = ArrayDeque<ByteArray>()
    private var pendingChunkOffset: Int = 0
    private var pendingBytes: Int = 0
    private var output: ByteArray = ByteArray(0)
    private var endOfStream: Boolean = false

    override fun configure(
        inputFormat: AudioProcessor.AudioFormat,
    ): AudioProcessor.AudioFormat {
        this.inputFormat = inputFormat
        pendingChunks.clear()
        pendingChunkOffset = 0
        pendingBytes = 0
        output = ByteArray(0)
        endOfStream = false
        return inputFormat
    }

    override fun isActive(): Boolean {
        if (delayMs <= 0L) return false
        val format = inputFormat ?: return false
        return format.encoding == C.ENCODING_PCM_16BIT &&
            format.sampleRate > 0 &&
            format.channelCount > 0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return
        val chunk = ByteArray(remaining)
        inputBuffer.get(chunk)
        pendingChunks.addLast(chunk)
        pendingBytes += chunk.size
        drain()
    }

    override fun queueEndOfStream() {
        endOfStream = true
        drain()
    }

    override fun getOutput(): ByteBuffer {
        val result = ByteBuffer.wrap(output)
        output = ByteArray(0)
        return result
    }

    override fun isEnded(): Boolean =
        endOfStream && pendingBytes == 0 && output.isEmpty()

    override fun flush() {
        pendingChunks.clear()
        pendingChunkOffset = 0
        pendingBytes = 0
        output = ByteArray(0)
        endOfStream = false
    }

    override fun reset() {
        inputFormat = null
        flush()
    }

    private fun drain() {
        val format = inputFormat ?: return
        val available = if (endOfStream) {
            pendingBytes
        } else {
            val frameSizeBytes = format.channelCount * 2 // PCM16 = 2 bytes/sample
            val delayFrames = delayMs.coerceAtLeast(0L) * format.sampleRate / 1_000L
            val delayBytes = (delayFrames * frameSizeBytes)
                .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            (pendingBytes - delayBytes).coerceAtLeast(0)
        }
        if (available <= 0) return
        val assembled = ByteArray(available)
        var copied = 0
        var toCopy = available
        while (toCopy > 0 && pendingChunks.isNotEmpty()) {
            val head = pendingChunks.first()
            val count = minOf(toCopy, head.size - pendingChunkOffset)
            head.copyInto(
                destination = assembled,
                destinationOffset = copied,
                startIndex = pendingChunkOffset,
                endIndex = pendingChunkOffset + count,
            )
            copied += count
            toCopy -= count
            pendingBytes -= count
            pendingChunkOffset += count
            if (pendingChunkOffset == head.size) {
                pendingChunks.removeFirst()
                pendingChunkOffset = 0
            }
        }
        // The pipeline normally drains getOutput() after every queueInput(),
        // but append defensively so assembled audio is never overwritten.
        output = if (output.isEmpty()) assembled else output + assembled
    }
}
