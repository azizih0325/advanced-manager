package dev.anilbeesetti.nextplayer.core.model

import kotlinx.serialization.Serializable

@Serializable
data class PlayerPreferences(
    val resume: Resume = Resume.YES,
    val rememberPlayerBrightness: Boolean = false,
    val playerBrightness: Float = 0.5f,
    val minDurationForFastSeek: Long = 120000L,
    val rememberSelections: Boolean = true,
    val playerScreenOrientation: ScreenOrientation = ScreenOrientation.VIDEO_ORIENTATION,
    val playerVideoZoom: VideoContentScale = VideoContentScale.BEST_FIT,
    val defaultPlaybackSpeed: Float = 1.0f,
    val autoplay: Boolean = true,
    val enableTunneledPlayback: Boolean = false,
    val autoPip: Boolean = true,
    val autoBackgroundPlay: Boolean = true,
    val loopMode: LoopMode = LoopMode.OFF,

    // Controls (Gestures)
    @Deprecated(
        message =
            "Use individual enableVolumeSwipeGesture and enableBrightnessSwipeGesture instead",
    )
    val useSwipeControls: Boolean = true,
    val enableVolumeSwipeGesture: Boolean = true,
    val enableBrightnessSwipeGesture: Boolean = true,
    val useSeekControls: Boolean = true,
    val useZoomControls: Boolean = true,
    val enablePanGesture: Boolean = false,
    val doubleTapGesture: DoubleTapGesture = DoubleTapGesture.BOTH,
    val useLongPressControls: Boolean = false,
    val longPressControlsSpeed: Float = 2.0f,
    val seekIncrement: Int = DEFAULT_SEEK_INCREMENT,
    val seekSensitivity: Float = DEFAULT_SEEK_SENSITIVITY,
    val volumeGestureSensitivity: Float = DEFAULT_VOLUME_GESTURE_SENSITIVITY,
    val brightnessGestureSensitivity: Float = DEFAULT_BRIGHTNESS_GESTURE_SENSITIVITY,

    // Player Interface
    val controllerAutoHideTimeout: Int = DEFAULT_CONTROLLER_AUTO_HIDE_TIMEOUT,
    val controlButtonsPosition: ControlButtonsPosition = ControlButtonsPosition.LEFT,
    val hidePlayerButtonsBackground: Boolean = false,
    val useMaterialYouControls: Boolean = false,
    val showRemainingTime: Boolean = false,

    // Audio Preferences
    val preferredAudioLanguage: String = "",
    val pauseOnHeadsetDisconnect: Boolean = true,
    val requireAudioFocus: Boolean = true,
    val showSystemVolumePanel: Boolean = true,
    val enableVolumeBoost: Boolean = false,
    val volumeBoostPercent: Int = 100,
    val vibrateOnTrackChange: Boolean = false,
    val shakeToSkipEnabled: Boolean = false,
    val shakeToSkipCooldownSeconds: Int = 2,
    val replayGainEnabled: Boolean = false,
    val crossfadeSeconds: Int = 0,

    // Now Playing appearance (selectable from the playback screen menu)
    val nowPlayingBlurredBackdropEnabled: Boolean = true,
    val nowPlayingVinylArtworkEnabled: Boolean = true,
    val nowPlayingVisualizerEnabled: Boolean = true,
    val nowPlayingPulseRingsEnabled: Boolean = true,
    val nowPlayingQueueLinesEnabled: Boolean = true,
    val nowPlayingDynamicAccentColorsEnabled: Boolean = true,
    val nowPlayingGlassControlsEnabled: Boolean = true,
    val nowPlayingWaveformEnabled: Boolean = false,
    val nowPlayingBeatRingsEnabled: Boolean = false,
    val nowPlayingArtworkBreathingEnabled: Boolean = true,
    val nowPlayingBackdropZoomEnabled: Boolean = true,
    val nowPlayingAnimatedGradientEnabled: Boolean = true,
    val nowPlayingFloatingParticlesEnabled: Boolean = true,
    val nowPlayingArtworkReflectionEnabled: Boolean = true,
    val nowPlayingArtworkGlowEnabled: Boolean = true,
    val nowPlayingCoverLightSweepEnabled: Boolean = true,
    val nowPlayingTitleGlowEnabled: Boolean = true,
    val nowPlayingTrackTransitionEnabled: Boolean = true,
    val nowPlayingLyricsEnabled: Boolean = true,
    val fadeOnStartOrSeek: Boolean = false,
    val onlineLyricsEnabled: Boolean = true,
    val loudnessScanEnabled: Boolean = true,
    val scrobbleEnabled: Boolean = false,
    val listenBrainzToken: String = "",
    val opensubtitlesApiKey: String = "",

    // Subtitle Preferences
    val useSystemCaptionStyle: Boolean = false,
    val preferredSubtitleLanguage: String = "",
    val subtitleTextEncoding: String = "",
    val subtitleTextSize: Int = DEFAULT_SUBTITLE_TEXT_SIZE,
    val subtitleTextColor: Int = DEFAULT_SUBTITLE_TEXT_COLOR,
    val subtitleBackground: Boolean = false,
    val subtitleBackgroundColor: Int = DEFAULT_SUBTITLE_BACKGROUND_COLOR,
    val subtitleFont: Font = Font.DEFAULT,
    val subtitleTextBold: Boolean = true,
    val applyEmbeddedStyles: Boolean = true,
    // Vertical distance from the default subtitle spot, as a fraction of the player height.
    val subtitleOffsetY: Float = 0f,
) {

    companion object {
        const val DEFAULT_SEEK_INCREMENT = 10
        const val DEFAULT_SEEK_SENSITIVITY = 0.50f
        const val DEFAULT_VOLUME_GESTURE_SENSITIVITY = 0.50f
        const val DEFAULT_BRIGHTNESS_GESTURE_SENSITIVITY = 0.50f
        const val DEFAULT_SUBTITLE_TEXT_SIZE = 20
        const val DEFAULT_SUBTITLE_TEXT_COLOR = -0x1 // White (0xFFFFFFFF)
        const val DEFAULT_SUBTITLE_BACKGROUND_COLOR = -0x34000000 // Translucent black (0xCC000000)
        const val DEFAULT_CONTROLLER_AUTO_HIDE_TIMEOUT = 4
    }
}
