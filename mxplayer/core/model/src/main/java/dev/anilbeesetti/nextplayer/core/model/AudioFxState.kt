package dev.anilbeesetti.nextplayer.core.model

/**
 * Sound-effect presets offered by the music player. [NONE] means the user
 * settings (manual equalizer bands + bass boost) are applied as-is.
 */
enum class AudioFxEffect {
    NONE,
    TUBE,
    ROTATE_3D,
    BASS_TONE,
    SURROUND,
    MAGIC,
    LIVE_TREBLE,
}

/**
 * Runtime audio-effects state of the music player. Bands are in decibels
 * (-15..+15) for the fixed 10-band UI (31Hz..16kHz); the player service maps
 * them onto whatever band count the device equalizer provides.
 */
data class AudioFxState(
    val eqEnabled: Boolean = false,
    val eqBandsDb: List<Float> = DEFAULT_EQ_BANDS,
    val eqPreampDb: Float = 0f,
    val bassBoost: Int = 0,
    val trebleBoost: Int = 0,
    val effect: AudioFxEffect = AudioFxEffect.NONE,
    val volumeBoostPercent: Int = 100,
    val playbackSpeed: Float = 1f,
    val pitch: Float = 1f,
) {
    companion object {
        val DEFAULT_EQ_BANDS: List<Float> = List(10) { 0f }

        const val EQ_BAND_COUNT = 10
        const val EQ_MIN_DB = -15f
        const val EQ_MAX_DB = 15f
    }
}
