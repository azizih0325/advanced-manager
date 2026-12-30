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
 * Non-PCM16 formats are passed through untouched (the sink bypasses this
 * processor when [isActive] is false).
 */
class AudioDelayAudioProcessor : AudioProcessor {

    @Volatile
    var delayMs: Long = 0L

    private var inputFormat: AudioProcessor.AudioFormat? = null
    private var pending: ByteArray = ByteArray(0)
    private var output: ByteArray = ByteArray(0)
    private var endOfStream: Boolean = false

    override fun configure(
        inputFormat: AudioProcessor.AudioFormat,
    ): AudioProcessor.AudioFormat {
        this.inputFormat = inputFormat
        pending = ByteArray(0)
        output = ByteArray(0)
        endOfStream = false
        return inputFormat
    }

    override fun isActive(): Boolean {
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
        pending = pending + chunk
        computeOutput()
    }

    override fun queueEndOfStream() {
        endOfStream = true
        computeOutput()
    }

    override fun getOutput(): ByteBuffer {
        val result = ByteBuffer.wrap(output)
        output = ByteArray(0)
        return result
    }

    override fun isEnded(): Boolean =
        endOfStream && pending.isEmpty() && output.isEmpty()

    override fun flush() {
        pending = ByteArray(0)
        output = ByteArray(0)
        endOfStream = false
    }

    override fun reset() {
        inputFormat = null
        flush()
    }

    private fun computeOutput() {
        val format = inputFormat ?: return
        val available = if (endOfStream) {
            pending.size
        } else {
            val frameSizeBytes = format.channelCount * 2 // PCM16 = 2 bytes/sample
            val delayFrames = delayMs.coerceAtLeast(0L) * format.sampleRate / 1_000L
            val delayBytes = (delayFrames * frameSizeBytes).toInt()
            (pending.size - delayBytes).coerceAtLeast(0)
        }
        if (available <= 0) {
            output = ByteArray(0)
            return
        }
        output = pending.copyOfRange(0, available)
        pending = pending.copyOfRange(available, pending.size)
    }
}
