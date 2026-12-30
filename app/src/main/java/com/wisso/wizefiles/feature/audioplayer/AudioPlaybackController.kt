// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.audioplayer

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

class AudioPlaybackController(context: Context) {
    private val appContext = context.applicationContext
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null

    fun connect(onReady: () -> Unit, onError: (Throwable) -> Unit) {
        if (controller != null) {
            onReady()
            return
        }
        if (controllerFuture != null) return
        val token = SessionToken(
            appContext,
            ComponentName(appContext, AudioPlaybackService::class.java)
        )
        val future = MediaController.Builder(appContext, token).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                runCatching { future.get() }
                    .onSuccess {
                        controller = it
                        controllerFuture = null
                        onReady()
                    }
                    .onFailure {
                        controllerFuture = null
                        onError(it)
                    }
            },
            ContextCompat.getMainExecutor(appContext)
        )
    }

    fun addListener(listener: Player.Listener) {
        controller?.addListener(listener)
    }

    fun removeListener(listener: Player.Listener) {
        controller?.removeListener(listener)
    }

    fun togglePlayPause() {
        controller?.let {
            when {
                it.isPlaying -> it.pause()
                it.playbackState == Player.STATE_ENDED -> {
                    it.seekToDefaultPosition()
                    it.play()
                }
                else -> it.play()
            }
        }
    }

    fun previous() {
        controller?.seekToPreviousMediaItem()
    }

    fun next() {
        controller?.seekToNextMediaItem()
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs.coerceAtLeast(0L))
    }

    /** Seeks relative to the current position (skip forward/back buttons). */
    fun seekBy(deltaMs: Long) {
        val activeController = controller ?: return
        activeController.seekTo((activeController.currentPosition + deltaMs).coerceAtLeast(0L))
    }

    /** Sets the playback volume ratio (0..1), used by fade in/out. */
    fun setVolumeRatio(volume: Float) {
        controller?.volume = volume.coerceIn(0f, 1f)
    }

    fun volumeRatio(): Float = controller?.volume ?: 1f

    fun mediaItemCount(): Int = controller?.mediaItemCount ?: 0

    /** Inserts a media item into the playing queue (settings: add to playlist). */
    fun addMediaItemAt(index: Int, mediaItem: MediaItem) {
        val activeController = controller ?: return
        activeController.addMediaItem(
            index.coerceIn(0, activeController.mediaItemCount),
            mediaItem
        )
    }

    fun setPlaybackSpeed(speed: Float) {
        controller?.setPlaybackSpeed(speed.coerceIn(MIN_SPEED, MAX_SPEED))
    }

    fun setSpeedAndPitch(speed: Float, pitch: Float) {
        val arguments = Bundle().apply {
            putFloat(
                AudioPlaybackService.ARG_SPEED,
                speed.coerceIn(MIN_SPEED, MAX_SPEED)
            )
            putFloat(AudioPlaybackService.ARG_PITCH, pitch.coerceIn(0.25f, 4f))
        }
        sendCommand(AudioPlaybackService.COMMAND_SET_SPEED_PITCH, arguments) {}
    }

    fun playbackPitch(): Float = controller?.playbackParameters?.pitch ?: 1f

    fun setShuffleEnabled(enabled: Boolean) {
        controller?.shuffleModeEnabled = enabled
    }

    fun isShuffleEnabled(): Boolean = controller?.shuffleModeEnabled == true

    fun setRepeatMode(mode: Int) {
        controller?.repeatMode = mode
    }

    fun repeatMode(): Int = controller?.repeatMode ?: Player.REPEAT_MODE_OFF

    fun applyAudioFx(onError: (Throwable) -> Unit = {}) {
        sendCommand(AudioPlaybackService.COMMAND_APPLY_AUDIO_FX, Bundle.EMPTY, onError)
    }

    /** Sets the A-B loop range; pass endMs = -1 to store only point A. */
    fun setAbLoop(startMs: Long, endMs: Long, onError: (Throwable) -> Unit = {}) {
        sendCommand(
            AudioPlaybackService.COMMAND_SET_AB_LOOP,
            Bundle().apply {
                putLong(AudioPlaybackService.ARG_AB_START_MS, startMs)
                putLong(AudioPlaybackService.ARG_AB_END_MS, endMs)
            },
            onError
        )
    }

    fun clearAbLoop(onError: (Throwable) -> Unit = {}) {
        sendCommand(AudioPlaybackService.COMMAND_CLEAR_AB_LOOP, Bundle.EMPTY, onError)
    }

    fun loadSession(sessionId: String, onError: (Throwable) -> Unit) {
        sendCommand(
            AudioPlaybackService.COMMAND_LOAD_SESSION,
            Bundle().apply {
                putString(AudioPlaybackService.ARG_SESSION_ID, sessionId)
            },
            onError
        )
    }

    /** Removes a queue entry by source index; the service rebuilds its playlist. */
    fun removeQueueItem(
        sourceIndex: Int,
        onSuccess: () -> Unit = {},
        onError: (Throwable) -> Unit = {}
    ) {
        sendQueueCommand(
            AudioPlaybackService.COMMAND_QUEUE_REMOVE,
            Bundle().apply {
                putInt(AudioPlaybackService.ARG_QUEUE_INDEX, sourceIndex)
            },
            onSuccess,
            onError
        )
    }

    /** Moves a queue entry; the service rebuilds its playlist. */
    fun moveQueueItem(
        fromIndex: Int,
        toIndex: Int,
        onSuccess: () -> Unit = {},
        onError: (Throwable) -> Unit = {}
    ) {
        sendQueueCommand(
            AudioPlaybackService.COMMAND_QUEUE_MOVE,
            Bundle().apply {
                putInt(AudioPlaybackService.ARG_QUEUE_FROM, fromIndex)
                putInt(AudioPlaybackService.ARG_QUEUE_TO, toIndex)
            },
            onSuccess,
            onError
        )
    }

    /** Clears the queue down to the currently playing track. */
    fun clearQueue(
        onSuccess: () -> Unit = {},
        onError: (Throwable) -> Unit = {}
    ) {
        sendQueueCommand(
            AudioPlaybackService.COMMAND_QUEUE_CLEAR,
            Bundle.EMPTY,
            onSuccess,
            onError
        )
    }

    private fun sendQueueCommand(
        action: String,
        arguments: Bundle,
        onSuccess: () -> Unit,
        onError: (Throwable) -> Unit
    ) {
        val activeController = controller ?: return
        val future = activeController.sendCustomCommand(
            SessionCommand(action, Bundle.EMPTY),
            arguments
        )
        future.addListener(
            {
                runCatching { future.get() }
                    .onSuccess { result ->
                        if (result.resultCode == SessionResult.RESULT_SUCCESS) {
                            onSuccess()
                        } else {
                            onError(IllegalStateException("Audio command failed: $action"))
                        }
                    }
                    .onFailure(onError)
            },
            ContextCompat.getMainExecutor(appContext)
        )
    }

    fun stopPlayback(onError: (Throwable) -> Unit = {}) {
        sendCommand(AudioPlaybackService.COMMAND_STOP_PLAYBACK, Bundle.EMPTY, onError)
    }

    fun play() {
        controller?.play()
    }

    fun pause() {
        controller?.pause()
    }

    fun isPlaying(): Boolean = controller?.isPlaying == true

    fun position(): Long = controller?.currentPosition ?: 0L

    fun duration(): Long = (controller?.duration ?: 0L).coerceAtLeast(0L)

    fun playbackSpeed(): Float = controller?.playbackParameters?.speed ?: 1f

    fun currentSourceIndex(): Int =
        controller?.currentMediaItem?.mediaId?.toIntOrNull() ?: -1

    fun playSourceIndex(sourceIndex: Int) {
        val activeController = controller ?: return
        val playerIndex = (0 until activeController.mediaItemCount).firstOrNull {
            activeController.getMediaItemAt(it).mediaId.toIntOrNull() == sourceIndex
        } ?: return
        activeController.seekToDefaultPosition(playerIndex)
        activeController.play()
    }

    fun currentMediaMetadata() = controller?.mediaMetadata

    fun hasPrevious(): Boolean = controller?.hasPreviousMediaItem() == true

    fun hasNext(): Boolean = controller?.hasNextMediaItem() == true

    fun playbackState(): Int = controller?.playbackState ?: Player.STATE_IDLE

    fun release() {
        controller?.release()
        controller = null
        controllerFuture?.cancel(true)
        controllerFuture = null
    }

    private fun sendCommand(
        action: String,
        arguments: Bundle,
        onError: (Throwable) -> Unit
    ) {
        val activeController = controller ?: return
        val future = activeController.sendCustomCommand(
            SessionCommand(action, Bundle.EMPTY),
            arguments
        )
        future.addListener(
            {
                runCatching { future.get() }
                    .onSuccess { result ->
                        if (result.resultCode != SessionResult.RESULT_SUCCESS) {
                            onError(IllegalStateException("Audio command failed: $action"))
                        }
                    }
                    .onFailure(onError)
            },
            ContextCompat.getMainExecutor(appContext)
        )
    }

    private companion object {
        const val MIN_SPEED = 0.1f
        const val MAX_SPEED = 5f
    }
}
