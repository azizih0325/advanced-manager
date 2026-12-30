// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * Stereo balance (pan) implemented as a Media3 [AudioProcessor] in the
 * default audio sink chain. Balance -1f pans fully left, +1f fully right,
 * 0f is centered (straight copy). Channels beyond the first two are copied
 * untouched. Unsupported encodings simply deactivate the processor so the
 * sink passes audio through unchanged.
 */
@UnstableApi
class StereoBalanceAudioProcessor : AudioProcessor {

    @Volatile
    var balance: Float = 0f
        set(value) {
            field = value.coerceIn(-1f, 1f)
        }

    private var inputFormat: AudioProcessor.AudioFormat = AudioProcessor.AudioFormat.NOT_SET
    private var supported = false
    private var ended = false
    private var outputBuffer: ByteBuffer = AudioProcessor.EMPTY_BUFFER

    override fun configure(
        inputAudioFormat: AudioProcessor.AudioFormat
    ): AudioProcessor.AudioFormat {
        inputFormat = inputAudioFormat
        supported = inputAudioFormat.channelCount >= 2 &&
            (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
                inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT)
        return if (supported) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET
    }

    override fun isActive(): Boolean = supported

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!supported) return
        val frameSize = inputFormat.bytesPerFrame
        if (frameSize <= 0) return
        val frames = inputBuffer.remaining() / frameSize
        if (frames == 0) return

        val output = ByteBuffer.allocateDirect(frames * frameSize)
            .order(ByteOrder.nativeOrder())
        val currentBalance = balance
        val leftGain = if (currentBalance > 0f) 1f - currentBalance else 1f
        val rightGain = if (currentBalance < 0f) 1f + currentBalance else 1f
        val origin = inputBuffer.position()

        when (inputFormat.encoding) {
            C.ENCODING_PCM_16BIT -> {
                var frame = 0
                while (frame < frames) {
                    val sourceBase = origin + frame * frameSize
                    val targetBase = frame * frameSize
                    val left = inputBuffer.getShort(sourceBase)
                    val right = inputBuffer.getShort(sourceBase + 2)
                    output.putShort(
                        targetBase,
                        (left * leftGain).roundToInt().coerceIn(-32768, 32767).toShort()
                    )
                    output.putShort(
                        targetBase + 2,
                        (right * rightGain).roundToInt().coerceIn(-32768, 32767).toShort()
                    )
                    copyTrailingChannels(inputBuffer, sourceBase, output, targetBase, 4, frameSize)
                    frame++
                }
            }

            C.ENCODING_PCM_FLOAT -> {
                var frame = 0
                while (frame < frames) {
                    val sourceBase = origin + frame * frameSize
                    val targetBase = frame * frameSize
                    val left = inputBuffer.getFloat(sourceBase)
                    val right = inputBuffer.getFloat(sourceBase + 2 * BYTES_PER_FLOAT)
                    output.putFloat(
                        targetBase,
                        (left * leftGain).coerceIn(-1f, 1f)
                    )
                    output.putFloat(
                        targetBase + 2 * BYTES_PER_FLOAT,
                        (right * rightGain).coerceIn(-1f, 1f)
                    )
                    copyTrailingChannels(
                        inputBuffer, sourceBase, output, targetBase,
                        2 * BYTES_PER_FLOAT, frameSize
                    )
                    frame++
                }
            }

            else -> return
        }

        output.limit(frames * frameSize)
        outputBuffer = output
        ended = false
        inputBuffer.position(origin + frames * frameSize)
    }

    override fun queueEndOfStream() {
        ended = true
    }

    override fun getOutput(): ByteBuffer {
        val output = outputBuffer
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        return output
    }

    override fun isEnded(): Boolean = ended && outputBuffer === AudioProcessor.EMPTY_BUFFER

    override fun flush() {
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        ended = false
    }

    override fun reset() {
        flush()
        inputFormat = AudioProcessor.AudioFormat.NOT_SET
        supported = false
    }

    private fun copyTrailingChannels(
        input: ByteBuffer,
        sourceBase: Int,
        output: ByteBuffer,
        targetBase: Int,
        startOffset: Int,
        frameSize: Int
    ) {
        var offset = startOffset
        while (offset < frameSize) {
            output.put(targetBase + offset, input.get(sourceBase + offset))
            offset++
        }
    }

    companion object {
        private const val BYTES_PER_FLOAT = 4
    }
}
