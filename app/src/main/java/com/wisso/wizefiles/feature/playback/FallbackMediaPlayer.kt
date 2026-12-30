// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.SurfaceTexture
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dev.jdtech.mpv.MPVLib
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.pow

/**
 * Keeps Media3 as the primary playback backend and activates libmpv only for parser/decoder
 * capability failures. The wrapper remains the single [Player] exposed to PlayerView and
 * MediaSession, so controllers, queues, notifications, and transport controls do not change
 * owners when fallback is needed.
 *
 * The mpv binding (options, property observers, surface attach) follows the patterns used by
 * the open-source REX-Player/mpvEx lineage (Apache-2.0) on top of dev.jdtech.mpv.MPVLib.
 * It replaced the previous LibVLC fallback engine; the public API is unchanged.
 */
@UnstableApi
class FallbackMediaPlayer private constructor(
    private val appContext: Context,
    private val media3Player: ExoPlayer,
    private val errorBridge: Media3ErrorBridge,
    private var fallbackAudioAttributes: AudioAttributes,
    private val stereoBalanceProcessor: StereoBalanceAudioProcessor,
    private val handleAudioFocus: Boolean = true
) : ForwardingSimpleBasePlayer(media3Player) {
    private var mpvEngine: MpvEngine? = null
    private var fallbackActive = false
    private var fallbackIndex = C.INDEX_UNSET
    private var fallbackPlayWhenReady = false
    private var fallbackSpeed = 1f
    private var fallbackState = Player.STATE_IDLE
    private var fallbackLoading = false
    private var fallbackSuppressed = false
    private var fallbackError: PlaybackException? = null
    private var videoOutput: Any? = null
    private var released = false

    private val audioFocus = FallbackAudioFocus(
        context = appContext,
        attributes = { fallbackAudioAttributes },
        onTransientLoss = {
            if (fallbackActive) {
                fallbackSuppressed = true
                mpvEngine?.pause()
                invalidateState()
            }
        },
        onPermanentLoss = {
            if (fallbackActive) {
                fallbackPlayWhenReady = false
                fallbackSuppressed = false
                mpvEngine?.pause()
                invalidateState()
            }
        },
        onGain = {
            if (fallbackActive && fallbackPlayWhenReady) {
                fallbackSuppressed = false
                mpvEngine?.play()
                invalidateState()
            }
        }
    )

    init {
        errorBridge.onError = ::onMedia3Error
    }

    /** Current native audio session id, or C.AUDIO_SESSION_ID_UNSET while the sink is not ready. */
    fun audioSessionId(): Int = media3Player.audioSessionId

    /** Sets the software stereo balance (-1f left .. 1f right) applied in the audio sink chain. */
    fun setStereoBalance(balance: Float) {
        stereoBalanceProcessor.balance = balance
    }

    /** Booster pre-gain (dB) applied in the software sink chain before balance. */
    fun setFxGainDb(gainDb: Float) {
        stereoBalanceProcessor.gainDb = gainDb
    }

    private var pendingFxSettings: AudioFxSettings? = null

    /**
     * Latest user audio-FX settings, mirrored into the mpv fallback engine
     * (whose output platform effects cannot reach) as an audio-filter equalizer
     * chain. Applied immediately when fallback is active and re-applied when the
     * fallback engine is created later.
     */
    fun setAudioFxSettings(settings: AudioFxSettings) {
        pendingFxSettings = settings
        mpvEngine?.applyAudioFxSettings(settings)
    }

    override fun getState(): State {
        val base = super.getState()
        if (!fallbackActive) return base
        val engine = mpvEngine
        val state = base.buildUpon()
            .setPlayerError(fallbackError)
            .setPlaybackState(if (fallbackError == null) fallbackState else Player.STATE_IDLE)
            .setIsLoading(fallbackError == null && fallbackLoading)
            .setPlayWhenReady(
                fallbackPlayWhenReady,
                Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
            )
            .setPlaybackSuppressionReason(
                if (fallbackSuppressed) {
                    Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS
                } else {
                    Player.PLAYBACK_SUPPRESSION_REASON_NONE
                }
            )
            .setPlaybackParameters(PlaybackParameters(fallbackSpeed))
            .setCurrentMediaItemIndex(fallbackIndex)
            .setContentPositionMs { engine?.positionMs ?: 0L }
            .setContentBufferedPositionMs { engine?.positionMs ?: 0L }
            .setTotalBufferedDurationMs { 0L }

        if (media3Player.mediaItemCount > 0) {
            state.setPlaylist(
                (0 until media3Player.mediaItemCount).map { index ->
                    val item = media3Player.getMediaItemAt(index)
                    MediaItemData.Builder("mpv:$index:${item.mediaId}")
                        .setMediaItem(item)
                        .setMediaMetadata(metadataFor(index, item))
                        .setDurationUs(
                            if (index == fallbackIndex) durationUs(engine?.durationMs ?: -1L)
                            else C.TIME_UNSET
                        )
                        .setIsSeekable(index == fallbackIndex && engine?.isSeekable == true)
                        .build()
                }
            )
        }
        return state.build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (!fallbackActive) return super.handleSetPlayWhenReady(playWhenReady)
        fallbackPlayWhenReady = playWhenReady
        fallbackSuppressed = false
        if (playWhenReady) {
            if (audioFocus.request()) mpvEngine?.play() else fallbackPlayWhenReady = false
        } else {
            mpvEngine?.pause()
            audioFocus.abandon()
        }
        invalidateState()
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        if (!fallbackActive) return super.handlePrepare()
        if (fallbackState == Player.STATE_IDLE || fallbackState == Player.STATE_ENDED) {
            retryCurrentFallback()
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        if (!fallbackActive) return super.handleStop()
        fallbackPlayWhenReady = false
        fallbackSuppressed = false
        fallbackState = Player.STATE_IDLE
        fallbackLoading = false
        mpvEngine?.stop()
        audioFocus.abandon()
        invalidateState()
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> {
        if (released) return Futures.immediateVoidFuture()
        released = true
        errorBridge.onError = null
        media3Player.removeListener(errorBridge)
        audioFocus.release()
        mpvEngine?.release()
        mpvEngine = null
        return super.handleRelease()
    }

    override fun handleSetPlaybackParameters(
        playbackParameters: PlaybackParameters
    ): ListenableFuture<*> {
        if (!fallbackActive) return super.handleSetPlaybackParameters(playbackParameters)
        fallbackSpeed = playbackParameters.speed
        mpvEngine?.rate = fallbackSpeed
        invalidateState()
        return Futures.immediateVoidFuture()
    }

    override fun handleSetVolume(volume: Float): ListenableFuture<*> {
        if (!fallbackActive) return super.handleSetVolume(volume)
        mpvEngine?.volume = (volume * 100).toInt().coerceIn(0, 100)
        return Futures.immediateVoidFuture()
    }

    override fun handleSetAudioAttributes(
        audioAttributes: AudioAttributes,
        handleAudioFocus: Boolean
    ): ListenableFuture<*> {
        fallbackAudioAttributes = audioAttributes
        if (!fallbackActive) {
            return super.handleSetAudioAttributes(audioAttributes, handleAudioFocus)
        }
        audioFocus.rebuildRequest()
        invalidateState()
        return Futures.immediateVoidFuture()
    }

    override fun handleSetVideoOutput(videoOutput: Any): ListenableFuture<*> {
        this.videoOutput = videoOutput
        if (!fallbackActive) return super.handleSetVideoOutput(videoOutput)
        mpvEngine?.setVideoOutput(videoOutput)
        return Futures.immediateVoidFuture()
    }

    override fun handleClearVideoOutput(videoOutput: Any?): ListenableFuture<*> {
        if (videoOutput == null || this.videoOutput === videoOutput) this.videoOutput = null
        if (!fallbackActive) return super.handleClearVideoOutput(videoOutput)
        mpvEngine?.setVideoOutput(null)
        return Futures.immediateVoidFuture()
    }

    override fun handleSetMediaItems(
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long
    ): ListenableFuture<*> {
        deactivateFallback(reattachMedia3Output = true)
        return super.handleSetMediaItems(mediaItems, startIndex, startPositionMs)
    }

    override fun handleAddMediaItems(
        index: Int,
        mediaItems: List<MediaItem>
    ): ListenableFuture<*> {
        deactivateFallback(reattachMedia3Output = true)
        return super.handleAddMediaItems(index, mediaItems)
    }

    override fun handleMoveMediaItems(
        fromIndex: Int,
        toIndex: Int,
        newIndex: Int
    ): ListenableFuture<*> {
        deactivateFallback(reattachMedia3Output = true)
        return super.handleMoveMediaItems(fromIndex, toIndex, newIndex)
    }

    override fun handleReplaceMediaItems(
        fromIndex: Int,
        toIndex: Int,
        mediaItems: List<MediaItem>
    ): ListenableFuture<*> {
        deactivateFallback(reattachMedia3Output = true)
        return super.handleReplaceMediaItems(fromIndex, toIndex, mediaItems)
    }

    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> {
        deactivateFallback(reattachMedia3Output = true)
        return super.handleRemoveMediaItems(fromIndex, toIndex)
    }

    override fun handleSeek(
        mediaItemIndex: Int,
        positionMs: Long,
        seekCommand: Int
    ): ListenableFuture<*> {
        if (!fallbackActive) return super.handleSeek(mediaItemIndex, positionMs, seekCommand)
        val targetIndex = mediaItemIndex.takeUnless { it == C.INDEX_UNSET } ?: fallbackIndex
        val targetPosition = positionMs.takeUnless { it == C.TIME_UNSET } ?: 0L
        if (targetIndex == fallbackIndex) {
            mpvEngine?.positionMs = targetPosition.coerceAtLeast(0L)
            invalidateState()
        } else {
            switchToMedia3(targetIndex, targetPosition, fallbackPlayWhenReady)
        }
        return Futures.immediateVoidFuture()
    }

    private fun onMedia3Error(error: PlaybackException) {
        if (released || fallbackActive || !FallbackPolicy.shouldFallback(error)) return
        val index = media3Player.currentMediaItemIndex
        if (index !in 0 until media3Player.mediaItemCount) return
        val item = media3Player.getMediaItemAt(index)
        val uri = item.localConfiguration?.uri ?: return
        val resumePosition = media3Player.currentPosition.coerceAtLeast(0L)
        val resumeWhenReady = media3Player.playWhenReady
        val resumeSpeed = media3Player.playbackParameters.speed

        fallbackActive = true
        fallbackIndex = index
        fallbackPlayWhenReady = resumeWhenReady
        fallbackSpeed = resumeSpeed
        fallbackState = Player.STATE_BUFFERING
        fallbackLoading = true
        fallbackSuppressed = false
        fallbackError = null
        media3Player.playWhenReady = false
        detachMedia3VideoOutput()
        media3Player.stop()

        try {
            val engine = mpvEngine ?: MpvEngine(appContext, ::onMpvEvent).also {
                mpvEngine = it
            }
            pendingFxSettings?.let(engine::applyAudioFxSettings)
            engine.setVideoOutput(videoOutput)
            if (handleAudioFocus && resumeWhenReady) {
                if (!audioFocus.request()) fallbackPlayWhenReady = false
            }
            engine.open(uri, resumePosition, resumeSpeed)
        } catch (failure: Throwable) {
            fallbackLoading = false
            fallbackState = Player.STATE_IDLE
            fallbackError = PlaybackException(
                "MPV fallback initialization failed",
                failure,
                PlaybackException.ERROR_CODE_DECODING_FAILED
            )
        }
        invalidateState()
    }

    private fun onMpvEvent(event: MpvEngine.Event) {
        if (!fallbackActive || released) return
        when (event) {
            MpvEngine.Event.OPENING -> {
                fallbackState = Player.STATE_BUFFERING
                fallbackLoading = true
            }
            MpvEngine.Event.BUFFERING -> fallbackLoading = true
            MpvEngine.Event.READY -> {
                fallbackState = Player.STATE_READY
                fallbackLoading = false
                if (!fallbackPlayWhenReady || fallbackSuppressed) mpvEngine?.pause()
            }
            MpvEngine.Event.PAUSED -> {
                fallbackState = Player.STATE_READY
                fallbackLoading = false
            }
            MpvEngine.Event.ENDED -> {
                fallbackState = Player.STATE_ENDED
                fallbackLoading = false
                audioFocus.abandon()
                val nextIndex = fallbackIndex + 1
                if (nextIndex < media3Player.mediaItemCount) {
                    switchToMedia3(nextIndex, 0L, playWhenReady = true)
                    return
                }
                fallbackPlayWhenReady = false
            }
            MpvEngine.Event.STOPPED -> {
                if (fallbackState != Player.STATE_ENDED) fallbackState = Player.STATE_IDLE
                fallbackLoading = false
            }
            MpvEngine.Event.ERROR -> {
                fallbackState = Player.STATE_IDLE
                fallbackLoading = false
                fallbackPlayWhenReady = false
                audioFocus.abandon()
                fallbackError = PlaybackException(
                    "MPV could not decode this media",
                    null,
                    PlaybackException.ERROR_CODE_DECODING_FAILED
                )
            }
            MpvEngine.Event.UPDATED -> Unit
        }
        invalidateState()
    }

    private fun retryCurrentFallback() {
        val index = fallbackIndex
        if (index !in 0 until media3Player.mediaItemCount) return
        val item = media3Player.getMediaItemAt(index)
        val uri = item.localConfiguration?.uri ?: return
        fallbackError = null
        fallbackState = Player.STATE_BUFFERING
        fallbackLoading = true
        if (fallbackPlayWhenReady && !audioFocus.request()) fallbackPlayWhenReady = false
        mpvEngine?.open(uri, 0L, fallbackSpeed)
        invalidateState()
    }

    private fun switchToMedia3(index: Int, positionMs: Long, playWhenReady: Boolean) {
        if (index !in 0 until media3Player.mediaItemCount) return
        deactivateFallback(reattachMedia3Output = true)
        media3Player.seekTo(index, positionMs.coerceAtLeast(0L))
        media3Player.prepare()
        media3Player.playWhenReady = playWhenReady
        invalidateState()
    }

    private fun deactivateFallback(reattachMedia3Output: Boolean) {
        if (!fallbackActive) return
        fallbackActive = false
        audioFocus.abandon()
        mpvEngine?.stop()
        mpvEngine?.setVideoOutput(null)
        fallbackIndex = C.INDEX_UNSET
        fallbackPlayWhenReady = false
        fallbackSuppressed = false
        fallbackLoading = false
        fallbackError = null
        if (reattachMedia3Output) attachMedia3VideoOutput()
        invalidateState()
    }

    private fun metadataFor(index: Int, item: MediaItem): MediaMetadata {
        if (index != fallbackIndex) return item.mediaMetadata
        val engine = mpvEngine ?: return item.mediaMetadata
        return item.mediaMetadata.buildUpon()
            .setTitle(engine.title ?: item.mediaMetadata.title)
            .setArtist(engine.artist ?: item.mediaMetadata.artist)
            .setAlbumTitle(engine.album ?: item.mediaMetadata.albumTitle)
            .build()
    }

    private fun detachMedia3VideoOutput() {
        when (val output = videoOutput) {
            is SurfaceView -> media3Player.clearVideoSurfaceView(output)
            is TextureView -> media3Player.clearVideoTextureView(output)
            is SurfaceHolder -> media3Player.clearVideoSurfaceHolder(output)
            is Surface -> media3Player.clearVideoSurface(output)
        }
    }

    private fun attachMedia3VideoOutput() {
        when (val output = videoOutput) {
            is SurfaceView -> media3Player.setVideoSurfaceView(output)
            is TextureView -> media3Player.setVideoTextureView(output)
            is SurfaceHolder -> media3Player.setVideoSurfaceHolder(output)
            is Surface -> media3Player.setVideoSurface(output)
        }
    }

    private fun durationUs(durationMs: Long): Long = when {
        durationMs < 0L -> C.TIME_UNSET
        durationMs > Long.MAX_VALUE / 1_000L -> C.TIME_UNSET
        else -> durationMs * 1_000L
    }

    companion object {
        fun create(
            context: Context,
            audioAttributes: AudioAttributes,
            handleAudioFocus: Boolean = true
        ): FallbackMediaPlayer {
            val bridge = Media3ErrorBridge()
            val balanceProcessor = StereoBalanceAudioProcessor()
            val renderersFactory = object : DefaultRenderersFactory(context.applicationContext) {
                override fun buildAudioSink(
                    context: Context,
                    enableFloatOutput: Boolean,
                    enableAudioTrackPlaybackParams: Boolean
                ): AudioSink {
                    return DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(enableFloatOutput)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .setAudioProcessors(arrayOf(balanceProcessor))
                        .build()
                }
            }
            val media3Player = ExoPlayer.Builder(context, renderersFactory).build().apply {
                setAudioAttributes(audioAttributes, handleAudioFocus)
                setHandleAudioBecomingNoisy(true)
                addListener(bridge)
            }
            return FallbackMediaPlayer(
                context.applicationContext,
                media3Player,
                bridge,
                audioAttributes,
                balanceProcessor,
                handleAudioFocus
            )
        }
    }
}

@UnstableApi
internal object FallbackPolicy {
    fun shouldFallback(error: PlaybackException): Boolean = shouldFallback(error.errorCode)

    internal fun shouldFallback(errorCode: Int): Boolean = errorCode in setOf(
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
    )
}

@UnstableApi
private class Media3ErrorBridge : Player.Listener {
    var onError: ((PlaybackException) -> Unit)? = null

    override fun onPlayerError(error: PlaybackException) {
        onError?.invoke(error)
    }
}

/**
 * Minimal libmpv-backed engine exposing the same surface the previous LibVLC engine
 * provided: open/play/pause/stop with position/duration/seek, speed, volume, metadata,
 * a video surface slot, and mirroring of the app audio-FX settings into an mpv `af`
 * equalizer chain. Observer callbacks are marshalled to the main thread first.
 */
private class MpvEngine(
    private val appContext: Context,
    private val onEvent: (Event) -> Unit
) : MPVLib.EventObserver {

    enum class Event { OPENING, BUFFERING, READY, PAUSED, ENDED, STOPPED, ERROR, UPDATED }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val mpv: MPVLib = MPVLib.create(appContext)
        ?: throw IllegalStateException("MPVLib.create returned null")
    private val released = AtomicBoolean(false)

    @Volatile private var positionMsCache = 0L
    @Volatile private var durationMsCache = -1L
    @Volatile private var seekableCache = true
    @Volatile private var speedCache = 1f
    private var lastProgressEventMs = 0L
    // End-of-file state machine: libmpv 1.0.0 has no end-file reason callback,
    // so MPV_EVENT_END_FILE is disambiguated via these flags plus eof-reached.
    private var startedSinceOpen = false
    private var loadedSinceOpen = false
    private var stopping = false
    private var terminalEmitted = false

    private var fallbackPfd: ParcelFileDescriptor? = null
    private var currentSurface: Surface? = null
    private var ownedSurface: Surface? = null
    private var surfaceAttached = false
    private var attachedHolder: SurfaceHolder? = null
    private var holderCallback: SurfaceHolder.Callback? = null
    private var attachedTextureView: TextureView? = null
    private var textureListener: TextureView.SurfaceTextureListener? = null

    var title: String? = null
        private set
    var artist: String? = null
        private set
    var album: String? = null
        private set

    var positionMs: Long
        get() = positionMsCache
        set(value) {
            if (released.get()) return
            val seconds = value.coerceAtLeast(0L) / 1000.0
            runCatching {
                mpv.command(arrayOf("seek", String.format(Locale.US, "%.3f", seconds), "absolute"))
            }
        }
    val durationMs: Long
        get() = durationMsCache
    val isSeekable: Boolean
        get() = seekableCache
    var rate: Float
        get() = speedCache
        set(value) {
            speedCache = value.coerceIn(0.1f, 5f)
            if (!released.get()) {
                runCatching { mpv.setPropertyDouble("speed", speedCache.toDouble()) }
            }
        }
    var volume: Int
        get() = runCatching { mpv.getPropertyInt("volume") }.getOrNull() ?: 100
        set(value) {
            if (!released.get()) {
                runCatching { mpv.setPropertyInt("volume", value.coerceIn(0, 100)) }
            }
        }

    init {
        // Options must be set before init(). vo starts as gpu; open() switches it to
        // "null" for audio-only fallback items that have no surface attached.
        mpv.setOptionString("vo", "gpu")
        mpv.setOptionString("hwdec", "mediacodec,no")
        mpv.setOptionString("hwdec-codecs", "all")
        mpv.setOptionString("keep-open", "no")
        mpv.setOptionString("audio-pitch-correction", "yes")
        mpv.setOptionString("msg-level", "all=warn")
        mpv.setOptionString("ytdl", "no")
        mpv.setOptionString("config", "no")
        mpv.init()
        mpv.addObserver(this)
        mpv.observeProperty("time-pos", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        mpv.observeProperty("duration", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        mpv.observeProperty("pause", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        mpv.observeProperty("seekable", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        mpv.observeProperty("eof-reached", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        mpv.observeProperty("media-title", MPVLib.MpvFormat.MPV_FORMAT_STRING)
    }

    // ------------------------------------------------------------ MPVLib.EventObserver
    // Callbacks arrive on mpv's event thread; hop to the main thread before touching state.

    override fun event(eventId: Int) {
        mainHandler.post { if (!released.get()) handleMpvEvent(eventId) }
    }

    override fun eventProperty(property: String) = Unit

    override fun eventProperty(property: String, value: Long) = Unit

    override fun eventProperty(property: String, value: Double) {
        mainHandler.post {
            if (released.get()) return@post
            when (property) {
                "time-pos" -> {
                    positionMsCache = (value * 1000.0).toLong().coerceAtLeast(0L)
                    val now = System.currentTimeMillis()
                    if (now - lastProgressEventMs >= PROGRESS_EVENT_INTERVAL_MS) {
                        lastProgressEventMs = now
                        onEvent(Event.UPDATED)
                    }
                }
                "duration" -> durationMsCache = (value * 1000.0).toLong()
            }
        }
    }

    override fun eventProperty(property: String, value: Boolean) {
        mainHandler.post {
            if (released.get()) return@post
            when (property) {
                "pause" -> onEvent(if (value) Event.PAUSED else Event.READY)
                "seekable" -> seekableCache = value
                "eof-reached" -> if (value && !terminalEmitted) {
                    terminalEmitted = true
                    onEvent(Event.ENDED)
                }
            }
        }
    }

    override fun eventProperty(property: String, value: String) {
        if (property == "media-title") {
            val newTitle = value.takeIf(String::isNotBlank)
            mainHandler.post { if (!released.get()) title = newTitle }
        }
    }

    private fun handleMpvEvent(eventId: Int) {
        when (eventId) {
            MPVLib.MpvEvent.MPV_EVENT_START_FILE -> {
                startedSinceOpen = true
                terminalEmitted = false
                onEvent(Event.OPENING)
            }
            MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED -> {
                loadedSinceOpen = true
                readMetadata()
                runCatching { mpv.getPropertyDouble("duration") }.getOrNull()?.let { seconds ->
                    durationMsCache = (seconds * 1000.0).toLong()
                }
                onEvent(Event.READY)
            }
            MPVLib.MpvEvent.MPV_EVENT_END_FILE -> handleEndFile()
            MPVLib.MpvEvent.MPV_EVENT_SEEK,
            MPVLib.MpvEvent.MPV_EVENT_PLAYBACK_RESTART -> onEvent(Event.UPDATED)
            else -> Unit
        }
    }

    /**
     * Classifies MPV_EVENT_END_FILE. libmpv 1.0.0 does not report the end-file
     * reason, so the flags tracked since open() decide: our own stop request,
     * the tail of a replaced file (ends before the new file starts), a load
     * failure (started but never loaded), or a genuine end. eof-reached has
     * normally already emitted ENDED; anything else here is treated as ended
     * so playback advances to the next item instead of stalling.
     */
    private fun handleEndFile() {
        if (terminalEmitted) return
        when {
            stopping -> {
                terminalEmitted = true
                onEvent(Event.STOPPED)
            }
            !startedSinceOpen -> Unit // previous file ended by loadfile replace
            !loadedSinceOpen -> {
                terminalEmitted = true
                onEvent(Event.ERROR)
            }
            else -> {
                terminalEmitted = true
                onEvent(Event.ENDED)
            }
        }
    }

    private fun readMetadata() {
        fun tag(vararg keys: String): String? {
            for (key in keys) {
                val value = runCatching {
                    mpv.getPropertyString("metadata/by-key/$key")
                }.getOrNull()
                if (!value.isNullOrBlank()) return value
            }
            return null
        }
        title = tag("title", "Title") ?: title
        artist = tag("artist", "Artist", "ARTIST")
        album = tag("album", "Album", "ALBUM")
    }

    /**
     * Mirrors the app audio-FX settings into an mpv audio-filter chain: the loudness
     * boost becomes a `volume` pre-amp and band gains become `equalizer` filters at
     * standard ISO band centers, using the same preset/custom curve helper as the
     * platform equalizer. Disabled settings clear the chain (`af=""`).
     */
    fun applyAudioFxSettings(settings: AudioFxSettings) {
        if (released.get()) return
        runCatching {
            if (!settings.enabled) {
                mpv.setPropertyString("af", "")
                runCatching { mpv.setPropertyDouble("audio-balance", 0.0) }
                return@runCatching
            }
            val parts = mutableListOf<String>()
            // Gain staging: EQ first, then the loudness pre-amp (capped at
            // +12 dB), then a limiter at -1 dBFS so the boosted signal cannot
            // clip into distortion.
            for (freqHz in EQUALIZER_BANDS_HZ) {
                val gainDb = (AudioFxPresets.gainMbFor(settings, freqHz) / 100f)
                    .coerceIn(-20f, 20f)
                if (abs(gainDb) > 0.01f) {
                    parts += "equalizer=f=$freqHz:width_type=o:width=1.4:g=" +
                        String.format(Locale.US, "%.2f", gainDb)
                }
            }
            val preAmpDb = (settings.loudnessGainMb / 100f).coerceIn(0f, 12f)
            if (preAmpDb > 0.01f) {
                val linear = 10.0.pow(preAmpDb / 20.0)
                parts += "volume=" + String.format(Locale.US, "%.4f", linear)
                parts += "alimiter=limit=0.89:attack=5:release=80"
            }
            runCatching {
                mpv.setPropertyDouble(
                    "audio-balance",
                    settings.balance.coerceIn(-1f, 1f).toDouble()
                )
            }
            mpv.setPropertyString("af", parts.joinToString(","))
        }
    }

    fun open(uri: Uri, positionMs: Long, rate: Float) {
        check(!released.get())
        speedCache = rate.coerceIn(0.1f, 5f)
        positionMsCache = 0L
        durationMsCache = -1L
        title = null
        artist = null
        album = null
        startedSinceOpen = false
        loadedSinceOpen = false
        stopping = false
        terminalEmitted = false
        runCatching { mpv.setPropertyString("vo", if (surfaceAttached) "gpu" else "null") }
        runCatching { mpv.setPropertyDouble("speed", speedCache.toDouble()) }
        val path = resolvePath(uri) ?: uri.toString()
        val args = if (positionMs > 0L) {
            arrayOf(
                "loadfile", path, "replace", "-1",
                "start=" + String.format(Locale.US, "%.3f", positionMs / 1000.0)
            )
        } else {
            arrayOf("loadfile", path, "replace")
        }
        mpv.command(args)
    }

    /**
     * Resolves a stream [uri] to a filesystem path mpv can open. MediaStore `content://`
     * URIs are mapped through the `_data` column; other providers fall back to a
     * `/proc/self/fd` path backed by a descriptor kept open until the next open/release.
     */
    private fun resolvePath(uri: Uri): String? {
        val scheme = uri.scheme
        if (scheme.isNullOrEmpty() || scheme == "file") return uri.path
        runCatching {
            appContext.contentResolver.query(
                uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val column = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                    if (column >= 0) {
                        val path = cursor.getString(column)
                        if (!path.isNullOrBlank()) return path
                    }
                }
            }
        }
        runCatching { fallbackPfd?.close() }
        fallbackPfd = runCatching {
            appContext.contentResolver.openFileDescriptor(uri, "r")
        }.getOrNull()
        return fallbackPfd?.let { "/proc/self/fd/${it.fd}" }
    }

    fun play() {
        if (!released.get()) runCatching { mpv.setPropertyBoolean("pause", false) }
    }

    fun pause() {
        if (!released.get()) runCatching { mpv.setPropertyBoolean("pause", true) }
    }

    fun stop() {
        if (released.get()) return
        stopping = true
        runCatching { mpv.command(arrayOf("stop")) }
    }

    fun setVideoOutput(output: Any?) {
        if (released.get()) return
        detachSurfaceOutput()
        when (output) {
            is SurfaceView -> addSurfaceHolderCallback(output.holder)
            is SurfaceHolder -> addSurfaceHolderCallback(output)
            is TextureView -> addTextureListener(output)
            is Surface -> attachSurfaceInternal(output)
            else -> Unit
        }
    }

    private fun addSurfaceHolderCallback(holder: SurfaceHolder) {
        val callback = object : SurfaceHolder.Callback {
            override fun surfaceCreated(surfaceHolder: SurfaceHolder) {
                attachSurfaceInternal(surfaceHolder.surface)
            }

            override fun surfaceChanged(
                surfaceHolder: SurfaceHolder,
                format: Int,
                width: Int,
                height: Int
            ) {
                // Buffer resized: re-attach so mpv picks up the new geometry, and force a
                // repaint while paused (mpv's render loop is idle then and would otherwise
                // keep stretching the stale frame) — same trick as REX-Player's MPVView.
                if (surfaceAttached && currentSurface === surfaceHolder.surface) {
                    runCatching {
                        mpv.detachSurface()
                        mpv.attachSurface(surfaceHolder.surface)
                    }
                    repaintIfPaused()
                }
            }

            override fun surfaceDestroyed(surfaceHolder: SurfaceHolder) {
                detachSurfaceOutput()
            }
        }
        holderCallback = callback
        attachedHolder = holder
        holder.addCallback(callback)
        if (holder.surface.isValid) attachSurfaceInternal(holder.surface)
    }

    private fun addTextureListener(textureView: TextureView) {
        val listener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(
                surfaceTexture: SurfaceTexture,
                width: Int,
                height: Int
            ) {
                attachSurfaceInternal(Surface(surfaceTexture), owned = true)
            }

            override fun onSurfaceTextureSizeChanged(
                surfaceTexture: SurfaceTexture,
                width: Int,
                height: Int
            ) {
                repaintIfPaused()
            }

            override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                detachSurfaceOutput()
                return true
            }

            override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) = Unit
        }
        textureListener = listener
        attachedTextureView = textureView
        textureView.surfaceTextureListener = listener
        textureView.surfaceTexture?.let { attachSurfaceInternal(Surface(it), owned = true) }
    }

    private fun attachSurfaceInternal(surface: Surface, owned: Boolean = false) {
        if (released.get()) return
        runCatching {
            mpv.setPropertyString("vo", "gpu")
            mpv.detachSurface()
            mpv.attachSurface(surface)
            ownedSurface?.let { if (it !== surface) it.release() }
            ownedSurface = if (owned) surface else null
            currentSurface = surface
            surfaceAttached = true
            repaintIfPaused()
        }
    }

    private fun repaintIfPaused() {
        val paused = runCatching { mpv.getPropertyBoolean("pause") }.getOrNull() == true
        if (paused) {
            runCatching { mpv.command(arrayOf("seek", "0", "relative+exact")) }
        }
    }

    private fun detachSurfaceOutput() {
        holderCallback?.let { callback -> attachedHolder?.removeCallback(callback) }
        holderCallback = null
        attachedHolder = null
        textureListener?.let { attachedTextureView?.surfaceTextureListener = null }
        textureListener = null
        attachedTextureView = null
        if (surfaceAttached) runCatching { mpv.detachSurface() }
        surfaceAttached = false
        currentSurface = null
        ownedSurface?.release()
        ownedSurface = null
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        detachSurfaceOutput()
        runCatching { mpv.removeObserver(this) }
        runCatching { mpv.command(arrayOf("stop")) }
        runCatching { mpv.destroy() }
        runCatching { fallbackPfd?.close() }
        fallbackPfd = null
    }

    private companion object {
        const val PROGRESS_EVENT_INTERVAL_MS = 500L
        val EQUALIZER_BANDS_HZ =
            intArrayOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
    }
}

private class FallbackAudioFocus(
    private val context: Context,
    private val attributes: () -> AudioAttributes,
    private val onTransientLoss: () -> Unit,
    private val onPermanentLoss: () -> Unit,
    private val onGain: () -> Unit
) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var focusRequest: AudioFocusRequest? = null
    private var registeredNoisyReceiver = false
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> onGain()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> onTransientLoss()
            AudioManager.AUDIOFOCUS_LOSS -> onPermanentLoss()
        }
    }
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) onPermanentLoss()
        }
    }

    fun request(): Boolean {
        val request = focusRequest ?: buildRequest().also { focusRequest = it }
        val granted = audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (granted) registerNoisyReceiver()
        return granted
    }

    fun abandon() {
        focusRequest?.let(audioManager::abandonAudioFocusRequest)
        unregisterNoisyReceiver()
    }

    fun rebuildRequest() {
        abandon()
        focusRequest = buildRequest()
    }

    fun release() {
        abandon()
        focusRequest = null
    }

    private fun buildRequest(): AudioFocusRequest {
        val media3Attributes = attributes()
        val platformAttributes = android.media.AudioAttributes.Builder()
            .setUsage(media3Attributes.usage)
            .setContentType(media3Attributes.contentType)
            .build()
        return AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(platformAttributes)
            .setOnAudioFocusChangeListener(focusListener, handler)
            .setAcceptsDelayedFocusGain(false)
            .setWillPauseWhenDucked(true)
            .build()
    }

    private fun registerNoisyReceiver() {
        if (registeredNoisyReceiver) return
        ContextCompat.registerReceiver(
            context,
            noisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        registeredNoisyReceiver = true
    }

    private fun unregisterNoisyReceiver() {
        if (!registeredNoisyReceiver) return
        runCatching { context.unregisterReceiver(noisyReceiver) }
        registeredNoisyReceiver = false
    }
}
