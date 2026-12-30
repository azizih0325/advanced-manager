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
import android.bluetooth.BluetoothA2dp
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.wisso.wizefiles.R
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

    // A-B loop state (section repeat). Polled on the main handler so
    // it works for both the Media3 and the mpv fallback engines, and keeps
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

    // Settings-driven playback behavior (MusicPlayerSettingsStore): ReplayGain
    // base volume, crossfade fade-out gain, desktop lyrics overlay, headset events.
    private var activeItems: List<AudioPlaybackItem> = emptyList()
    private var baseGain = 1f
    private var fadeGain = 1f
    private var crossfadeMs = 0L
    private var pauseForGapless = false
    private var desktopLyricsView: TextView? = null
    private var headsetClickCount = 0
    private val headsetClickRunnable = Runnable {
        val clicks = headsetClickCount
        headsetClickCount = 0
        when (clicks) {
            1 -> if (player.isPlaying) player.pause() else player.play()
            2 -> player.seekToNextMediaItem()
            else -> if (clicks >= 3) player.seekToPreviousMediaItem()
        }
    }
    private val crossfadeRunnable = object : Runnable {
        override fun run() {
            if (crossfadeMs > 0L && player.isPlaying) {
                val duration = player.duration
                val remaining = duration - player.currentPosition
                if (duration > 0L && remaining > 0L && remaining <= crossfadeMs) {
                    fadeGain = (remaining.toFloat() / crossfadeMs.toFloat())
                        .coerceIn(0f, 1f)
                    updatePlayerVolume()
                }
            }
            if (crossfadeMs > 0L) {
                abHandler.postDelayed(this, CROSSFADE_CHECK_MS)
            }
        }
    }
    private val headsetReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_HEADSET_PLUG -> {
                    val plugged = intent.getIntExtra("state", 0) == 1
                    if (plugged &&
                        MusicPlayerSettingsStore.autoPlayWired(this@AudioPlaybackService)
                    ) {
                        player.play()
                    }
                    if (!plugged &&
                        MusicPlayerSettingsStore.autoStopWired(this@AudioPlaybackService)
                    ) {
                        player.pause()
                    }
                }

                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED -> {
                    when (
                        intent.getIntExtra(
                            BluetoothA2dp.EXTRA_STATE,
                            BluetoothA2dp.STATE_DISCONNECTED
                        )
                    ) {
                        BluetoothA2dp.STATE_CONNECTED ->
                            if (
                                MusicPlayerSettingsStore.autoPlayBluetooth(
                                    this@AudioPlaybackService
                                )
                            ) {
                                player.play()
                            }

                        BluetoothA2dp.STATE_DISCONNECTED ->
                            if (
                                MusicPlayerSettingsStore.autoStopBluetooth(
                                    this@AudioPlaybackService
                                )
                            ) {
                                player.pause()
                            }
                    }
                }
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
                    .add(SessionCommand(COMMAND_SET_SPEED_PITCH, Bundle.EMPTY))
                    .add(SessionCommand(COMMAND_QUEUE_REMOVE, Bundle.EMPTY))
                    .add(SessionCommand(COMMAND_QUEUE_MOVE, Bundle.EMPTY))
                    .add(SessionCommand(COMMAND_QUEUE_CLEAR, Bundle.EMPTY))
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
                COMMAND_SET_SPEED_PITCH -> {
                    player.playbackParameters = PlaybackParameters(
                        args.getFloat(ARG_SPEED, 1f),
                        args.getFloat(ARG_PITCH, 1f)
                    )
                    SessionResult.RESULT_SUCCESS
                }
                COMMAND_QUEUE_REMOVE -> {
                    if (removeFromQueue(args.getInt(ARG_QUEUE_INDEX, -1))) {
                        SessionResult.RESULT_SUCCESS
                    } else {
                        SessionResult.RESULT_ERROR_BAD_VALUE
                    }
                }
                COMMAND_QUEUE_MOVE -> {
                    if (moveInQueue(
                            args.getInt(ARG_QUEUE_FROM, -1),
                            args.getInt(ARG_QUEUE_TO, -1)
                        )
                    ) {
                        SessionResult.RESULT_SUCCESS
                    } else {
                        SessionResult.RESULT_ERROR_BAD_VALUE
                    }
                }
                COMMAND_QUEUE_CLEAR -> {
                    if (clearQueue()) {
                        SessionResult.RESULT_SUCCESS
                    } else {
                        SessionResult.RESULT_ERROR_BAD_VALUE
                    }
                }
                else -> SessionResult.RESULT_ERROR_NOT_SUPPORTED
            }
            return Futures.immediateFuture(SessionResult(result))
        }

        override fun onMediaButtonEvent(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo,
            intent: Intent
        ): Boolean {
            if (
                MusicPlayerSettingsStore.headsetControlMode(this@AudioPlaybackService) !=
                MusicPlayerSettingsStore.HeadsetControlMode.DOUBLE_NEXT
            ) {
                return false
            }
            @Suppress("DEPRECATION")
            val keyEvent = intent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT)
                ?: return false
            if (keyEvent.action != KeyEvent.ACTION_DOWN) return true
            val isClickKey = keyEvent.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ||
                keyEvent.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY ||
                keyEvent.keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE ||
                keyEvent.keyCode == KeyEvent.KEYCODE_HEADSETHOOK
            if (!isClickKey) return false
            headsetClickCount++
            abHandler.removeCallbacks(headsetClickRunnable)
            abHandler.postDelayed(headsetClickRunnable, HEADSET_CLICK_WINDOW_MS)
            return true
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) player.pause()
            if (playbackState == Player.STATE_READY) {
                audioFxEngine.applyFromPrefs(player)
                applyReplayGainForCurrentItem()
            }
            MusicWidgetProvider.updateAll(this@AudioPlaybackService, player.isPlaying)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // A loop range belongs to one track; moving on clears it.
            clearAbLoop()
            fadeGain = 1f
            updatePlayerVolume()
            MusicWidgetProvider.updateAll(this@AudioPlaybackService, player.isPlaying)
            if (
                !MusicPlayerSettingsStore.gaplessPlayback(this@AudioPlaybackService) &&
                    reason == TRANSITION_REASON_AUTO && player.isPlaying
            ) {
                // Gapless off: brief audible gap between automatic tracks.
                pauseForGapless = true
                player.pause()
                abHandler.postDelayed({
                    if (pauseForGapless) {
                        pauseForGapless = false
                        player.play()
                    }
                }, GAPLESS_PAUSE_MS)
            }
        }

        override fun onMediaMetadataChanged(metadata: MediaMetadata) {
            updateDesktopLyrics()
        }
    }

    /**
     * Default Media3 notification with the queue position ("3 of 25") shown in
     * the subtitle. The position is recomputed from the player every time the
     * notification is rebuilt, so it stays correct after skips, shuffle and
     * queue edits. The same text is baked into metadata.subtitle for legacy
     * surfaces and appended to the artist for the system media panel: on
     * Android 13+ the lock-screen/shade panel renders its subtitle line from
     * METADATA_KEY_ARTIST only and ignores DISPLAY_SUBTITLE (verified in
     * AOSP MediaDataManager), so the position must live in the artist to be
     * visible there. The player screen strips the suffix for display.
     *
     * Transport order is the standard previous / play-pause / next, in both
     * LTR and RTL locales. Verified against AOSP: the framework media
     * notification templates (notification_template_material_media.xml and
     * the 2025 template) force the media_actions row to layoutDirection=ltr,
     * so the system never mirrors it, and Media3's skip icons are not
     * auto-mirrored either. Reversing the list for RTL (an earlier build)
     * therefore swapped the buttons visually; do not reintroduce it.
     */
    private inner class TrackPositionNotificationProvider(context: Context) :
        DefaultMediaNotificationProvider(context) {

        override fun getNotificationContentTitle(metadata: MediaMetadata): CharSequence? =
            super.getNotificationContentTitle(metadata) ?: metadata.displayTitle

        override fun getNotificationContentText(metadata: MediaMetadata): CharSequence? {
            val position = currentTrackPositionText()
            val parts = mutableListOf<String>()
            metadata.artist?.toString()?.takeIf { it.isNotBlank() }?.let { rawArtist ->
                val artist = if (position != null) {
                    rawArtist.removeSuffix(" \u2022 $position")
                } else {
                    rawArtist
                }
                if (artist.isNotBlank() && artist != position && artist !in parts) {
                    parts += artist
                }
            }
            if (position.isNullOrBlank()) {
                metadata.subtitle?.toString()?.takeIf { it.isNotBlank() }?.let { subtitle ->
                    if (subtitle !in parts) parts += subtitle
                }
            } else if (position !in parts) {
                parts += position
            }
            return parts.joinToString(" \u2022 ").takeIf { it.isNotBlank() }
                ?: super.getNotificationContentText(metadata)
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

    private fun libraryPendingIntent(): PendingIntent {
        val intent = Intent(this, MusicLibraryActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        return PendingIntent.getActivity(
            this,
            LIBRARY_INTENT_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun clearAbLoop() {
        abStartMs = -1L
        abEndMs = -1L
        abHandler.removeCallbacks(abRunnable)
    }

    private fun updatePlayerVolume() {
        if (!::player.isInitialized) return
        runCatching { player.volume = (baseGain * fadeGain).coerceIn(0f, 1f) }
    }

    /**
     * Applies ReplayGain (per-file tag gain + preamp) as the base volume of
     * the current track. Positive gains above unity are capped by the
     * player volume range; negative gains (the common case) apply fully.
     */
    private fun applyReplayGainForCurrentItem() {
        val mode = MusicPlayerSettingsStore.replayGainMode(this)
        val preampDb = MusicPlayerSettingsStore.replayGainPreampDb(this).toFloat()
        if (mode == MusicPlayerSettingsStore.ReplayGainMode.NONE && preampDb == 0f) {
            baseGain = 1f
            updatePlayerVolume()
            return
        }
        val sourceIndex = player.currentMediaItem?.mediaId?.toIntOrNull() ?: -1
        val path = activeItems.getOrNull(sourceIndex)?.path?.rawPath
        val tags = path?.let { ReplayGainStore.tags(this, it) }
        val tagGainDb = when (mode) {
            MusicPlayerSettingsStore.ReplayGainMode.TRACK -> tags?.trackDb
            MusicPlayerSettingsStore.ReplayGainMode.ALBUM ->
                tags?.albumDb ?: tags?.trackDb
            MusicPlayerSettingsStore.ReplayGainMode.NONE -> null
        }
        val totalDb = ((tagGainDb ?: 0f) + preampDb).coerceIn(-20f, 20f)
        baseGain = Math.pow(10.0, totalDb / 20.0).toFloat().coerceIn(0.05f, 2f)
        updatePlayerVolume()
    }

    private fun isBluetoothOutputActive(): Boolean {
        val audioManager = getSystemService(AudioManager::class.java) ?: return false
        return audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { device ->
            device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                device.type == AudioDeviceInfo.TYPE_HEARING_AID
        }
    }

    /** Floating desktop-lyrics style overlay with the current track/artist. */
    private fun updateDesktopLyrics() {
        if (!MusicPlayerSettingsStore.desktopLyrics(this)) {
            removeDesktopLyrics()
            return
        }
        if (!MusicPlayerSettingsStore.bluetoothLyrics(this) && isBluetoothOutputActive()) {
            removeDesktopLyrics()
            return
        }
        if (!android.provider.Settings.canDrawOverlays(this)) return
        val metadata = runCatching { player.mediaMetadata }.getOrNull()
        val artist = metadata?.artist?.toString().orEmpty()
        val title = (metadata?.title ?: metadata?.displayTitle)?.toString().orEmpty()
        val text = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" - ")
            .ifBlank {
                activeItems.getOrNull(player.currentMediaItemIndex)
                    ?.userFacingName.orEmpty()
            }
        if (text.isBlank()) return
        val windowManager = getSystemService(WindowManager::class.java) ?: return
        val existing = desktopLyricsView
        if (existing != null) {
            existing.text = text
            return
        }
        val view = TextView(this).apply {
            this.text = text
            textSize = 15f
            setTextColor(android.graphics.Color.WHITE)
            setPadding(28, 14, 28, 14)
            background = GradientDrawable().apply {
                cornerRadius = 32f
                setColor(0xCC000000.toInt())
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = 140
        }
        runCatching {
            windowManager.addView(view, params)
            desktopLyricsView = view
        }
    }

    private fun removeDesktopLyrics() {
        val view = desktopLyricsView ?: return
        desktopLyricsView = null
        runCatching { getSystemService(WindowManager::class.java)?.removeView(view) }
    }

    override fun onCreate() {
        super.onCreate()
        player = FallbackMediaPlayer.create(
            context = this,
            audioAttributes = AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            handleAudioFocus = MusicPlayerSettingsStore.allowOtherAudio(this)
        ).apply {
            repeatMode = Player.REPEAT_MODE_OFF
            shuffleModeEnabled = false
            addListener(playerListener)
        }
        setMediaNotificationProvider(TrackPositionNotificationProvider(this))
        mediaSession = MediaSession.Builder(this, player)
            .setCallback(sessionCallback)
            .setSessionActivity(
                if (MusicPlayerSettingsStore.lockScreenPlaying(this)) {
                    nowPlayingPendingIntent()
                } else {
                    libraryPendingIntent()
                }
            )
            .build()
        val headsetFilter = IntentFilter().apply {
            addAction(Intent.ACTION_HEADSET_PLUG)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
        }
        runCatching {
            ContextCompat.registerReceiver(
                this,
                headsetReceiver,
                headsetFilter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }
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
        abHandler.removeCallbacks(crossfadeRunnable)
        pauseForGapless = false
        abHandler.removeCallbacks(headsetClickRunnable)
        removeDesktopLyrics()
        runCatching { unregisterReceiver(headsetReceiver) }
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
        activeItems = playbackSession.items
        val builtItems = playbackSession.items.mapIndexedNotNull { sourceIndex, item ->
            item.toMediaItem(sourceIndex)
        }
        // Bake the 1-based queue position into every item's subtitle so the
        // lock-screen media controls (which read MediaMetadata directly) show
        // "current track of total" as well as the notification shade.
        val mediaItems = builtItems.mapIndexed { queueIndex, item ->
            val positionText = trackPositionText(queueIndex + 1, builtItems.size)
            if (positionText == null) {
                item
            } else {
                val metadata = item.mediaMetadata?.buildUpon()
                    ?.setSubtitle(positionText)
                    ?.build()
                    ?: MediaMetadata.Builder().setSubtitle(positionText).build()
                item.buildUpon().setMediaMetadata(metadata).build()
            }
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
        crossfadeMs = MusicPlayerSettingsStore.crossfadeSeconds(this) * 1000L
        abHandler.removeCallbacks(crossfadeRunnable)
        if (crossfadeMs > 0L) {
            abHandler.postDelayed(crossfadeRunnable, CROSSFADE_CHECK_MS)
        }
        applyReplayGainForCurrentItem()
        updateDesktopLyrics()
        return true
    }

    /** Removes one queue entry (never the currently playing track). */
    private fun removeFromQueue(sourceIndex: Int): Boolean {
        if (sourceIndex !in activeItems.indices) return false
        val currentSourceIndex = player.currentMediaItem?.mediaId?.toIntOrNull() ?: return false
        if (sourceIndex == currentSourceIndex) return false
        val newItems = activeItems.toMutableList().apply { removeAt(sourceIndex) }
        return rebuildQueue(newItems)
    }

    /** Moves one queue entry to a new position. */
    private fun moveInQueue(fromIndex: Int, toIndex: Int): Boolean {
        if (fromIndex !in activeItems.indices || toIndex !in activeItems.indices) return false
        if (fromIndex == toIndex) return true
        val newItems = activeItems.toMutableList()
        val moved = newItems.removeAt(fromIndex)
        newItems.add(toIndex, moved)
        return rebuildQueue(newItems)
    }

    /** Clears the queue down to just the currently playing track. */
    private fun clearQueue(): Boolean {
        if (activeItems.size <= 1) return true
        val currentSourceIndex = player.currentMediaItem?.mediaId?.toIntOrNull() ?: return false
        val currentItem = activeItems.getOrNull(currentSourceIndex) ?: return false
        return rebuildQueue(listOf(currentItem))
    }

    /**
     * Applies a queue edit by rebuilding the playlist with fresh sequential
     * mediaIds (mediaId == queue index, the invariant the activity and the
     * notification position text rely on), preserving the current track,
     * position and playback state. Items that cannot be built are dropped
     * from both the playlist and the stored session so every view agrees.
     */
    private fun rebuildQueue(newItems: List<AudioPlaybackItem>): Boolean {
        val currentSourceIndex = player.currentMediaItem?.mediaId?.toIntOrNull() ?: return false
        val currentItem = activeItems.getOrNull(currentSourceIndex) ?: return false
        val filtered = mutableListOf<AudioPlaybackItem>()
        val built = mutableListOf<MediaItem>()
        newItems.forEach { item ->
            val mediaItem = item.toMediaItem(filtered.size)
            if (mediaItem != null) {
                filtered += item
                built += mediaItem
            }
        }
        if (built.isEmpty()) return false
        val newIndex = filtered.indexOfFirst { it.path == currentItem.path }.coerceAtLeast(0)
        val withSubtitles = built.mapIndexed { queueIndex, item ->
            val positionText = trackPositionText(queueIndex + 1, built.size)
            if (positionText == null) {
                item
            } else {
                val metadata = item.mediaMetadata?.buildUpon()
                    ?.setSubtitle(positionText)
                    ?.build()
                    ?: MediaMetadata.Builder().setSubtitle(positionText).build()
                item.buildUpon().setMediaMetadata(metadata).build()
            }
        }
        val rebuiltSession = AudioPlaybackSession(filtered, newIndex)
        val enriched = enrichInitialItem(withSubtitles, newIndex, rebuiltSession)
        val savedPosition = player.currentPosition.coerceAtLeast(0L)
        val savedPlayWhenReady = player.playWhenReady
        val savedRepeatMode = player.repeatMode
        val savedShuffle = player.shuffleModeEnabled
        val savedParameters = player.playbackParameters
        val savedVolume = player.volume
        activeItems = filtered
        AudioPlaybackSessionStore.replace(activeSessionId, filtered, newIndex)
        player.setMediaItems(enriched, newIndex, savedPosition)
        player.prepare()
        player.repeatMode = savedRepeatMode
        player.shuffleModeEnabled = savedShuffle
        player.playbackParameters = savedParameters
        player.volume = savedVolume
        player.playWhenReady = savedPlayWhenReady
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
                val classicNotification =
                    MusicPlayerSettingsStore.classicNotification(this@AudioPlaybackService)
                val statusBarLyrics =
                    MusicPlayerSettingsStore.statusBarLyrics(this@AudioPlaybackService)
                var artistForMetadata: String? = null
                if (classicNotification) {
                    val combinedTitle = listOfNotNull(
                        artist?.takeIf { it.isNotBlank() },
                        title?.takeIf { it.isNotBlank() }
                    ).joinToString(" - ")
                    if (combinedTitle.isNotBlank()) {
                        metadataBuilder.setTitle(combinedTitle)
                    }
                    if (!album.isNullOrBlank()) artistForMetadata = album
                } else if (
                    statusBarLyrics && !artist.isNullOrBlank() && !title.isNullOrBlank()
                ) {
                    artistForMetadata = "$artist \u2022 $title"
                } else if (!artist.isNullOrBlank()) {
                    artistForMetadata = artist
                }
                if (!album.isNullOrBlank()) metadataBuilder.setAlbumTitle(album)
                val positionText = trackPositionText(playerIndex + 1, mediaItems.size)
                if (positionText != null) metadataBuilder.setSubtitle(positionText)
                // The system media panel renders its subtitle line from the
                // artist only (Android 13+ ignores DISPLAY_SUBTITLE), so the
                // queue position is appended here to become visible on the
                // lock screen / shade panel. The player screen strips it.
                if (!artistForMetadata.isNullOrBlank()) {
                    val withPosition = if (positionText != null) {
                        "$artistForMetadata \u2022 $positionText"
                    } else {
                        artistForMetadata
                    }
                    metadataBuilder.setArtist(withPosition)
                }
                val includeArtwork =
                    MusicPlayerSettingsStore.coloredNotification(this@AudioPlaybackService) &&
                        MusicPlayerSettingsStore.lockArtwork(this@AudioPlaybackService) !=
                        MusicPlayerSettingsStore.LockArtwork.NONE
                if (includeArtwork && artwork != null && artwork.isNotEmpty()) {
                    metadataBuilder.setArtworkData(artwork)
                }
                target.buildUpon().setMediaMetadata(metadataBuilder.build()).build()
            } finally {
                runCatching { retriever.release() }
            }
        }.getOrNull() ?: return mediaItems
        return mediaItems.toMutableList().apply { set(playerIndex, enriched) }
    }

    private fun trackPositionText(oneBasedIndex: Int, totalCount: Int): String? {
        if (totalCount <= 0 || oneBasedIndex !in 1..totalCount) return null
        return getString(R.string.audio_player_position, oneBasedIndex, totalCount)
    }

    /** Live position text for the current item, or null when nothing is loaded. */
    private fun currentTrackPositionText(): String? {
        if (!::player.isInitialized) return null
        val totalCount = player.mediaItemCount
        if (totalCount <= 0) return null
        val sourceIndex = player.currentMediaItem?.mediaId?.toIntOrNull()
        val oneBasedIndex = if (sourceIndex != null && sourceIndex in 0 until totalCount) {
            sourceIndex + 1
        } else {
            player.currentMediaItemIndex + 1
        }
        return trackPositionText(oneBasedIndex, totalCount)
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
        removeDesktopLyrics()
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
        internal const val COMMAND_SET_SPEED_PITCH =
            "com.wisso.wizefiles.command.SET_SPEED_PITCH"
        internal const val COMMAND_QUEUE_REMOVE =
            "com.wisso.wizefiles.command.QUEUE_REMOVE"
        internal const val COMMAND_QUEUE_MOVE =
            "com.wisso.wizefiles.command.QUEUE_MOVE"
        internal const val COMMAND_QUEUE_CLEAR =
            "com.wisso.wizefiles.command.QUEUE_CLEAR"
        internal const val ARG_QUEUE_INDEX = "com.wisso.wizefiles.argument.QUEUE_INDEX"
        internal const val ARG_QUEUE_FROM = "com.wisso.wizefiles.argument.QUEUE_FROM"
        internal const val ARG_QUEUE_TO = "com.wisso.wizefiles.argument.QUEUE_TO"
        internal const val ARG_SPEED = "com.wisso.wizefiles.argument.SPEED"
        internal const val ARG_PITCH = "com.wisso.wizefiles.argument.PITCH"
        internal const val ARG_AB_START_MS =
            "com.wisso.wizefiles.argument.AB_START_MS"
        internal const val ARG_AB_END_MS =
            "com.wisso.wizefiles.argument.AB_END_MS"
        private const val AB_CHECK_INTERVAL_MS = 250L
        private const val CROSSFADE_CHECK_MS = 200L
        private const val HEADSET_CLICK_WINDOW_MS = 450L
        private const val GAPLESS_PAUSE_MS = 400L
        private const val LIBRARY_INTENT_REQUEST_CODE = 4102
        internal const val ARG_SESSION_ID =
            "com.wisso.wizefiles.argument.AUDIO_PLAYBACK_SESSION_ID"
        private const val TRANSITION_REASON_AUTO = 1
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
