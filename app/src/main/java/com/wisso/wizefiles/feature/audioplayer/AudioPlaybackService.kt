// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.audioplayer

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.wisso.wizefiles.core.files.provider.legacy.fileProviderUri
import com.wisso.wizefiles.feature.playback.AudioFxEngine
import com.wisso.wizefiles.feature.playback.FallbackMediaPlayer
import com.wisso.wizefiles.storage.path.RawAppPath
import com.wisso.wizefiles.storage.path.toLegacyPathOrNull

@UnstableApi
class AudioPlaybackService : MediaSessionService() {
    private lateinit var player: FallbackMediaPlayer
    private var mediaSession: MediaSession? = null
    private var activeSessionId: String? = null
    private val audioFxEngine by lazy { AudioFxEngine(applicationContext) }

    // A-B loop state (VLC-style section repeat). Polled on the main handler so
    // it works for both the Media3 and the LibVLC fallback engines, and keeps
    // working while the player screen is closed.
    private var abStartMs = -1L
    private var abEndMs = -1L
    private val abHandler = Handler(Looper.getMainLooper())
    private val abRunnable = object : Runnable {
        override fun run() {
            val start = abStartMs
            val end = abEndMs
            if (start >= 0L && end > start && player.currentPosition >= end) {
                player.seekTo(start)
            }
            if (abEndMs > abStartMs && abStartMs >= 0L) {
                abHandler.postDelayed(this, AB_CHECK_INTERVAL_MS)
            }
        }
    }

    private val sessionCallback = object : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            if (!AudioPlaybackControllerPolicy.isAllowed(
                    appPackageName = packageName,
                    controllerPackageName = controller.packageName,
                    isTrusted = controller.isTrusted
                )
            ) {
                return MediaSession.ConnectionResult.reject()
            }
            val commandsBuilder = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
            if (AudioPlaybackControllerPolicy.canUseCustomCommands(packageName, controller.packageName)) {
                commandsBuilder
                    .add(SessionCommand(COMMAND_LOAD_SESSION, Bundle.EMPTY))
                    .add(SessionCommand(COMMAND_STOP_PLAYBACK, Bundle.EMPTY))
                    .add(SessionCommand(COMMAND_APPLY_AUDIO_FX, Bundle.EMPTY))
                    .add(SessionCommand(COMMAND_SET_AB_LOOP, Bundle.EMPTY))
                    .add(SessionCommand(COMMAND_CLEAR_AB_LOOP, Bundle.EMPTY))
            }
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commandsBuilder.build())
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            if (!AudioPlaybackControllerPolicy.canUseCustomCommands(packageName, controller.packageName)) {
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
            }
            val result = when (customCommand.customAction) {
                COMMAND_LOAD_SESSION -> {
                    val sessionId = args.getString(ARG_SESSION_ID)
                    if (sessionId != null && loadSession(sessionId)) {
                        SessionResult.RESULT_SUCCESS
                    } else {
                        SessionResult.RESULT_ERROR_BAD_VALUE
                    }
                }
                COMMAND_STOP_PLAYBACK -> {
                    stopPlaybackAndService()
                    SessionResult.RESULT_SUCCESS
                }
                COMMAND_APPLY_AUDIO_FX -> {
                    audioFxEngine.applyFromPrefs(player)
                    SessionResult.RESULT_SUCCESS
                }
                COMMAND_SET_AB_LOOP -> {
                    setAbLoop(
                        startMs = args.getLong(ARG_AB_START_MS, -1L),
                        endMs = args.getLong(ARG_AB_END_MS, -1L)
                    )
                    SessionResult.RESULT_SUCCESS
                }
                COMMAND_CLEAR_AB_LOOP -> {
                    clearAbLoop()
                    SessionResult.RESULT_SUCCESS
                }
                else -> SessionResult.RESULT_ERROR_NOT_SUPPORTED
            }
            return Futures.immediateFuture(SessionResult(result))
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) player.pause()
            if (playbackState == Player.STATE_READY) audioFxEngine.applyFromPrefs(player)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // A loop range belongs to one track; moving on clears it.
            clearAbLoop()
        }
    }

    /** Stores the A-B range; the loop becomes active once point B is after point A. */
    private fun setAbLoop(startMs: Long, endMs: Long) {
        abStartMs = startMs
        abEndMs = endMs
        abHandler.removeCallbacks(abRunnable)
        if (abStartMs >= 0L && abEndMs > abStartMs) {
            abHandler.postDelayed(abRunnable, AB_CHECK_INTERVAL_MS)
        }
    }

    private fun clearAbLoop() {
        abStartMs = -1L
        abEndMs = -1L
        abHandler.removeCallbacks(abRunnable)
    }

    override fun onCreate() {
        super.onCreate()
        player = FallbackMediaPlayer.create(
            context = this,
            audioAttributes = AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build()
        ).apply {
            repeatMode = Player.REPEAT_MODE_OFF
            shuffleModeEnabled = false
            addListener(playerListener)
        }
        mediaSession = MediaSession.Builder(this, player)
            .setCallback(sessionCallback)
            .setSessionActivity(nowPlayingPendingIntent())
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        if (isAllowed(controllerInfo)) {
            mediaSession
        } else {
            null
        }

    private fun isAllowed(controller: MediaSession.ControllerInfo): Boolean =
        AudioPlaybackControllerPolicy.isAllowed(
            appPackageName = packageName,
            controllerPackageName = controller.packageName,
            isTrusted = controller.isTrusted
        )

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) stopPlaybackAndService()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        abHandler.removeCallbacks(abRunnable)
        player.removeListener(playerListener)
        val sessionId = activeSessionId
        activeSessionId = null
        AudioPlaybackRuntimeStore.clear(sessionId)
        AudioPlaybackSessionStore.remove(sessionId)
        mediaSession?.release()
        mediaSession = null
        audioFxEngine.release()
        player.release()
        super.onDestroy()
    }

    private fun loadSession(sessionId: String): Boolean {
        if (sessionId == activeSessionId && player.mediaItemCount > 0) return true
        val playbackSession = AudioPlaybackSessionStore.get(sessionId) ?: return false
        val mediaItems = playbackSession.items.mapIndexedNotNull { sourceIndex, item ->
            item.toMediaItem(sourceIndex)
        }
        if (mediaItems.isEmpty()) return false
        val requestedSourceIndex = playbackSession.initialIndex
        val playerIndex = mediaItems.indexOfFirst {
            it.mediaId.toIntOrNull() == requestedSourceIndex
        }.coerceAtLeast(0)
        val previousSessionId = activeSessionId
        activeSessionId = sessionId
        AudioPlaybackRuntimeStore.setActiveSession(sessionId)
        if (previousSessionId != null && previousSessionId != sessionId) {
            AudioPlaybackSessionStore.remove(previousSessionId)
        }
        player.setMediaItems(enrichInitialItem(mediaItems, playerIndex, playbackSession), playerIndex, 0L)
        player.prepare()
        player.play()
        return true
    }

    private fun enrichInitialItem(
        mediaItems: List<MediaItem>,
        playerIndex: Int,
        playbackSession: AudioPlaybackSession
    ): List<MediaItem> {
        val target = mediaItems.getOrNull(playerIndex) ?: return mediaItems
        val sourceIndex = target.mediaId.toIntOrNull() ?: return mediaItems
        val sourceItem = playbackSession.items.getOrNull(sourceIndex) ?: return mediaItems
        val sourceUri = try {
            sourceItem.path.toLegacyPathOrNull()
        } catch (_: RuntimeException) {
            null
        }?.fileProviderUri ?: sourceItem.streamUri() ?: return mediaItems
        val enriched = runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(this, sourceUri)
                val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                val artwork = runCatching { retriever.embeddedPicture }.getOrNull()
                val metadataBuilder = MediaMetadata.Builder()
                if (!title.isNullOrBlank()) metadataBuilder.setTitle(title)
                if (!artist.isNullOrBlank()) metadataBuilder.setArtist(artist)
                if (!album.isNullOrBlank()) metadataBuilder.setAlbumTitle(album)
                if (artwork != null && artwork.isNotEmpty()) {
                    metadataBuilder.setArtworkData(artwork)
                }
                target.buildUpon().setMediaMetadata(metadataBuilder.build()).build()
            } finally {
                runCatching { retriever.release() }
            }
        }.getOrNull() ?: return mediaItems
        return mediaItems.toMutableList().apply { set(playerIndex, enriched) }
    }

    private fun AudioPlaybackItem.toMediaItem(sourceIndex: Int): MediaItem? {
        val legacyPath = try {
            path.toLegacyPathOrNull()
        } catch (_: RuntimeException) {
            null
        }
        val uri = legacyPath?.fileProviderUri ?: streamUri() ?: return null
        return MediaItem.Builder()
            .setMediaId(sourceIndex.toString())
            .setUri(uri)
            .setMimeType(mimeType.value)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setDisplayTitle(userFacingName)
                    .build()
            )
            .build()
    }

    /** Direct stream URI for URL items (Open URL / network shares). */
    private fun AudioPlaybackItem.streamUri(): Uri? {
        val raw = (path as? RawAppPath)?.rawPath ?: return null
        val scheme = raw.substringBefore("://", "").lowercase()
        if (scheme !in STREAM_URL_SCHEMES) return null
        return runCatching { Uri.parse(raw) }.getOrNull()
    }

    private fun stopPlaybackAndService() {
        player.stop()
        player.clearMediaItems()
        stopSelf()
    }

    private fun nowPlayingPendingIntent(): PendingIntent =
        PendingIntent.getActivity(
            this,
            0,
            Intent(this, AudioPlayerActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    companion object {
        internal const val COMMAND_LOAD_SESSION =
            "com.wisso.wizefiles.command.LOAD_AUDIO_PLAYBACK_SESSION"
        internal const val COMMAND_STOP_PLAYBACK =
            "com.wisso.wizefiles.command.STOP_AUDIO_PLAYBACK"
        internal const val COMMAND_APPLY_AUDIO_FX =
            "com.wisso.wizefiles.command.APPLY_AUDIO_FX"
        internal const val COMMAND_SET_AB_LOOP =
            "com.wisso.wizefiles.command.SET_AB_LOOP"
        internal const val COMMAND_CLEAR_AB_LOOP =
            "com.wisso.wizefiles.command.CLEAR_AB_LOOP"
        internal const val ARG_AB_START_MS =
            "com.wisso.wizefiles.argument.AB_START_MS"
        internal const val ARG_AB_END_MS =
            "com.wisso.wizefiles.argument.AB_END_MS"
        private const val AB_CHECK_INTERVAL_MS = 250L
        internal const val ARG_SESSION_ID =
            "com.wisso.wizefiles.argument.AUDIO_PLAYBACK_SESSION_ID"
    }
}

internal object AudioPlaybackControllerPolicy {
    fun isAllowed(
        appPackageName: String,
        controllerPackageName: String,
        isTrusted: Boolean
    ): Boolean = controllerPackageName == appPackageName || isTrusted

    fun canUseCustomCommands(
        appPackageName: String,
        controllerPackageName: String
    ): Boolean = controllerPackageName == appPackageName
}
