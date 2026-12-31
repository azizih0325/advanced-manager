package dev.anilbeesetti.nextplayer.feature.player.service

import android.app.PendingIntent
import android.content.ContentResolver
import android.content.Intent
import android.view.View
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.BundleListRetriever
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Player.DISCONTINUITY_REASON_AUTO_TRANSITION
import androidx.media3.common.Player.DISCONTINUITY_REASON_REMOVE
import androidx.media3.common.Player.DISCONTINUITY_REASON_SEEK
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.common.Metadata as CommonMetadata
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sqrt
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import androidx.media3.session.CommandButton
import androidx.media3.session.CommandButton.ICON_UNDEFINED
import androidx.media3.session.MediaSession
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import androidx.media3.session.SizeLimitedBitmapLoader
import coil3.ImageLoader
import coil3.request.ImageRequest
import com.google.common.util.concurrent.Futures
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import dev.anilbeesetti.nextplayer.core.common.Logger
import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import dev.anilbeesetti.nextplayer.core.common.extensions.getFilenameFromUri
import dev.anilbeesetti.nextplayer.core.common.extensions.getLocalSubtitles
import dev.anilbeesetti.nextplayer.core.common.extensions.getPath
import dev.anilbeesetti.nextplayer.core.data.repository.AudioRepository
import dev.anilbeesetti.nextplayer.core.model.AudioTrack
import dev.anilbeesetti.nextplayer.core.data.repository.MediaRepository
import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import dev.anilbeesetti.nextplayer.core.media.network.NetworkUri
import dev.anilbeesetti.nextplayer.core.media.network.datasource.NextDataSourceFactory
import dev.anilbeesetti.nextplayer.core.model.LoopMode
import dev.anilbeesetti.nextplayer.core.model.PlayerPreferences
import dev.anilbeesetti.nextplayer.core.model.Resume
import dev.anilbeesetti.nextplayer.core.ui.R as coreUiR
import dev.anilbeesetti.nextplayer.feature.player.MediaSessionTapRouterActivity
import dev.anilbeesetti.nextplayer.feature.player.PlayerActivity
import dev.anilbeesetti.nextplayer.feature.player.R
import dev.anilbeesetti.nextplayer.feature.player.extensions.addAdditionalSubtitleConfiguration
import dev.anilbeesetti.nextplayer.feature.player.extensions.audioDecoderMode
import dev.anilbeesetti.nextplayer.feature.player.extensions.audioDelayMilliseconds
import dev.anilbeesetti.nextplayer.feature.player.extensions.audioTrackIndex
import dev.anilbeesetti.nextplayer.feature.player.extensions.copy
import dev.anilbeesetti.nextplayer.feature.player.extensions.externalAudio
import dev.anilbeesetti.nextplayer.feature.player.extensions.externalAudioIndex
import dev.anilbeesetti.nextplayer.feature.player.extensions.ffmpegExtraction
import dev.anilbeesetti.nextplayer.feature.player.extensions.getManuallySelectedTrackIndex
import dev.anilbeesetti.nextplayer.feature.player.extensions.positionMs
import dev.anilbeesetti.nextplayer.feature.player.extensions.reloadCurrentMediaItem
import dev.anilbeesetti.nextplayer.feature.player.extensions.setExtras
import dev.anilbeesetti.nextplayer.feature.player.extensions.setIsScrubbingModeEnabled
import dev.anilbeesetti.nextplayer.feature.player.extensions.subtitleDelayMilliseconds
import dev.anilbeesetti.nextplayer.feature.player.extensions.subtitleSpeed
import dev.anilbeesetti.nextplayer.feature.player.extensions.subtitleTrackIndex
import dev.anilbeesetti.nextplayer.feature.player.extensions.switchTrack
import dev.anilbeesetti.nextplayer.feature.player.extensions.uriToSubtitleConfiguration
import dev.anilbeesetti.nextplayer.feature.player.extensions.videoDecoderMode
import dev.anilbeesetti.nextplayer.feature.player.extensions.videoZoom
import dev.anilbeesetti.nextplayer.feature.player.extensions.withExternalAudio
import dev.anilbeesetti.nextplayer.feature.player.model.DecoderMode
import dev.anilbeesetti.nextplayer.feature.player.model.DecoderTrackType
import dev.anilbeesetti.nextplayer.feature.player.model.playerMode
import dev.anilbeesetti.nextplayer.feature.player.model.toDecoderMode
import dev.anilbeesetti.nextplayer.feature.player.model.toPreference
import dev.anilbeesetti.nextplayer.feature.player.utils.hasApiPosition
import dev.anilbeesetti.nextplayer.feature.player.utils.isExplicitPlaylistItem
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.DecoderManager
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import io.github.anilbeesetti.nextlib.media3ext.renderer.subtitleDelayMilliseconds
import io.github.anilbeesetti.nextlib.media3ext.renderer.subtitleSpeed
import io.github.anilbeesetti.nextlib.mediainfo.MediaInfoBuilder
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject
import org.koin.core.qualifier.named

@OptIn(UnstableApi::class)
class PlayerService : MediaLibraryService() {

    private val serviceScope: CoroutineScope = CoroutineScope(
        context =
            Dispatchers.Main + SupervisorJob(),
    )
    private val applicationScope: CoroutineScope by inject(named(DiQualifiers.APPLICATION_SCOPE))
    private var mediaSession: MediaLibraryService.MediaLibrarySession? = null
    private var artworkLoadJob: Job? = null

    private val preferencesRepository: PreferencesRepository by inject()

    private val dataSourceFactory: NextDataSourceFactory by inject()

    private val mediaRepository: MediaRepository by inject()

    private val audioRepository: AudioRepository by inject()

    private val imageLoader: ImageLoader by inject()

    private val playerPreferences: PlayerPreferences
        get() = preferencesRepository.playerPreferences.value

    private val customCommands = CustomCommands.asSessionCommands()

    private var isMediaItemReady = false
    private var pendingSourceReloadId: String? = null
    private var playbackRequestGeneration = 0L
    private var pendingMediaItemsRequest:
        ListenableFuture<MediaSession.MediaItemsWithStartPosition>? = null
    private var pendingAudioSelection: Pair<String, Uri>? = null

    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var exoPlayer: ExoPlayer? = null

    /** Actual player instance; the UI attaches its video surface to this directly. */
    val directPlayer: Player? get() = exoPlayer

    companion object {
        /** Live service instance (same process), for direct player access from the UI. */
        @Volatile
        var activeInstance: PlayerService? = null
            private set

        /**
         * Whether the player's current item belongs to music playback.
         * Updated on every media-item transition; read by
         * MediaSessionTapRouterActivity to route notification taps.
         */
        @Volatile
        var activePlaybackIsMusic: Boolean = false
    }
    private val musicAudioFxController = MusicAudioEffectsController()
    private var currentVolumeGain: Int = 0
    private var currentReplayGainMillibels: Int = 0
    private var lastRecordedMusicMediaId: String? = null
    private var lastVideoDurationSyncKey: Pair<String, Long?>? = null

    private data class ScrobbleCandidate(
        val mediaId: String,
        val title: String,
        val artist: String,
        val album: String,
        val durationMs: Long,
        val startedAtEpochSec: Long,
        var accumulatedListeningMs: Long = 0L,
        var segmentStartedAtMs: Long = 0L,
    )

    private var scrobbleCandidate: ScrobbleCandidate? = null

    private val scannedLoudnessGainsMb = mutableMapOf<String, Int>()
    private var fadeJob: Job? = null
    private var crossfadeJob: Job? = null

    private lateinit var decoderManager: DecoderManager
    private lateinit var trackSelector: DefaultTrackSelector
    private val decoderRecoveryManager = DecoderRecoveryManager()
    private var activeAudioMode: DecoderMode? = null
    private var videoDecoderSelectionTimeMs: Long? = null
    private var ffmpegReaderFailed = false

    private val decoderAnalyticsListener = object : AnalyticsListener {
        override fun onEvents(player: Player, events: AnalyticsListener.Events) {
            publishDecoderState()
        }

        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            Logger.logInfo(
                tag = DECODER_LOG_TAG,
                message = "Video decoder initialized with requested=${decoderManager.videoMode} " +
                    "as ${decoderManager.activeVideoMode}: $decoderName",
            )
        }

        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            activeAudioMode = decoderName.audioDecoderMode()
            Logger.logInfo(
                tag = DECODER_LOG_TAG,
                message = "Audio decoder initialized with requested=${decoderManager.audioMode} " +
                    "as $activeAudioMode: $decoderName",
            )
            decoderRecoveryManager.onDecoderInitialized(DecoderTrackType.AUDIO)
        }

        override fun onAudioInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?,
        ) {
            if (decoderReuseEvaluation != null &&
                decoderReuseEvaluation.result != DecoderReuseEvaluation.REUSE_RESULT_NO
            ) {
                activeAudioMode = decoderReuseEvaluation.decoderName.audioDecoderMode()
            }
        }

        override fun onAudioDisabled(
            eventTime: AnalyticsListener.EventTime,
            decoderCounters: DecoderCounters,
        ) {
            activeAudioMode = null
        }

        override fun onTracksChanged(eventTime: AnalyticsListener.EventTime, tracks: Tracks) {
            val videoTracks = tracks.groups
                .filter { it.type == C.TRACK_TYPE_VIDEO }
                .joinToString { group ->
                    val mimeType = group.mediaTrackGroup.getFormat(0).sampleMimeType
                    "$mimeType(supported=${group.isSupported(true)}, selected=${group.isSelected})"
                }
            Logger.logInfo(
                tag = DECODER_LOG_TAG,
                message = "Video tracks: ${videoTracks.ifEmpty { "none" }}, " +
                    "unmapped=${trackSelector.unmappedTrackCount(C.TRACK_TYPE_VIDEO)}",
            )
        }

        override fun onRenderedFirstFrame(
            eventTime: AnalyticsListener.EventTime,
            output: Any,
            renderTimeMs: Long,
        ) {
            Logger.logInfo(
                tag = DECODER_LOG_TAG,
                message = "Rendered first frame with video=${decoderManager.activeVideoMode}",
            )
            val player = mediaSession?.player ?: return
            val mode = player.currentMediaItem?.videoDecoderBackend ?: return
            val activeMode = decoderManager.activeVideoMode?.playerMode()
            if (eventTime.timeline == player.currentTimeline &&
                eventTime.windowIndex == player.currentMediaItemIndex &&
                renderTimeMs >= (videoDecoderSelectionTimeMs ?: 0L) &&
                (activeMode == DecoderMode.FFMPEG) == (mode == DecoderMode.FFMPEG)
            ) {
                decoderRecoveryManager.onVideoReady(mode)
            }
        }

        override fun onPlayerError(
            eventTime: AnalyticsListener.EventTime,
            error: PlaybackException,
        ) {
            Logger.logError(
                tag = DECODER_LOG_TAG,
                message = "Player error with requestedVideo=${decoderManager.videoMode}, " +
                    "activeVideo=${decoderManager.activeVideoMode}, " +
                    "requestedAudio=${decoderManager.audioMode}, " +
                    "activeAudio=$activeAudioMode: ${error.message}",
            )
        }
    }

    private val playbackStateListener = object : Player.Listener {
        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            val player = exoPlayer ?: return
            // Autoplay controls the implicit folder queue; explicitly chosen playlists play in full.
            player.pauseAtEndOfMediaItems = !playerPreferences.autoplay &&
                player.currentMediaItem?.isExplicitPlaylistItem != true &&
                player.currentMediaItem?.isMusicItem != true
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            super.onMediaItemTransition(
                mediaItem,
                reason,
            )
            activePlaybackIsMusic = mediaItem?.isMusicItem == true
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) return
            val sourceReload =
                mediaItem?.mediaId == pendingSourceReloadId && pendingSourceReloadId != null
            if (sourceReload) {
                pendingSourceReloadId = null
            } else {
                decoderRecoveryManager.onMediaItemChanged(
                    audioMode = mediaItem?.mediaMetadata?.audioDecoderMode
                        ?: preferencesRepository.applicationPreferences.value
                            .audioDecoderMode.toDecoderMode(),
                )
                videoDecoderSelectionTimeMs = null
                ffmpegReaderFailed = false
            }
            restoreDecoderChoices(mediaItem)
            isMediaItemReady = false
            loadArtworkForCurrentMediaItem()
            mediaItem?.mediaMetadata?.let { metadata ->
                mediaSession?.player?.run {
                    playerSpecificSubtitleDelayMilliseconds =
                        metadata.subtitleDelayMilliseconds ?: 0L
                    playerSpecificSubtitleSpeed = metadata.subtitleSpeed ?: 1f
                }

                metadata.positionMs?.takeIf {
                    mediaItem.hasApiPosition ||
                        playerPreferences.resume == Resume.YES
                }?.let {
                    mediaSession?.player?.seekTo(it)
                }
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            super.onPositionDiscontinuity(
                oldPosition,
                newPosition,
                reason,
            )
            val oldMediaItem = oldPosition.mediaItem ?: return
            if (oldMediaItem.isMusicItem) return

            when (reason) {
                DISCONTINUITY_REASON_SEEK,
                DISCONTINUITY_REASON_AUTO_TRANSITION,
                -> {
                    if (reason == DISCONTINUITY_REASON_SEEK &&
                        playerPreferences.fadeOnStartOrSeek &&
                        mediaSession?.player?.isPlaying == true
                    ) {
                        triggerAudioFadeIn()
                    }
                    if (newPosition.mediaItem == null || oldMediaItem == newPosition.mediaItem) {
                        return
                    }

                    val updatedPosition =
                        oldPosition.positionMs.takeIf { reason == DISCONTINUITY_REASON_SEEK }
                            ?: C.TIME_UNSET
                    mediaSession?.player?.replaceMediaItem(
                        oldPosition.mediaItemIndex,
                        oldMediaItem.copy(positionMs = updatedPosition),
                    )
                    serviceScope.launch {
                        mediaRepository.updateMediumPosition(
                            uri = oldMediaItem.mediaId,
                            position = updatedPosition,
                        )
                    }
                }

                DISCONTINUITY_REASON_REMOVE -> {
                    serviceScope.launch {
                        val durationMs = oldMediaItem.mediaMetadata.durationMs
                        val isAtEnd =
                            durationMs != null && oldPosition.positionMs >= durationMs - 1000
                        mediaRepository.updateMediumPosition(
                            uri = oldMediaItem.mediaId,
                            position = if (isAtEnd) C.TIME_UNSET else oldPosition.positionMs,
                        )
                    }
                }

                else -> return
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            super.onTracksChanged(tracks)
            serviceScope.launch {
                mediaSession?.player?.currentTracks?.let(block = ::handleUnsupportedTracks)
            }
            if (!isMediaItemReady && tracks.groups.isNotEmpty()) {
                isMediaItemReady = true

                val player = mediaSession?.player ?: return
                val pending = pendingAudioSelection
                pendingAudioSelection = null
                if (pending != null && pending.first == player.currentMediaItem?.mediaId) {
                    val audioIndex =
                        player.currentMediaItem?.mediaMetadata?.externalAudio.orEmpty().indexOf(
                            pending.second,
                        )
                    val trackIndex = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                        .indexOfFirst { it.mediaTrackGroup.externalAudioIndex == audioIndex }
                    if (audioIndex >= 0 && trackIndex >= 0) {
                        player.switchTrack(
                            C.TRACK_TYPE_AUDIO,
                            trackIndex = trackIndex,
                        )
                    }
                }
                if (!playerPreferences.rememberSelections) return
                mediaSession?.player?.mediaMetadata?.audioTrackIndex?.takeIf {
                    pending == null
                }?.let {
                    mediaSession?.player?.switchTrack(
                        C.TRACK_TYPE_AUDIO,
                        trackIndex = it,
                    )
                }
                mediaSession?.player?.mediaMetadata?.subtitleTrackIndex?.let {
                    mediaSession?.player?.switchTrack(
                        C.TRACK_TYPE_TEXT,
                        trackIndex = it,
                    )
                }
            }
        }

        override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) {
            super.onTrackSelectionParametersChanged(parameters)
            val player = mediaSession?.player ?: return
            val currentMediaItem = player.currentMediaItem ?: return
            if (currentMediaItem.isMusicItem) return

            val audioTrackIndex = player.getManuallySelectedTrackIndex(C.TRACK_TYPE_AUDIO)
            val subtitleTrackIndex = player.getManuallySelectedTrackIndex(C.TRACK_TYPE_TEXT)

            if (audioTrackIndex != null) {
                serviceScope.launch {
                    mediaRepository.updateMediumAudioTrack(
                        uri = currentMediaItem.mediaId,
                        audioTrackIndex = audioTrackIndex,
                    )
                }
            }

            if (subtitleTrackIndex != null) {
                serviceScope.launch {
                    mediaRepository.updateMediumSubtitleTrack(
                        uri = currentMediaItem.mediaId,
                        subtitleTrackIndex = subtitleTrackIndex,
                    )
                }
            }

            player.replaceMediaItem(
                player.currentMediaItemIndex,
                currentMediaItem.copy(
                    audioTrackIndex = audioTrackIndex,
                    subtitleTrackIndex = subtitleTrackIndex,
                ),
            )
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            super.onPlaybackStateChanged(playbackState)

            val player = mediaSession?.player
            val shouldResetTrackSelectionParameters = playbackState == Player.STATE_ENDED ||
                (
                    playbackState == Player.STATE_IDLE &&
                        player?.mediaItemCount == 0
                    )
            if (playbackState == Player.STATE_READY) {
                decoderRecoveryManager.onDecoderInitialized(DecoderTrackType.VIDEO)
            }
            if (shouldResetTrackSelectionParameters) {
                mediaSession?.player?.trackSelectionParameters = TrackSelectionParameters.DEFAULT
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val item = mediaSession?.player?.currentMediaItem
            val primaryParserError = item != null &&
                item.copy(videoDecoderMode = DecoderMode.HW_PLUS).usesFfmpegExtractor &&
                item.hasPrimaryParserError(error)
            val trackType = when {
                error.isDecoderFailure -> error.decoderTrackType()
                primaryParserError -> DecoderTrackType.VIDEO
                else -> null
            }
            val rejectedFfmpegReader = primaryParserError && item.usesFfmpegExtractor
            if (rejectedFfmpegReader) ffmpegReaderFailed = true
            if (trackType == null) {
                decoderRecoveryManager.onNonDecoderError()
                publishDecoderState()
                return
            }
            handleDecoderFailure(
                trackType = trackType,
                retrySoftwareReader =
                    rejectedFfmpegReader && item.videoDecoderBackend == DecoderMode.FFMPEG,
                initializing =
                    error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                        !isMediaItemReady,
            )
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            super.onPlayWhenReadyChanged(
                playWhenReady,
                reason,
            )

            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                if (mediaSession?.player?.repeatMode != Player.REPEAT_MODE_OFF) {
                    mediaSession?.player?.seekTo(0)
                    mediaSession?.player?.play()
                    return
                }
                mediaSession?.run {
                    player.clearMediaItems()
                    player.stop()
                }
                stopSelf()
            }
        }

        override fun onEvents(player: Player, events: Player.Events) {
            // Consecutive items can reuse the renderer without another first-frame callback.
            if (player.playbackState != Player.STATE_READY ||
                !events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_PLAYBACK_STATE_CHANGED,
                )
            ) {
                return
            }
            val currentMediaItem = player.currentMediaItem ?: return
            if (currentMediaItem.isMusicItem) {
                // EVENT_MEDIA_ITEM_TRANSITION can arrive before STATE_READY, so
                // dedupe by mediaId instead of relying on the transition flag.
                if (currentMediaItem.mediaId != lastRecordedMusicMediaId) {
                    lastRecordedMusicMediaId = currentMediaItem.mediaId
                    // Drop the previous track's ReplayGain until this track's
                    // metadata arrives; tracks without a tag stay at 0 dB.
                    if (currentReplayGainMillibels != 0) {
                        currentReplayGainMillibels = 0
                        refreshMusicGain()
                    }
                    val mediaDuration = player.duration.validDurationOrNull()
                    serviceScope.launch {
                        mediaRepository.recordMediaPlay(
                            uri = currentMediaItem.mediaId,
                            duration = mediaDuration,
                        )
                    }
                    finishScrobbleCandidate()
                    beginScrobbleCandidate(
                        mediaItem = currentMediaItem,
                        durationMs = mediaDuration,
                    )
                    maybeStartLoudnessScan(mediaId = currentMediaItem.mediaId)
                    applyAudioDelayFromMediaItem(mediaItem = currentMediaItem)
                    scheduleMusicCrossfadeFadeOut(mediaId = currentMediaItem.mediaId)
                    val crossfadeMs = playerPreferences.crossfadeSeconds * 1000L
                    if (crossfadeMs > 0 && player.volume < 0.99f) {
                        // Only fade in when a crossfade fade-out actually lowered
                        // the volume (automatic transition), not on manual skips.
                        triggerAudioFadeIn(durationMs = crossfadeMs)
                    }
                }
                return
            }
            val duration = player.duration.validDurationOrNull()
            applyAudioDelayFromMediaItem(mediaItem = currentMediaItem)
            // Updating the item duration via replaceMediaItem resets the
            // current period (back to BUFFERING). Doing it on every READY
            // event loops BUFFERING<->READY forever, so the video never
            // plays (black screen with a loading spinner). Sync only
            // once per (mediaId, duration) pair instead.
            val durationSyncKey = currentMediaItem.mediaId to duration
            if (durationSyncKey != lastVideoDurationSyncKey) {
                lastVideoDurationSyncKey = durationSyncKey
                // Update the media metadata duration so that it will be used later in position discontinuity handling
                player.replaceMediaItem(
                    player.currentMediaItemIndex,
                    currentMediaItem.copy(durationMs = duration ?: 0),
                )

                serviceScope.launch {
                    mediaRepository.updateMediumLastPlayedTime(
                        uri = currentMediaItem.mediaId,
                        lastPlayedTime = System.currentTimeMillis(),
                        duration = duration,
                    )
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            super.onIsPlayingChanged(isPlaying)
            updateScrobbleSegment(isPlaying = isPlaying)
            if (isPlaying && playerPreferences.fadeOnStartOrSeek) {
                triggerAudioFadeIn()
            } else if (!isPlaying) {
                fadeJob?.cancel()
                crossfadeJob?.cancel()
                mediaSession?.player?.volume = 1f
            }
            mediaSession?.run {
                val currentMediaItem = player.currentMediaItem ?: return@run
                if (currentMediaItem.isMusicItem) return@run
                serviceScope.launch {
                    mediaRepository.updateMediumPosition(
                        uri = currentMediaItem.mediaId,
                        position = player.currentPosition,
                    )
                }
            }
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            super.onRepeatModeChanged(repeatMode)
            if (mediaSession?.player?.currentMediaItem?.isMusicItem == true) return
            serviceScope.launch {
                preferencesRepository.updatePlayerPreferences {
                    it.copy(
                        loopMode = when (repeatMode) {
                            Player.REPEAT_MODE_OFF -> LoopMode.OFF
                            Player.REPEAT_MODE_ONE -> LoopMode.ONE
                            Player.REPEAT_MODE_ALL -> LoopMode.ALL
                            else -> LoopMode.OFF
                        },
                    )
                }
            }
        }

        override fun onMetadata(metadata: CommonMetadata) {
            super.onMetadata(metadata)
            var replayGainDb: Float? = null
            for (index in 0 until metadata.length()) {
                when (val frame = metadata.get(index)) {
                    is VorbisComment -> {
                        if (frame.key.equals("REPLAYGAIN_TRACK_GAIN", ignoreCase = true)) {
                            replayGainDb = frame.value?.let { parseReplayGainDb(it) }
                        }
                    }

                    is TextInformationFrame -> {
                        val joinedValues = frame.values.joinToString(separator = " ")
                        val isReplayGainFrame =
                            frame.description?.equals(
                                "REPLAYGAIN_TRACK_GAIN",
                                ignoreCase = true,
                            ) == true ||
                                joinedValues.contains(
                                    "REPLAYGAIN_TRACK_GAIN",
                                    ignoreCase = true,
                                )
                        if (isReplayGainFrame) {
                            replayGainDb = parseReplayGainDb(joinedValues)
                        }
                    }

                    else -> Unit
                }
            }
            val millibels = replayGainDb
                ?.let { (it * 100).roundToInt().coerceIn(-3000, 2000) }
                ?: 0
            if (millibels != currentReplayGainMillibels) {
                currentReplayGainMillibels = millibels
                refreshMusicGain()
            }
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            super.onAudioSessionIdChanged(audioSessionId)
            musicAudioFxController.attach(audioSessionId)
            if (audioSessionId == C.AUDIO_SESSION_ID_UNSET) return
            try {
                loudnessEnhancer?.release()
                loudnessEnhancer = LoudnessEnhancer(audioSessionId)
                refreshMusicGain()
            } catch (e: Exception) {
                e.printStackTrace()
                loudnessEnhancer = null
            }
        }
    }

    private fun updateScrobbleSegment(isPlaying: Boolean) {
        val candidate = scrobbleCandidate ?: return
        val now = System.currentTimeMillis()
        if (isPlaying) {
            if (candidate.segmentStartedAtMs == 0L) {
                candidate.segmentStartedAtMs = now
            }
        } else if (candidate.segmentStartedAtMs > 0L) {
            candidate.accumulatedListeningMs += now - candidate.segmentStartedAtMs
            candidate.segmentStartedAtMs = 0L
        }
    }

    private fun beginScrobbleCandidate(mediaItem: MediaItem, durationMs: Long?) {
        val metadata = mediaItem.mediaMetadata
        val duration = durationMs?.takeIf { it > 0L }
            ?: metadata.durationMs?.takeIf { it > 0L }
            ?: 0L
        scrobbleCandidate = ScrobbleCandidate(
            mediaId = mediaItem.mediaId,
            title = metadata.title?.toString().orEmpty(),
            artist = metadata.artist?.toString().orEmpty(),
            album = metadata.albumTitle?.toString().orEmpty(),
            durationMs = duration,
            startedAtEpochSec = System.currentTimeMillis() / 1_000L,
            segmentStartedAtMs = if (exoPlayer?.isPlaying == true) {
                System.currentTimeMillis()
            } else {
                0L
            },
        )
    }

    private fun finishScrobbleCandidate() {
        val candidate = scrobbleCandidate ?: return
        scrobbleCandidate = null
        if (candidate.segmentStartedAtMs > 0L) {
            candidate.accumulatedListeningMs +=
                System.currentTimeMillis() - candidate.segmentStartedAtMs
            candidate.segmentStartedAtMs = 0L
        }
        val prefs = playerPreferences
        if (!prefs.scrobbleEnabled) return
        val token = prefs.listenBrainzToken.trim()
        if (token.isEmpty() || candidate.title.isBlank()) return
        val listenedMs = candidate.accumulatedListeningMs
        val thresholdMs = if (candidate.durationMs > 0L) {
            minOf(candidate.durationMs / 2, 240_000L)
        } else {
            240_000L
        }
        if (listenedMs < thresholdMs || listenedMs < 30_000L) return
        serviceScope.launch(Dispatchers.IO) {
            submitListenBrainzScrobble(candidate = candidate, token = token)
        }
    }

    private fun submitListenBrainzScrobble(candidate: ScrobbleCandidate, token: String) {
        runCatching {
            val metadata = JSONObject().apply {
                put("track_name", candidate.title)
                if (candidate.artist.isNotBlank()) put("artist_name", candidate.artist)
                if (candidate.album.isNotBlank()) put("release_name", candidate.album)
            }
            val listen = JSONObject().apply {
                put("listened_at", candidate.startedAtEpochSec)
                put("track_metadata", metadata)
            }
            val body = JSONObject().apply {
                put("listen_type", "single")
                put("payload", JSONArray().put(listen))
            }.toString()
            val connection = (
                URL("https://api.listenbrainz.org/1/submit-listens").openConnection()
                    as HttpURLConnection
                ).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 10_000
                doOutput = true
                setRequestProperty("Authorization", "Token $token")
                setRequestProperty("Content-Type", "application/json")
            }
            try {
                connection.outputStream.use { output ->
                    output.write(body.toByteArray(Charsets.UTF_8))
                }
                connection.responseCode
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun maybeStartLoudnessScan(mediaId: String) {
        val prefs = playerPreferences
        if (!prefs.replayGainEnabled || !prefs.loudnessScanEnabled) return
        if (currentReplayGainMillibels != 0) return
        scannedLoudnessGainsMb[mediaId]?.let { cachedGain ->
            if (cachedGain != 0) {
                currentReplayGainMillibels = cachedGain
                refreshMusicGain()
            }
            return
        }
        serviceScope.launch(Dispatchers.IO) {
            val gainMb = scanTrackLoudnessGainMillibels(mediaId = mediaId) ?: return@launch
            scannedLoudnessGainsMb[mediaId] = gainMb
            if (gainMb != 0 && lastRecordedMusicMediaId == mediaId &&
                currentReplayGainMillibels == 0 &&
                playerPreferences.replayGainEnabled
            ) {
                currentReplayGainMillibels = gainMb
                refreshMusicGain()
            }
        }
    }

    private fun scanTrackLoudnessGainMillibels(mediaId: String): Int? = runCatching {
        val uri = Uri.parse(mediaId)
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(applicationContext, uri, null)
            var trackIndex = -1
            var audioFormat: MediaFormat? = null
            for (index in 0 until extractor.trackCount) {
                val candidateFormat = extractor.getTrackFormat(index)
                val mime = candidateFormat.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    trackIndex = index
                    audioFormat = candidateFormat
                    break
                }
            }
            val format = audioFormat
            if (trackIndex < 0 || format == null) return null
            extractor.selectTrack(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.isEmpty()) return null
            decoder = MediaCodec.createDecoderByType(mime).apply {
                configure(format, null, null, 0)
                start()
            }
            val activeDecoder = decoder
            val info = MediaCodec.BufferInfo()
            var sumSquares = 0.0
            var sampleCount = 0L
            var lastSampleTimeUs = 0L
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                if (!inputDone) {
                    val inputIndex = activeDecoder.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val inputBuffer = activeDecoder.getInputBuffer(inputIndex)
                        val sampleSize = if (inputBuffer != null) {
                            extractor.readSampleData(inputBuffer, 0)
                        } else {
                            -1
                        }
                        if (sampleSize < 0) {
                            activeDecoder.queueInputBuffer(
                                inputIndex,
                                0,
                                0,
                                0,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            val sampleTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                            activeDecoder.queueInputBuffer(
                                inputIndex,
                                0,
                                sampleSize,
                                sampleTimeUs,
                                0,
                            )
                            extractor.advance()
                            lastSampleTimeUs = sampleTimeUs
                        }
                    }
                }
                val outputIndex = activeDecoder.dequeueOutputBuffer(info, 10_000)
                if (outputIndex >= 0) {
                    val outputBuffer = activeDecoder.getOutputBuffer(outputIndex)
                    if (outputBuffer != null && info.size > 0) {
                        outputBuffer.position(info.offset)
                        outputBuffer.limit(info.offset + info.size)
                        val shorts = outputBuffer
                            .order(java.nio.ByteOrder.LITTLE_ENDIAN)
                            .asShortBuffer()
                        while (shorts.hasRemaining()) {
                            val sample = shorts.get().toDouble() / 32768.0
                            sumSquares += sample * sample
                            sampleCount++
                        }
                    }
                    activeDecoder.releaseOutputBuffer(outputIndex, false)
                    val endOfStream =
                        info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    if (endOfStream || lastSampleTimeUs > 45_000_000L) {
                        outputDone = true
                    }
                }
            }
            if (sampleCount == 0L) return null
            val rms = sqrt(sumSquares / sampleCount.toDouble())
            if (rms <= 0.0) return null
            val rmsDb = 20.0 * log10(rms)
            val gainDb = (-14.0 - rmsDb).coerceIn(-12.0, 6.0)
            (gainDb * 100.0).roundToInt().coerceIn(-1200, 600)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            extractor.release()
        }
    }.getOrNull()

    private fun applyAudioDelayFromMediaItem(mediaItem: MediaItem) {
        AudioDelayProcessorHolder.processor.delayMs =
            mediaItem.mediaMetadata.audioDelayMilliseconds ?: 0L
    }

    private suspend fun autoLibraryTracks(): List<AudioTrack> =
        runCatching { audioRepository.fetchAudioTracks() }.getOrDefault(emptyList())

    private fun autoLibraryRootItem(): MediaItem = MediaItem.Builder()
        .setMediaId(AUTO_ROOT_ID)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(getString(coreUiR.string.app_name))
                .setIsBrowsable(true)
                .build(),
        )
        .build()

    private fun autoFolderItem(
        mediaId: String,
        title: String,
        artworkUriString: String = "",
    ): MediaItem = MediaItem.Builder()
        .setMediaId(mediaId)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setIsBrowsable(true)
                .apply {
                    if (artworkUriString.isNotBlank()) {
                        setArtworkUri(Uri.parse(artworkUriString))
                    }
                }
                .build(),
        )
        .build()

    private fun AudioTrack.toAutoMediaItem(): MediaItem = MediaItem.Builder()
        .setMediaId(uriString)
        .setUri(uriString)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist.ifBlank { null })
                .setAlbumTitle(album.ifBlank { null })
                .setArtworkUri(
                    albumArtUriString.takeIf { it.isNotBlank() }?.let(Uri::parse),
                )
                .setDurationMs(duration.takeIf { it > 0L })
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .build(),
        )
        .build()

    private suspend fun autoLibraryChildren(parentId: String): List<MediaItem>? = when {
        parentId == AUTO_ROOT_ID -> listOf(
            autoFolderItem(
                mediaId = AUTO_ALL_ID,
                title = getString(coreUiR.string.auto_all_songs),
            ),
            autoFolderItem(
                mediaId = AUTO_ALBUMS_ID,
                title = getString(coreUiR.string.albums),
            ),
            autoFolderItem(
                mediaId = AUTO_ARTISTS_ID,
                title = getString(coreUiR.string.auto_artists),
            ),
        )

        parentId == AUTO_ALL_ID -> autoLibraryTracks().map { it.toAutoMediaItem() }

        parentId == AUTO_ALBUMS_ID -> autoLibraryTracks()
            .groupBy { it.albumId to it.album }
            .map { (key, albumTracks) ->
                autoFolderItem(
                    mediaId = "$AUTO_ALBUM_PREFIX/${key.first}/${Uri.encode(key.second)}",
                    title = key.second.ifBlank {
                        getString(coreUiR.string.unknown_album)
                    },
                    artworkUriString = albumTracks.first().albumArtUriString,
                )
            }

        parentId.startsWith("$AUTO_ALBUM_PREFIX/") -> {
            val parts = parentId.split("/", limit = 3)
            val albumId = parts.getOrNull(1)?.toLongOrNull()
            val albumName = parts.getOrNull(2)?.let(Uri::decode).orEmpty()
            autoLibraryTracks()
                .filter { it.albumId == albumId && it.album == albumName }
                .map { it.toAutoMediaItem() }
        }

        parentId == AUTO_ARTISTS_ID -> autoLibraryTracks()
            .groupBy { it.artist }
            .map { (artist, _) ->
                autoFolderItem(
                    mediaId = "$AUTO_ARTIST_PREFIX/${Uri.encode(artist)}",
                    title = artist.ifBlank {
                        getString(coreUiR.string.unknown_artist)
                    },
                )
            }

        parentId.startsWith("$AUTO_ARTIST_PREFIX/") -> {
            val artist = Uri.decode(parentId.removePrefix("$AUTO_ARTIST_PREFIX/"))
            autoLibraryTracks()
                .filter { it.artist == artist }
                .map { it.toAutoMediaItem() }
        }

        else -> null
    }

    private suspend fun autoLibraryItem(mediaId: String): MediaItem? = when {
        mediaId == AUTO_ROOT_ID -> autoLibraryRootItem()

        mediaId == AUTO_ALL_ID -> autoFolderItem(
            mediaId = AUTO_ALL_ID,
            title = getString(coreUiR.string.auto_all_songs),
        )

        mediaId == AUTO_ALBUMS_ID -> autoFolderItem(
            mediaId = AUTO_ALBUMS_ID,
            title = getString(coreUiR.string.albums),
        )

        mediaId == AUTO_ARTISTS_ID -> autoFolderItem(
            mediaId = AUTO_ARTISTS_ID,
            title = getString(coreUiR.string.auto_artists),
        )

        mediaId.startsWith("$AUTO_ALBUM_PREFIX/") -> {
            val parts = mediaId.split("/", limit = 3)
            val albumName = parts.getOrNull(2)?.let(Uri::decode).orEmpty()
            autoFolderItem(
                mediaId = mediaId,
                title = albumName.ifBlank { getString(coreUiR.string.unknown_album) },
            )
        }

        mediaId.startsWith("$AUTO_ARTIST_PREFIX/") -> {
            val artist = Uri.decode(mediaId.removePrefix("$AUTO_ARTIST_PREFIX/"))
            autoFolderItem(
                mediaId = mediaId,
                title = artist.ifBlank { getString(coreUiR.string.unknown_artist) },
            )
        }

        else -> runCatching { audioRepository.getAudioTrackByUri(mediaId) }
            .getOrNull()
            ?.toAutoMediaItem()
    }

    private suspend fun autoSearchTracks(query: String): List<AudioTrack> {
        val normalizedQuery = query.trim().lowercase()
        if (normalizedQuery.isBlank()) return emptyList()
        return autoLibraryTracks().filter { track ->
            track.title.lowercase().contains(normalizedQuery) ||
                track.artist.lowercase().contains(normalizedQuery) ||
                track.album.lowercase().contains(normalizedQuery)
        }
    }

    private fun refreshMusicGain() {
        val boostGain = volumeBoostPercentToMillibels(
            percent = playerPreferences.volumeBoostPercent,
        )
        val replayGain = if (playerPreferences.replayGainEnabled) {
            currentReplayGainMillibels
        } else {
            0
        }
        setEnhancerTargetGain(
            gain = (boostGain + replayGain).coerceIn(-3500, 2500),
        )
    }

    private fun parseReplayGainDb(value: String): Float? =
        Regex("-?\\d+(?:\\.\\d+)?")
            .findAll(value)
            .lastOrNull()
            ?.value
            ?.toFloatOrNull()

    private fun setEnhancerTargetGain(gain: Int) {
        if (loudnessEnhancer == null && gain != 0) {
            val sessionId = exoPlayer?.audioSessionId ?: return
            if (sessionId == C.AUDIO_SESSION_ID_UNSET) return
            loudnessEnhancer = runCatching { LoudnessEnhancer(sessionId) }.getOrNull() ?: return
        }
        val enhancer = loudnessEnhancer ?: return

        try {
            enhancer.setTargetGain(gain)
            enhancer.enabled = gain != 0
            currentVolumeGain = enhancer.targetGain.toInt()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private val mediaSessionCallback =
        object : MediaLibraryService.MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(
            session: MediaLibraryService.MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: MediaLibraryService.LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> =
            serviceScope.future(Dispatchers.IO) {
                LibraryResult.ofItem(autoLibraryRootItem(), params)
            }

        override fun onGetItem(
            session: MediaLibraryService.MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> =
            serviceScope.future(Dispatchers.IO) {
                autoLibraryItem(mediaId = mediaId)?.let { item ->
                    LibraryResult.ofItem(item, null)
                } ?: LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
            }

        override fun onGetChildren(
            session: MediaLibraryService.MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: MediaLibraryService.LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
            serviceScope.future(Dispatchers.IO) {
                val children = autoLibraryChildren(parentId = parentId)
                if (children != null) {
                    LibraryResult.ofItemList(ImmutableList.copyOf(children), params)
                } else {
                    LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
                }
            }

        override fun onSearch(
            session: MediaLibraryService.MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: MediaLibraryService.LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> =
            serviceScope.future(Dispatchers.IO) {
                session.notifySearchResultChanged(
                    browser,
                    query,
                    autoSearchTracks(query = query).size,
                    params,
                )
                LibraryResult.ofVoid()
            }

        override fun onGetSearchResult(
            session: MediaLibraryService.MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: MediaLibraryService.LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
            serviceScope.future(Dispatchers.IO) {
                LibraryResult.ofItemList(
                    ImmutableList.copyOf(
                        autoSearchTracks(query = query).map { track ->
                            track.toAutoMediaItem()
                        },
                    ),
                    params,
                )
            }

        override fun onConnectAsync(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.ConnectionResult> = Futures.immediateFuture(
            MediaSession.ConnectionResult.accept(
                MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                    .buildUpon()
                    .addSessionCommands(customCommands)
                    .build(),
                MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS,
            ),
        )

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            cancelPendingMediaItems()
            playbackRequestGeneration++
            val request = serviceScope.future {
                val updatedMediaItems = withContext(Dispatchers.Default) {
                    updatedMediaItemsWithMetadata(mediaItems = mediaItems)
                }
                if (updatedMediaItems.firstOrNull()?.isMusicItem != true) {
                    mediaSession.player.shuffleModeEnabled = false
                    mediaSession.player.repeatMode = when (playerPreferences.loopMode) {
                        LoopMode.OFF -> Player.REPEAT_MODE_OFF
                        LoopMode.ONE -> Player.REPEAT_MODE_ONE
                        LoopMode.ALL -> Player.REPEAT_MODE_ALL
                    }
                }
                MediaSession.MediaItemsWithStartPosition(
                    updatedMediaItems,
                    startIndex,
                    startPositionMs,
                )
            }
            pendingMediaItemsRequest = request
            request.addListener(
                {
                    if (pendingMediaItemsRequest === request) pendingMediaItemsRequest = null
                },
                MoreExecutors.directExecutor(),
            )
            return request
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = serviceScope.future(Dispatchers.Default) {
            val updatedMediaItems = updatedMediaItemsWithMetadata(mediaItems = mediaItems)
            return@future updatedMediaItems.toMutableList()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> = serviceScope.future {
            val command = CustomCommands.fromSessionCommand(sessionCommand = customCommand)
                ?: return@future SessionResult(SessionError.ERROR_BAD_VALUE)

            when (command) {
                CustomCommands.ADD_SUBTITLE_TRACK -> {
                    val subtitleUri = args.getString(CustomCommands.SUBTITLE_TRACK_URI_KEY)?.toUri()
                        ?: return@future SessionResult(SessionError.ERROR_BAD_VALUE)

                    val newSubConfiguration = uriToSubtitleConfiguration(
                        uri = subtitleUri,
                        subtitleEncoding = playerPreferences.subtitleTextEncoding,
                    )
                    mediaSession?.player?.let { player ->
                        val currentMediaItem = player.currentMediaItem ?: return@let
                        val textTracks = player.currentTracks.groups.filter {
                            it.type == C.TRACK_TYPE_TEXT && it.isSupported
                        }

                        mediaRepository.updateMediumPosition(
                            uri = currentMediaItem.mediaId,
                            position = player.currentPosition,
                        )
                        mediaRepository.updateMediumSubtitleTrack(
                            uri = currentMediaItem.mediaId,
                            subtitleTrackIndex = textTracks.size,
                        )
                        mediaRepository.addExternalSubtitleToMedium(
                            uri = currentMediaItem.mediaId,
                            subtitleUri = subtitleUri,
                        )
                        player.addAdditionalSubtitleConfiguration(subtitle = newSubConfiguration)
                    }
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.ADD_AUDIO_TRACK -> {
                    val uri = args.getString(CustomCommands.AUDIO_TRACK_URI_KEY)?.toUri()
                        ?.takeIf {
                            it.scheme == ContentResolver.SCHEME_CONTENT ||
                                it.scheme == ContentResolver.SCHEME_FILE
                        }
                        ?: return@future SessionResult(SessionError.ERROR_BAD_VALUE)
                    val player = session.player
                    val mediaItem = player.currentMediaItem
                        ?: return@future SessionResult(SessionError.ERROR_INVALID_STATE)
                    val hasAudio = withContext(Dispatchers.IO) {
                        runCatching {
                            contentResolver.openFileDescriptor(
                                uri,
                                "r",
                            )?.use { descriptor ->
                                MediaInfoBuilder().from(
                                    descriptor = descriptor,
                                ).build()?.let { info ->
                                    try {
                                        info.audioStreams.isNotEmpty()
                                    } finally {
                                        info.release()
                                    }
                                }
                            } == true
                        }.getOrDefault(defaultValue = false)
                    }
                    if (!hasAudio) return@future SessionResult(SessionError.ERROR_BAD_VALUE)
                    if (player.currentMediaItem?.mediaId != mediaItem.mediaId) {
                        return@future SessionResult(SessionError.ERROR_INVALID_STATE)
                    }
                    mediaRepository.addExternalAudioToMedium(
                        mediaItem.mediaId,
                        audioUri = uri,
                    )
                    val currentItem =
                        player.currentMediaItem?.takeIf { it.mediaId == mediaItem.mediaId }
                            ?: return@future SessionResult(SessionError.ERROR_INVALID_STATE)
                    val audio = (currentItem.mediaMetadata.externalAudio + uri).distinct()
                    pendingAudioSelection = currentItem.mediaId to uri
                    val updatedItem = currentItem.withExternalAudio(
                        uris = audio,
                    ).copy(positionMs = player.currentPosition)
                    val index = player.currentMediaItemIndex
                    player.addMediaItem(
                        index + 1,
                        updatedItem,
                    )
                    player.seekTo(
                        index + 1,
                        player.currentPosition,
                    )
                    player.removeMediaItem(index)
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.SET_SKIP_SILENCE_ENABLED -> {
                    val enabled = args.getBoolean(CustomCommands.SKIP_SILENCE_ENABLED_KEY)
                    mediaSession?.player?.playerSpecificSkipSilenceEnabled = enabled
                    mediaSession?.sessionExtras =
                        Bundle(mediaSession?.sessionExtras ?: Bundle.EMPTY).apply {
                            putBoolean(
                                CustomCommands.SKIP_SILENCE_ENABLED_KEY,
                                enabled,
                            )
                        }
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.GET_SKIP_SILENCE_ENABLED -> {
                    val enabled = mediaSession?.player?.playerSpecificSkipSilenceEnabled ?: false
                    return@future SessionResult(
                        SessionResult.RESULT_SUCCESS,
                        Bundle().apply {
                            putBoolean(
                                CustomCommands.SKIP_SILENCE_ENABLED_KEY,
                                enabled,
                            )
                        },
                    )
                }

                CustomCommands.SET_IS_SCRUBBING_MODE_ENABLED -> {
                    val enabled = args.getBoolean(CustomCommands.IS_SCRUBBING_MODE_ENABLED_KEY)
                    mediaSession?.player?.setIsScrubbingModeEnabled(enabled = enabled)
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.IS_LOUDNESS_GAIN_SUPPORTED -> {
                    val isSupported = loudnessEnhancer != null
                    return@future SessionResult(
                        SessionResult.RESULT_SUCCESS,
                        Bundle().apply {
                            putBoolean(
                                CustomCommands.IS_LOUDNESS_GAIN_SUPPORTED_KEY,
                                isSupported,
                            )
                        },
                    )
                }

                CustomCommands.SET_LOUDNESS_GAIN -> {
                    val gain = args.getInt(
                        CustomCommands.LOUDNESS_GAIN_KEY,
                        0,
                    )
                    val replayGain = if (playerPreferences.replayGainEnabled) {
                        currentReplayGainMillibels
                    } else {
                        0
                    }
                    setEnhancerTargetGain(
                        gain = (gain + replayGain).coerceIn(-3500, 2500),
                    )
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.GET_LOUDNESS_GAIN -> {
                    return@future SessionResult(
                        SessionResult.RESULT_SUCCESS,
                        Bundle().apply {
                            putInt(
                                CustomCommands.LOUDNESS_GAIN_KEY,
                                currentVolumeGain,
                            )
                        },
                    )
                }

                CustomCommands.GET_AUDIO_SESSION_ID -> {
                    return@future SessionResult(
                        SessionResult.RESULT_SUCCESS,
                        Bundle().apply {
                            putInt(
                                CustomCommands.AUDIO_SESSION_ID_KEY,
                                exoPlayer?.audioSessionId ?: C.AUDIO_SESSION_ID_UNSET,
                            )
                        },
                    )
                }

                CustomCommands.SET_MUSIC_AUDIO_FX -> {
                    musicAudioFxController.update(args.toAudioFxState())
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.SET_VIDEO_DECODER_MODE -> {
                    val mode = args.decoderMode(CustomCommands.VIDEO_DECODER_MODE_KEY)
                        ?: return@future SessionResult(SessionResult.RESULT_ERROR_BAD_VALUE)
                    val player = exoPlayer
                        ?: return@future SessionResult(SessionResult.RESULT_ERROR_INVALID_STATE)
                    decoderRecoveryManager.onUserSelection(
                        DecoderTrackType.VIDEO,
                        mode = mode,
                        effectiveMode = player.currentMediaItem?.withVideoDecoder(
                            mode,
                            useFfmpegForSoftware = !ffmpegReaderFailed,
                        )?.videoDecoderBackend ?: mode,
                    )
                    videoDecoderSelectionTimeMs = SystemClock.elapsedRealtime()
                    selectDecoder(
                        DecoderTrackType.VIDEO,
                        mode = mode,
                    )
                    serviceScope.launch {
                        preferencesRepository.updateApplicationPreferences {
                            it.copy(videoDecoderMode = mode.toPreference())
                        }
                        handleUnsupportedTrack(
                            player.currentTracks,
                            DecoderTrackType.VIDEO,
                        )
                    }
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.SET_AUDIO_DECODER_MODE -> {
                    val mode = args.decoderMode(CustomCommands.AUDIO_DECODER_MODE_KEY)
                        ?: return@future SessionResult(SessionResult.RESULT_ERROR_BAD_VALUE)
                    val player = exoPlayer
                        ?: return@future SessionResult(SessionResult.RESULT_ERROR_INVALID_STATE)
                    decoderRecoveryManager.onUserSelection(
                        DecoderTrackType.AUDIO,
                        mode = mode,
                    )
                    selectDecoder(
                        DecoderTrackType.AUDIO,
                        mode = mode,
                    )
                    serviceScope.launch {
                        preferencesRepository.updateApplicationPreferences {
                            it.copy(audioDecoderMode = mode.toPreference())
                        }
                        handleUnsupportedTrack(
                            player.currentTracks,
                            DecoderTrackType.AUDIO,
                        )
                    }
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.TRY_DECODER_FALLBACK -> {
                    val retry = decoderRecoveryManager.confirmFallback()
                        ?: return@future SessionResult(SessionResult.RESULT_ERROR_INVALID_STATE)
                    if (!retryDecoderWith(retry)) {
                        return@future SessionResult(SessionResult.RESULT_ERROR_INVALID_STATE)
                    }
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.GET_SUBTITLE_DELAY -> {
                    val subtitleDelay =
                        mediaSession?.player?.playerSpecificSubtitleDelayMilliseconds ?: 0
                    return@future SessionResult(
                        SessionResult.RESULT_SUCCESS,
                        Bundle().apply {
                            putLong(
                                CustomCommands.SUBTITLE_DELAY_KEY,
                                subtitleDelay,
                            )
                        },
                    )
                }

                CustomCommands.SET_SUBTITLE_DELAY -> {
                    val subtitleDelay = args.getLong(CustomCommands.SUBTITLE_DELAY_KEY)
                    mediaSession?.player?.playerSpecificSubtitleDelayMilliseconds = subtitleDelay
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.GET_AUDIO_DELAY -> {
                    return@future SessionResult(
                        SessionResult.RESULT_SUCCESS,
                        Bundle().apply {
                            putLong(
                                CustomCommands.AUDIO_DELAY_KEY,
                                AudioDelayProcessorHolder.processor.delayMs,
                            )
                        },
                    )
                }

                CustomCommands.SET_AUDIO_DELAY -> {
                    val audioDelay = args.getLong(CustomCommands.AUDIO_DELAY_KEY, 0L)
                    AudioDelayProcessorHolder.processor.delayMs = audioDelay
                    val currentMediaId = mediaSession?.player?.currentMediaItem?.mediaId
                    if (currentMediaId != null) {
                        serviceScope.launch(Dispatchers.IO) {
                            mediaRepository.updateMediumAudioDelay(
                                uri = currentMediaId,
                                audioDelayMilliseconds = audioDelay,
                            )
                        }
                    }
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.GET_SUBTITLE_SPEED -> {
                    val subtitleSpeed = mediaSession?.player?.playerSpecificSubtitleSpeed ?: 0f
                    return@future SessionResult(
                        SessionResult.RESULT_SUCCESS,
                        Bundle().apply {
                            putFloat(
                                CustomCommands.SUBTITLE_SPEED_KEY,
                                subtitleSpeed,
                            )
                        },
                    )
                }

                CustomCommands.SET_SUBTITLE_SPEED -> {
                    val subtitleSpeed = args.getFloat(CustomCommands.SUBTITLE_SPEED_KEY)
                    mediaSession?.player?.playerSpecificSubtitleSpeed = subtitleSpeed
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }

                CustomCommands.START_BACKGROUND_PLAYBACK -> {
                    return@future startBackgroundPlayback(
                        session,
                        args,
                    )
                }

                CustomCommands.STOP_PLAYER_SESSION -> {
                    savePositionAndStopSession()
                    return@future SessionResult(SessionResult.RESULT_SUCCESS)
                }
            }
        }
    }

    private suspend fun startBackgroundPlayback(
        session: MediaSession,
        args: Bundle,
    ): SessionResult {
        val requestGeneration = ++playbackRequestGeneration
        val items = try {
            val binder = args.getBinder(CustomCommands.BACKGROUND_MEDIA_ITEMS_KEY)
                ?: return SessionResult(SessionError.ERROR_BAD_VALUE)
            withContext(Dispatchers.Default) {
                BundleListRetriever.getList(binder).map { MediaItem.fromBundle(it) }
            }
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            return SessionResult(SessionError.ERROR_BAD_VALUE)
        }
        val index = args.getInt(
            CustomCommands.BACKGROUND_START_INDEX_KEY,
            0,
        )
        val position = args.getLong(
            CustomCommands.BACKGROUND_START_POSITION_KEY,
            C.TIME_UNSET,
        )

        @Suppress("DEPRECATION")
        val speed = (args.get(CustomCommands.PLAYBACK_SPEED_KEY) as? Number)?.toFloat()
        if (items.isEmpty() || index !in items.indices ||
            items.any { it.localConfiguration?.uri == null } ||
            (position < 0 && position != C.TIME_UNSET) ||
            (
                args.containsKey(CustomCommands.PLAYBACK_SPEED_KEY) &&
                    (speed == null || !speed.isFinite() || speed <= 0)
                )
        ) {
            return SessionResult(SessionError.ERROR_BAD_VALUE)
        }
        if (requestGeneration != playbackRequestGeneration || mediaSession !== session) {
            return SessionResult(SessionError.ERROR_INVALID_STATE)
        }
        cancelPendingMediaItems()
        val generation = ++playbackRequestGeneration
        val updatedItems = withContext(Dispatchers.Default) {
            updatedMediaItemsWithMetadata(items)
        }
        if (generation != playbackRequestGeneration || mediaSession !== session) {
            return SessionResult(SessionError.ERROR_INVALID_STATE)
        }
        return session.player.run {
            setMediaItems(
                updatedItems,
                index,
                position,
            )
            speed?.let(::setPlaybackSpeed)
            prepare()
            play()
            SessionResult(
                SessionResult.RESULT_SUCCESS,
                Bundle().apply {
                    putString(
                        CustomCommands.BACKGROUND_MEDIA_URI_KEY,
                        currentMediaItem?.localConfiguration?.uri?.toString(),
                    )
                    putLong(
                        CustomCommands.BACKGROUND_POSITION_KEY,
                        currentPosition,
                    )
                    putLong(
                        CustomCommands.BACKGROUND_DURATION_KEY,
                        duration,
                    )
                },
            )
        }
    }

    override fun onGetSession(
        controllerInfo: MediaSession.ControllerInfo,
    ): MediaLibraryService.MediaLibrarySession? = mediaSession

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_RETAIN_PLAYBACK_GRANTS) {
            // A stop may arrive between the handoff acknowledgement and grant delivery.
            if (mediaSession?.player?.currentMediaItem == null) stopSelf(startId)
            // Keep the grant-bearing start record until stop so Android can revoke its grants.
            return START_REDELIVER_INTENT
        }
        return super.onStartCommand(
            intent,
            flags,
            startId,
        )
    }

    /**
     * Media button preferences that keep prev/next correct on the
     * Android 13+ lock-screen/QS player in RTL locales. The system
     * player mirrors its button row, so previous lands on the right
     * and next on the left. Claiming the back/forward slots with
     * swapped commands makes the mirrored panel render
     * previous-left / next-right again (icons follow commands).
     * The notification provider re-orders the same buttons back for
     * the (unmirrored) notification.
     */
    @OptIn(UnstableApi::class)
    private fun lockScreenMediaButtonPreferences(): List<CommandButton> =
        listOf(
            CommandButton.Builder(ICON_UNDEFINED)
                .setCustomIconResId(coreUiR.drawable.ic_skip_next)
                .setDisplayName(getString(coreUiR.string.next_track))
                .setPlayerCommand(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                .setSlots(CommandButton.SLOT_BACK)
                .setEnabled(true)
                .build(),
            CommandButton.Builder(ICON_UNDEFINED)
                .setCustomIconResId(coreUiR.drawable.ic_skip_prev)
                .setDisplayName(getString(coreUiR.string.previous_track))
                .setPlayerCommand(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                .setSlots(CommandButton.SLOT_FORWARD)
                .setEnabled(true)
                .build(),
        )

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        Logger.init(applicationContext)
        setMediaNotificationProvider(
            QueueAwareMediaNotificationProvider(context = applicationContext),
        )
        decoderManager = DecoderManager()
        val renderersFactory = object : NextRenderersFactory(
            context = applicationContext,
        ) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioOutputPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder()
                .setAudioProcessors(arrayOf(AudioDelayProcessorHolder.processor))
                .build()
        }.setDecoderManager(decoderManager = decoderManager)

        trackSelector = DefaultTrackSelector(applicationContext).apply {
            setParameters(
                buildUponParameters()
                    .setTunnelingEnabled(playerPreferences.enableTunneledPlayback)
                    .setPreferredAudioLanguage(playerPreferences.preferredAudioLanguage)
                    .setPreferredTextLanguage(playerPreferences.preferredSubtitleLanguage),
            )
        }

        val player = ExoPlayer.Builder(applicationContext)
            .setRenderersFactory(renderersFactory)
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(
                ExternalAudioMediaSourceFactory(
                    ApiMediaSourceFactory(
                        applicationContext,
                        dataSourceFactory,
                    ),
                ),
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                playerPreferences.requireAudioFocus,
            )
            .setHandleAudioBecomingNoisy(playerPreferences.pauseOnHeadsetDisconnect)
            .build()
            .also {
                exoPlayer = it
                it.setPlaybackSpeed(playerPreferences.defaultPlaybackSpeed)
                it.addListener(playbackStateListener)
                it.pauseAtEndOfMediaItems = !playerPreferences.autoplay
                it.repeatMode = when (playerPreferences.loopMode) {
                    LoopMode.OFF -> Player.REPEAT_MODE_OFF
                    LoopMode.ONE -> Player.REPEAT_MODE_ONE
                    LoopMode.ALL -> Player.REPEAT_MODE_ALL
                }
            }

        decoderManager.attach(player = player)
        player.addAnalyticsListener(decoderAnalyticsListener)

        try {
            // NOTE: do not wrap the session player in CastPlayer here.
            // CastPlayer masks COMMAND_SET_VIDEO_SURFACE (androidx/media#764),
            // so PlayerView can never attach the video surface and videos
            // stay black while audio keeps playing. Cast support must use
            // the ReplaceableForwardingPlayer hand-off pattern instead.
            mediaSession = MediaLibraryService.MediaLibrarySession.Builder(
                this,
                SkipAwareForwardingPlayer(player),
                mediaSessionCallback,
            ).apply {
                // Some Android 15 ROMs recycle shared artwork when resizing it above 500px.
                setBitmapLoader(
                    SizeLimitedBitmapLoader(
                        DataSourceBitmapLoader.Builder(this@PlayerService)
                            .setMaximumOutputDimension(MAX_SESSION_ARTWORK_SIZE * 2 - 1)
                            .build(),
                        MAX_SESSION_ARTWORK_SIZE,
                        false,
                    ),
                )
                // Route notification taps by playback kind (see
                // MediaSessionTapRouterActivity): music opens the
                // music page, video opens the video player.
                setSessionActivity(
                    PendingIntent.getActivity(
                        this@PlayerService,
                        0,
                        Intent(
                            this@PlayerService,
                            MediaSessionTapRouterActivity::class.java,
                        ),
                        PendingIntent.FLAG_IMMUTABLE,
                    ),
                )
                setCustomLayout(
                    listOf(
                        CommandButton.Builder(ICON_UNDEFINED)
                            .setCustomIconResId(coreUiR.drawable.ic_close)
                            .setDisplayName(getString(coreUiR.string.stop_player_session))
                            .setSessionCommand(CustomCommands.STOP_PLAYER_SESSION.sessionCommand)
                            .setEnabled(true)
                            .build(),
                    ),
                )
                if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) {
                    setMediaButtonPreferences(lockScreenMediaButtonPreferences())
                }
            }.build()
        } catch (e: Exception) {
            e.printStackTrace()
        }

        observePlayerPreferences(player = player)
    }

    private fun observePlayerPreferences(player: ExoPlayer) {
        var previousPrefs = playerPreferences
        serviceScope.launch {
            preferencesRepository.playerPreferences.collect { prefs ->
                val prev = previousPrefs
                if (prefs === prev) return@collect
                previousPrefs = prefs

                if (prefs.volumeBoostPercent != prev.volumeBoostPercent ||
                    prefs.replayGainEnabled != prev.replayGainEnabled
                ) {
                    refreshMusicGain()
                }

                if (prefs.requireAudioFocus != prev.requireAudioFocus) {
                    player.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(C.USAGE_MEDIA)
                            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                            .build(),
                        prefs.requireAudioFocus,
                    )
                }

                if (prefs.pauseOnHeadsetDisconnect != prev.pauseOnHeadsetDisconnect) {
                    player.setHandleAudioBecomingNoisy(prefs.pauseOnHeadsetDisconnect)
                }

                if (prefs.preferredAudioLanguage != prev.preferredAudioLanguage ||
                    prefs.preferredSubtitleLanguage != prev.preferredSubtitleLanguage ||
                    prefs.enableTunneledPlayback != prev.enableTunneledPlayback
                ) {
                    trackSelector.setParameters(
                        trackSelector.buildUponParameters()
                            .setTunnelingEnabled(prefs.enableTunneledPlayback)
                            .setPreferredAudioLanguage(prefs.preferredAudioLanguage)
                            .setPreferredTextLanguage(prefs.preferredSubtitleLanguage),
                    )
                }

                if (prefs.autoplay != prev.autoplay) {
                    player.pauseAtEndOfMediaItems = !prefs.autoplay &&
                        player.currentMediaItem?.isExplicitPlaylistItem != true &&
                        player.currentMediaItem?.isMusicItem != true
                }

                if (!prefs.fadeOnStartOrSeek && prev.fadeOnStartOrSeek) {
                    fadeJob?.cancel()
                    player.volume = 1f
                }
            }
        }
    }

    private fun triggerAudioFadeIn(durationMs: Long = 300L) {
        val exoPlayer = this.exoPlayer ?: return
        fadeJob?.cancel()
        fadeJob = serviceScope.launch {
            val steps = 12
            val stepDelayMs = (durationMs / steps).coerceAtLeast(1L)
            for (step in 0..steps) {
                exoPlayer.volume = (step.toFloat() / steps).coerceIn(
                    minimumValue = 0.05f,
                    maximumValue = 1f,
                )
                if (step < steps) delay(stepDelayMs)
            }
            exoPlayer.volume = 1f
        }
    }

    private fun scheduleMusicCrossfadeFadeOut(mediaId: String) {
        crossfadeJob?.cancel()
        val fadeMs = playerPreferences.crossfadeSeconds * 1000L
        if (fadeMs <= 0) return
        crossfadeJob = serviceScope.launch {
            var fadeOutApplied = false
            while (true) {
                val player = exoPlayer ?: return@launch
                val item = player.currentMediaItem ?: return@launch
                if (item.mediaId != mediaId || !item.isMusicItem) return@launch
                val duration = player.duration.validDurationOrNull() ?: return@launch
                val remainingMs = duration - player.currentPosition
                if (remainingMs <= 0) return@launch
                if (remainingMs <= fadeMs) {
                    fadeOutApplied = true
                    player.volume = (remainingMs.toFloat() / fadeMs).coerceIn(0.05f, 1f)
                } else if (fadeOutApplied) {
                    // Seeked back out of the fade zone: restore full volume.
                    fadeOutApplied = false
                    player.volume = 1f
                }
                delay(100)
            }
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player ?: return
        if (!player.playWhenReady || player.mediaItemCount == 0 ||
            player.playbackState == Player.STATE_ENDED
        ) {
            serviceScope.launch { savePositionAndStopSession() }
        }
    }

    private suspend fun savePositionAndStopSession() {
        cancelPendingMediaItems()
        val generation = ++playbackRequestGeneration
        mediaSession?.run {
            val mediaItem = player.currentMediaItem
            val position = player.currentPosition
            player.clearMediaItems()
            player.stop()
            mediaItem?.takeUnless { it.isMusicItem }?.let {
                mediaRepository.updateMediumPosition(
                    uri = mediaItem.mediaId,
                    position = position,
                )
            }
        }
        if (generation == playbackRequestGeneration) stopSelf()
    }

    private fun cancelPendingMediaItems() {
        // Cancelling drains Media3's queued commands, which may submit another queue.
        while (true) {
            val request = pendingMediaItemsRequest ?: return
            pendingMediaItemsRequest = null
            request.cancel(false)
        }
    }

    override fun onDestroy() {
        if (activeInstance === this) activeInstance = null
        cancelPendingMediaItems()
        finishScrobbleCandidate()
        super.onDestroy()
        fadeJob?.cancel()
        crossfadeJob?.cancel()
        artworkLoadJob?.cancel()
        loudnessEnhancer?.release()
        loudnessEnhancer = null
        musicAudioFxController.release()
        mediaSession?.run {
            player.clearMediaItems()
            player.stop()
            player.removeListener(playbackStateListener)
            decoderManager.detach()
            player.release()
            release()
            mediaSession = null
        }
        // Queue release before a new service can open another connection.
        applicationScope.launch(start = CoroutineStart.UNDISPATCHED) { dataSourceFactory.release() }
        serviceScope.cancel()
    }

    private fun Long.validDurationOrNull(): Long? = takeIf { it != C.TIME_UNSET && it >= 0 }

    private suspend fun updatedMediaItemsWithMetadata(
        mediaItems: List<MediaItem>,
    ): List<MediaItem> = supervisorScope {
        mediaItems.map { mediaItem ->
            async {
                if (mediaItem.isMusicItem) {
                    val existingArtwork = mediaItem.mediaMetadata.artworkUri
                    return@async if (existingArtwork != null) {
                        mediaItem
                    } else {
                        mediaItem.withArtwork(uri = getDefaultArtworkUri())
                    }
                }
                val uri = mediaItem.mediaId.toUri()
                val isNetwork = mediaItem.isNetworkMediaItem()

                val video = if (isNetwork) {
                    null
                } else {
                    mediaRepository.getVideoByUri(
                        uri = mediaItem.mediaId,
                    )
                }
                val videoState = mediaRepository.getVideoState(uri = mediaItem.mediaId)

                val externalSubs = videoState?.externalSubs ?: emptyList()
                val savedAudio = videoState?.externalAudio.orEmpty()
                val externalAudio = withContext(Dispatchers.IO) {
                    savedAudio.filter { uri ->
                        runCatching {
                            contentResolver.openAssetFileDescriptor(
                                uri,
                                "r",
                            )?.use { true } == true
                        }
                            .getOrDefault(defaultValue = false)
                    }
                }
                val localSubs = if (!isNetwork) {
                    (videoState?.path ?: getPath(uri = uri))?.let {
                        File(it).getLocalSubtitles(
                            context = this@PlayerService,
                            excludeSubsList = externalSubs,
                        )
                    } ?: emptyList()
                } else {
                    emptyList()
                }

                val existingSubConfigurations =
                    mediaItem.localConfiguration?.subtitleConfigurations ?: emptyList()
                val subConfigurations = (localSubs + externalSubs).map { subtitleUri ->
                    uriToSubtitleConfiguration(
                        uri = subtitleUri,
                        subtitleEncoding = playerPreferences.subtitleTextEncoding,
                    )
                }

                // Local items get a placeholder now and their real artwork in the background;
                // network items have no thumbnail to extract, so keep any supplied artwork.
                val artworkUri = if (isNetwork) {
                    mediaItem.mediaMetadata.artworkUri ?: getDefaultArtworkUri()
                } else {
                    getDefaultArtworkUri()
                }

                val title =
                    mediaItem.mediaMetadata.title ?: video?.nameWithExtension
                        ?: getFilenameFromUri(uri = uri)
                val positionMs = mediaItem.mediaMetadata.positionMs ?: videoState?.position
                val videoScale = mediaItem.mediaMetadata.videoZoom ?: videoState?.videoScale
                val audioTrackIndex =
                    mediaItem.mediaMetadata.audioTrackIndex ?: videoState?.audioTrackIndex
                val subtitleTrackIndex =
                    mediaItem.mediaMetadata.subtitleTrackIndex ?: videoState?.subtitleTrackIndex
                val subtitleDelay =
                    mediaItem.mediaMetadata.subtitleDelayMilliseconds
                        ?: videoState?.subtitleDelayMilliseconds
                val subtitleSpeed =
                    mediaItem.mediaMetadata.subtitleSpeed ?: videoState?.subtitleSpeed
                val audioDelay =
                    mediaItem.mediaMetadata.audioDelayMilliseconds
                        ?: videoState?.audioDelayMilliseconds

                mediaItem.buildUpon().apply {
                    setSubtitleConfigurations(existingSubConfigurations + subConfigurations)
                    setMediaMetadata(
                        MediaMetadata.Builder().apply {
                            setTitle(title)
                            setArtworkUri(artworkUri)
                            setExtras(
                                positionMs = positionMs,
                                videoScale = videoScale,
                                audioTrackIndex = audioTrackIndex.takeIf {
                                    externalAudio == savedAudio
                                },
                                subtitleTrackIndex = subtitleTrackIndex,
                                subtitleDelayMilliseconds = subtitleDelay,
                                audioDelayMilliseconds = audioDelay,
                                subtitleSpeed = subtitleSpeed,
                                videoDecoderMode = mediaItem.mediaMetadata.videoDecoderMode,
                                audioDecoderMode = mediaItem.mediaMetadata.audioDecoderMode,
                                ffmpegExtraction = mediaItem.mediaMetadata.ffmpegExtraction,
                            )
                        }.build(),
                    )
                }.build().withExternalAudio(uris = externalAudio)
            }
        }.awaitAll()
    }

    private fun publishDecoderState() {
        val session = mediaSession ?: return
        val recoveryState = decoderRecoveryManager.state
        session.sessionExtras = Bundle(session.sessionExtras).apply {
            putString(
                CustomCommands.VIDEO_DECODER_MODE_KEY,
                decoderManager.activeVideoMode?.playerMode()?.let {
                    if (it == DecoderMode.HARDWARE &&
                        session.player.currentMediaItem?.usesFfmpegExtractor == true
                    ) {
                        DecoderMode.HW_PLUS
                    } else {
                        it
                    }
                }?.name,
            )
            putString(
                CustomCommands.AUDIO_DECODER_MODE_KEY,
                activeAudioMode?.name,
            )
            putString(
                CustomCommands.DECODER_RECOVERY_STATUS_KEY,
                recoveryState.status.name,
            )
            putString(
                CustomCommands.DECODER_RECOVERY_TRACK_TYPE_KEY,
                recoveryState.trackType?.name,
            )
            putString(
                CustomCommands.UNSUPPORTED_DECODER_MODE_KEY,
                recoveryState.unsupportedMode?.name,
            )
        }
    }

    private fun retryDecoderWith(retry: DecoderRetry): Boolean {
        val player = exoPlayer ?: return false
        if (player.currentMediaItem == null ||
            !decoderRecoveryManager.takeRetry(retry)
        ) {
            return false
        }
        val shouldPrepare = player.playerError != null
        if (retry.trackType == DecoderTrackType.VIDEO &&
            player.currentPosition in 1L until DECODER_RESTART_WINDOW_MS
        ) {
            player.seekTo(0)
        }
        selectDecoder(
            retry.trackType,
            retry.mode,
        )
        if (shouldPrepare && player.mediaItemCount > 0) {
            player.prepare()
        }
        return true
    }

    private fun handleUnsupportedTracks(tracks: Tracks) {
        handleUnsupportedTrack(
            tracks = tracks,
            DecoderTrackType.VIDEO,
        )
        handleUnsupportedTrack(
            tracks = tracks,
            DecoderTrackType.AUDIO,
        )
    }

    private fun handleUnsupportedTrack(tracks: Tracks, trackType: DecoderTrackType) {
        val mediaTrackType = trackType.mediaTrackType
        val groups = tracks.groups.filter { it.type == mediaTrackType }
        val hasTrack =
            groups.isNotEmpty() || trackSelector.unmappedTrackCount(trackType = mediaTrackType) > 0
        if (!hasTrack || groups.any { it.isSupported(true) }) return

        handleDecoderFailure(trackType = trackType)
    }

    private fun handleDecoderFailure(
        trackType: DecoderTrackType,
        initializing: Boolean = false,
        retrySoftwareReader: Boolean = false,
    ) {
        val item = mediaSession?.player?.currentMediaItem ?: return
        val mode = when (trackType) {
            DecoderTrackType.VIDEO -> item.videoDecoderBackend
            DecoderTrackType.AUDIO -> item.mediaMetadata.audioDecoderMode ?: DecoderMode.AUTO
        }
        val recentVideoSelection = videoDecoderSelectionTimeMs?.let {
            SystemClock.elapsedRealtime() - it < DECODER_RESTART_WINDOW_MS
        } == true
        val retry = decoderRecoveryManager.onDecoderFailure(
            trackType = trackType,
            mode = mode,
            requestedMode = if (trackType ==
                DecoderTrackType.VIDEO
            ) {
                item.mediaMetadata.videoDecoderMode ?: mode
            } else {
                mode
            },
            // shortcut: use source eligibility until NextLib exposes native codec compatibility.
            retrySoftwareReader = retrySoftwareReader,
            canTryHwPlus = trackType == DecoderTrackType.VIDEO && !ffmpegReaderFailed &&
                item.copy(videoDecoderMode = DecoderMode.HW_PLUS).usesFfmpegExtractor,
            showConfirmation =
                trackType == DecoderTrackType.AUDIO || initializing || recentVideoSelection,
        )
        publishDecoderState()
        if (retry == null) return
        serviceScope.launch { retryDecoderWith(retry) }
    }

    private fun selectDecoder(trackType: DecoderTrackType, mode: DecoderMode) {
        when (trackType) {
            DecoderTrackType.VIDEO -> decoderManager.selectVideoDecoder(
                mode = (
                    if (mode ==
                        DecoderMode.AUTO
                    ) {
                        DecoderMode.HARDWARE
                    } else {
                        mode
                    }
                    ).systemDecoderMode,
            )

            DecoderTrackType.AUDIO -> decoderManager.selectAudioDecoder(
                mode = mode.systemDecoderMode,
            )
        }
        val player = mediaSession?.player
        val mediaItem = player?.currentMediaItem
        if (mediaItem != null) {
            val updatedItem = when (trackType) {
                DecoderTrackType.VIDEO -> mediaItem.withVideoDecoder(
                    mode,
                    useFfmpegForSoftware = !ffmpegReaderFailed,
                )

                DecoderTrackType.AUDIO -> mediaItem.copy(audioDecoderMode = mode)
            }
            if (trackType == DecoderTrackType.VIDEO &&
                mediaItem.usesFfmpegExtractor != updatedItem.usesFfmpegExtractor
            ) {
                reloadSource(updatedItem)
            } else {
                player.replaceMediaItem(
                    player.currentMediaItemIndex,
                    updatedItem,
                )
            }
        }
        publishDecoderState()
    }

    private fun reloadSource(item: MediaItem) {
        val player = mediaSession?.player ?: return
        pendingSourceReloadId = item.mediaId
        player.reloadCurrentMediaItem(item)
    }

    private fun restoreDecoderChoices(mediaItem: MediaItem?) {
        val appPreferences = preferencesRepository.applicationPreferences.value
        val videoMode = mediaItem?.mediaMetadata?.videoDecoderMode
            ?: appPreferences.videoDecoderMode.toDecoderMode()
        val audioMode = mediaItem?.mediaMetadata?.audioDecoderMode
            ?: appPreferences.audioDecoderMode.toDecoderMode()
        selectDecoder(
            DecoderTrackType.VIDEO,
            mode = videoMode,
        )
        selectDecoder(
            DecoderTrackType.AUDIO,
            mode = audioMode,
        )
    }

    private fun DefaultTrackSelector.unmappedTrackCount(trackType: Int): Int {
        val trackGroups = currentMappedTrackInfo?.unmappedTrackGroups ?: return 0
        return (0 until trackGroups.length).count { index -> trackGroups[index].type == trackType }
    }

    private fun PlaybackException.decoderTrackType(): DecoderTrackType? {
        val playbackError = this as? ExoPlaybackException ?: return null
        val formatTrackType = MimeTypes.getTrackType(playbackError.rendererFormat?.sampleMimeType)
        val mediaTrackType = formatTrackType.takeIf {
            it == C.TRACK_TYPE_VIDEO || it == C.TRACK_TYPE_AUDIO
        } ?: trackSelector.currentMappedTrackInfo
            ?.takeIf { playbackError.rendererIndex in 0 until it.rendererCount }
            ?.getRendererType(playbackError.rendererIndex)

        return when (mediaTrackType) {
            C.TRACK_TYPE_VIDEO -> DecoderTrackType.VIDEO
            C.TRACK_TYPE_AUDIO -> DecoderTrackType.AUDIO
            else -> null
        }
    }

    private fun getDefaultArtworkUri(): Uri = Uri.Builder().apply {
        val defaultArtwork = R.drawable.artwork_default
        scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
        authority(resources.getResourcePackageName(defaultArtwork))
        appendPath(resources.getResourceTypeName(defaultArtwork))
        appendPath(resources.getResourceEntryName(defaultArtwork))
    }.build()

    private fun loadArtworkForCurrentMediaItem() {
        artworkLoadJob?.cancel()
        artworkLoadJob = serviceScope.launch(Dispatchers.Main) {
            val player = mediaSession?.player ?: return@launch
            val currentMediaItem = player.currentMediaItem ?: return@launch
            if (currentMediaItem.mediaMetadata.artworkData != null) return@launch

            val artworkUri = loadArtworkForMediaItem(mediaItem = currentMediaItem)
                ?: getDefaultArtworkUri()

            val updatedPlayer = mediaSession?.player ?: return@launch
            val updatedMediaItem = updatedPlayer.currentMediaItem ?: return@launch
            if (updatedMediaItem.mediaId != currentMediaItem.mediaId) return@launch

            updatedPlayer.replaceMediaItem(
                updatedPlayer.currentMediaItemIndex,
                updatedMediaItem.withArtwork(uri = artworkUri),
            )
        }
    }
    private suspend fun loadArtworkForMediaItem(mediaItem: MediaItem): Uri? =
        withContext(Dispatchers.IO) {
            val defaultArtwork = getDefaultArtworkUri()
            if (mediaItem.isMusicItem) {
                val albumArtUri = mediaItem.mediaMetadata.artworkUri
                    ?.takeUnless { it == defaultArtwork }
                    ?: return@withContext null
                val canOpenAlbumArt = runCatching {
                    contentResolver.openInputStream(albumArtUri)?.use { true } == true
                }.getOrDefault(false)
                return@withContext if (canOpenAlbumArt) albumArtUri else null
            }
            val uri = mediaItem.mediaMetadata.artworkUri
                ?.takeUnless { it == defaultArtwork }
                ?: if (mediaItem.isNetworkMediaItem()) {
                    return@withContext null
                } else {
                    mediaItem.mediaId.toUri()
                }
            return@withContext try {
                val request = ImageRequest.Builder(context = this@PlayerService)
                    .data(data = uri)
                    .size(
                        width = 512,
                        height = 512,
                    )
                    .build()
                imageLoader.execute(request = request)
                val diskCache = imageLoader.diskCache ?: return@withContext null
                return@withContext diskCache.openSnapshot(uri.toString())?.use { snapshot ->
                    snapshot.data.toFile().toUri()
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                null
            }
        }

    private val MediaItem.isMusicItem: Boolean
        get() = mediaMetadata.mediaType == MediaMetadata.MEDIA_TYPE_MUSIC

    private fun MediaItem.isNetworkMediaItem(): Boolean {
        val uri = localConfiguration?.uri ?: return false
        return uri.scheme?.lowercase() in REMOTE_SCHEMES || NetworkUri.isNetworkUri(uri = uri)
    }

    private fun MediaItem.withArtwork(uri: Uri): MediaItem = buildUpon()
        .setMediaMetadata(
            mediaMetadata.buildUpon()
                .setArtworkUri(uri)
                .build(),
        )
        .build()
}

internal val PlaybackException.isDecoderFailure: Boolean
    get() = when (errorCode) {
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED,
        -> true

        else -> false
    }

private val DecoderTrackType.mediaTrackType: Int
    get() = when (this) {
        DecoderTrackType.VIDEO -> C.TRACK_TYPE_VIDEO
        DecoderTrackType.AUDIO -> C.TRACK_TYPE_AUDIO
    }

private const val DECODER_RESTART_WINDOW_MS = 5_000L
private const val DECODER_LOG_TAG = "Decoder"
private const val MAX_SESSION_ARTWORK_SIZE = 500

@get:UnstableApi
@set:UnstableApi
private var Player.playerSpecificSkipSilenceEnabled: Boolean
    @OptIn(UnstableApi::class)
    get() = when (this) {
        is ExoPlayer -> this.skipSilenceEnabled
        else -> false
    }
    set(value) {
        when (this) {
            is ExoPlayer -> this.skipSilenceEnabled = value
        }
    }

@get:UnstableApi
@set:UnstableApi
private var Player.playerSpecificSubtitleDelayMilliseconds: Long
    @OptIn(UnstableApi::class)
    get() = when (this) {
        is ExoPlayer -> this.subtitleDelayMilliseconds
        else -> 0L
    }
    set(value) {
        when (this) {
            is ExoPlayer -> this.subtitleDelayMilliseconds = value
        }
    }

@get:UnstableApi
@set:UnstableApi
private var Player.playerSpecificSubtitleSpeed: Float
    @OptIn(UnstableApi::class)
    get() = when (this) {
        is ExoPlayer -> this.subtitleSpeed
        else -> 0f
    }
    set(value) {
        when (this) {
            is ExoPlayer -> this.subtitleSpeed = value
        }
    }

/** Schemes Media3 streams over the network itself, as opposed to reading from local storage. */
private val REMOTE_SCHEMES = setOf(
    "http",
    "https",
    "rtsp",
)

// Vendor MediaCodec decoders can omit both acceleration flags.
internal fun String.audioDecoderMode(): DecoderMode =
    if (startsWith("ffmpeg")) DecoderMode.FFMPEG else DecoderMode.HARDWARE

private fun volumeBoostPercentToMillibels(percent: Int): Int =
    // Mirrors VolumeState's mapping: 100% is unity gain, 200% is +2000 mB (+20 dB).
    (percent.coerceIn(100, 200) - 100) * 20

/**
 * Forwards player commands but makes manual prev/next always move between
 * tracks. ExoPlayer treats seek-to-next/previous as a restart of the current
 * item while REPEAT_MODE_ONE is active, which made the lock-screen "next"
 * button repeat the same song instead of advancing; repeat-one still applies
 * to automatic track transitions at the end of an item.
 */
@OptIn(UnstableApi::class)
private class SkipAwareForwardingPlayer(player: Player) : ForwardingPlayer(player) {

    override fun seekToNextMediaItem() {
        Logger.logInfo(
            "MediaButtons",
            "seekToNextMediaItem invoked index=$currentMediaItemIndex",
        )
        if (repeatMode != Player.REPEAT_MODE_ONE) {
            super.seekToNextMediaItem()
            return
        }
        if (hasNextMediaItem()) {
            setRepeatMode(Player.REPEAT_MODE_OFF)
            super.seekToNextMediaItem()
            setRepeatMode(Player.REPEAT_MODE_ONE)
        } else if (mediaItemCount > 1) {
            seekTo(0, 0L)
        }
    }

    override fun seekToPreviousMediaItem() {
        Logger.logInfo(
            "MediaButtons",
            "seekToPreviousMediaItem invoked index=$currentMediaItemIndex " +
                "pos=$currentPosition",
        )
        val shouldMoveToPrevious = repeatMode == Player.REPEAT_MODE_ONE &&
            currentPosition <= MAX_SEEK_TO_PREVIOUS_POSITION_MS &&
            hasPreviousMediaItem()
        if (!shouldMoveToPrevious) {
            super.seekToPreviousMediaItem()
            return
        }
        setRepeatMode(Player.REPEAT_MODE_OFF)
        super.seekToPreviousMediaItem()
        setRepeatMode(Player.REPEAT_MODE_ONE)
    }

    private companion object {
        const val MAX_SEEK_TO_PREVIOUS_POSITION_MS = 3_000L
    }
}

private const val AUTO_ROOT_ID = "auto_root"
private const val AUTO_ALL_ID = "auto_all_songs"
private const val AUTO_ALBUMS_ID = "auto_albums"
private const val AUTO_ARTISTS_ID = "auto_artists"
private const val AUTO_ALBUM_PREFIX = "auto_album"
private const val AUTO_ARTIST_PREFIX = "auto_artist"
