// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.playback
import com.wisso.wizefiles.R
import com.wisso.wizefiles.feature.audioplayer.MusicPlayerSettingsStore

import android.content.Context
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.PresetReverb
import android.media.audiofx.Virtualizer
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

/** Immutable snapshot of every user-facing audio effect setting. */
data class AudioFxSettings(
    val enabled: Boolean = true,
    val presetName: String = AudioFxPresets.FLAT_NAME,
    val customBandGainsMb: List<Int> = emptyList(),
    val customBandFreqsHz: List<Int> = emptyList(),
    val bassStrength: Int = 0,
    val virtualizerStrength: Int = 0,
    val loudnessGainMb: Int = 0,
    val balance: Float = 0f,
    val reverbPreset: Int = PresetReverb.PRESET_NONE.toInt(),
    val characterPreset: String = ""
)

/** Preset EQ curves defined in log-frequency space so they adapt to any device band layout. */
object AudioFxPresets {
    const val FLAT_NAME = "Flat"
    const val CUSTOM_NAME = "Custom"

    const val CHAR_TUBE = "Electronic Tube"
    const val CHAR_ROTATE = "3D Rotate"
    const val CHAR_TONE_LOW = "Tone Low"
    const val CHAR_SURROUND = "Surround"
    const val CHAR_MAGIC = "Magic Sound"
    const val CHAR_LIVE_TREBLE = "Live Treble"

    /**
     * Named character effects (Effects tab). Each maps onto the platform
     * effects the engine already applies: bass boost, virtualizer
     * (3D/surround), loudness enhancement and an EQ curve where needed.
     */
    data class CharacterPreset(
        val name: String,
        val labelRes: Int,
        val bass: Int,
        val virtualizer: Int,
        val loudnessMb: Int,
        val reverb: Int? = null,
        val eqPresetName: String? = null
    )

    val characterPresets: List<CharacterPreset> = listOf(
        CharacterPreset(CHAR_TUBE, R.string.audio_fx2_char_tube, bass = 300, virtualizer = 0, loudnessMb = 200),
        CharacterPreset(CHAR_ROTATE, R.string.audio_fx2_char_rotate3d, bass = 0, virtualizer = 700, loudnessMb = 100),
        CharacterPreset(CHAR_TONE_LOW, R.string.audio_fx2_char_tonelow, bass = 800, virtualizer = 0, loudnessMb = 0),
        CharacterPreset(CHAR_SURROUND, R.string.audio_fx2_char_surround, bass = 100, virtualizer = 1000, loudnessMb = 100),
        CharacterPreset(CHAR_MAGIC, R.string.audio_fx2_char_magic, bass = 300, virtualizer = 300, loudnessMb = 800),
        CharacterPreset(
            CHAR_LIVE_TREBLE,
            R.string.audio_fx2_char_livetreble,
            bass = 0,
            virtualizer = 0,
            loudnessMb = 150,
            eqPresetName = "Treble boost"
        )
    )

    /** Returns [settings] with the selected character preset's parameters applied. */
    fun withCharacter(settings: AudioFxSettings): AudioFxSettings {
        if (settings.characterPreset.isBlank()) return settings
        val preset = characterPresets.firstOrNull { it.name == settings.characterPreset }
            ?: return settings
        return settings.copy(
            bassStrength = preset.bass,
            virtualizerStrength = preset.virtualizer,
            loudnessGainMb = preset.loudnessMb,
            reverbPreset = preset.reverb ?: settings.reverbPreset,
            presetName = preset.eqPresetName ?: settings.presetName
        )
    }

    data class Preset(val name: String, val points: List<Pair<Int, Float>>)

    val presets: List<Preset> = listOf(
        Preset(FLAT_NAME, listOf(31 to 0f, 16000 to 0f)),
        Preset(
            "Bass boost",
            listOf(31 to 9f, 62 to 8f, 125 to 5f, 250 to 2f, 500 to 0f, 1000 to 0f, 4000 to 0f, 16000 to -1f)
        ),
        Preset(
            "Treble boost",
            listOf(31 to -2f, 125 to -1f, 500 to 0f, 2000 to 3f, 4000 to 6f, 8000 to 9f, 16000 to 10f)
        ),
        Preset(
            "Vocal",
            listOf(31 to -3f, 62 to -2f, 125 to 0f, 250 to 3f, 500 to 5f, 1000 to 6f, 2000 to 5f, 4000 to 2f, 8000 to 0f, 16000 to -2f)
        ),
        Preset(
            "Dance",
            listOf(31 to 6f, 62 to 7f, 125 to 4f, 250 to 0f, 500 to 1f, 1000 to 2f, 2000 to 0f, 4000 to 3f, 8000 to 5f, 16000 to 6f)
        ),
        Preset(
            "Rock",
            listOf(31 to 6f, 62 to 5f, 125 to 3f, 250 to 1f, 500 to -1f, 1000 to -2f, 2000 to 1f, 4000 to 4f, 8000 to 6f, 16000 to 7f)
        ),
        Preset(
            "Pop",
            listOf(31 to 2f, 62 to 2f, 125 to 1f, 250 to 0f, 500 to 1f, 1000 to 3f, 2000 to 3f, 4000 to 2f, 8000 to 1f, 16000 to 0f)
        ),
        Preset(
            "Jazz",
            listOf(31 to 3f, 62 to 3f, 125 to 2f, 250 to 1f, 500 to -1f, 1000 to 0f, 2000 to 1f, 4000 to 3f, 8000 to 4f, 16000 to 5f)
        ),
        Preset(
            "Classical",
            listOf(31 to 2f, 62 to 1f, 125 to 0f, 250 to -1f, 500 to -2f, 1000 to -2f, 2000 to -1f, 4000 to 1f, 8000 to 3f, 16000 to 4f)
        ),
        Preset(
            "Lo-Fi",
            listOf(31 to 3f, 62 to 4f, 125 to 3f, 250 to 2f, 500 to 1f, 1000 to 0f, 2000 to -3f, 4000 to -6f, 8000 to -9f, 16000 to -12f)
        ),
        Preset(
            "Spoken word",
            listOf(31 to -6f, 62 to -4f, 125 to -1f, 250 to 2f, 500 to 5f, 1000 to 6f, 2000 to 5f, 4000 to 2f, 8000 to -2f, 16000 to -6f)
        )
    )

    fun gainMbAt(preset: Preset, freqHz: Int): Int {
        val points = preset.points
        if (points.isEmpty()) return 0
        val freq = freqHz.coerceAtLeast(1).toDouble()
        if (freq <= points.first().first) {
            return (points.first().second * 100).roundToInt()
        }
        if (freq >= points.last().first) {
            return (points.last().second * 100).roundToInt()
        }
        for (index in 0 until points.size - 1) {
            val (freq1, gain1) = points[index]
            val (freq2, gain2) = points[index + 1]
            if (freq >= freq1 && freq <= freq2) {
                val fraction = (ln(freq) - ln(freq1.toDouble())) /
                    (ln(freq2.toDouble()) - ln(freq1.toDouble()))
                return ((gain1 + (gain2 - gain1) * fraction) * 100).roundToInt()
            }
        }
        return 0
    }

    fun gainMbFor(settings: AudioFxSettings, freqHz: Int): Int {
        if (settings.presetName == CUSTOM_NAME) {
            val freqs = settings.customBandFreqsHz
            val gains = settings.customBandGainsMb
            if (freqs.isEmpty() || gains.isEmpty()) return 0
            var bestIndex = 0
            var bestDiff = Int.MAX_VALUE
            for (index in freqs.indices) {
                val diff = abs(freqs[index] - freqHz)
                if (diff < bestDiff) {
                    bestDiff = diff
                    bestIndex = index
                }
            }
            return gains.getOrElse(bestIndex) { 0 }
        }
        val preset = presets.firstOrNull { it.name == settings.presetName } ?: return 0
        return gainMbAt(preset, freqHz)
    }
}

/** Device equalizer introspection used by the effects dialog sliders. */
object AudioFxDeviceInfo {
    val DEFAULT_RANGE_MB: IntRange = -1500..1500

    fun bandFrequenciesHz(): List<Int> = runCatching {
        val equalizer = Equalizer(0, 0)
        try {
            (0 until equalizer.numberOfBands).map { band ->
                equalizer.getCenterFreq(band.toShort()) / 1000
            }
        } finally {
            runCatching { equalizer.release() }
        }
    }.getOrDefault(emptyList())

    fun bandLevelRangeMb(): IntRange = runCatching {
        val equalizer = Equalizer(0, 0)
        try {
            val range = equalizer.bandLevelRange
            if (range.size >= 2) {
                range[0].toInt()..range[1].toInt()
            } else {
                DEFAULT_RANGE_MB
            }
        } finally {
            runCatching { equalizer.release() }
        }
    }.getOrDefault(DEFAULT_RANGE_MB)
}

/** SharedPreferences persistence for [AudioFxSettings] (single source of truth for players). */
object AudioFxSettingsStore {
    private const val PREFS = "audio_fx_settings"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_PRESET = "preset"
    private const val KEY_CUSTOM_GAINS = "custom_gains"
    private const val KEY_CUSTOM_FREQS = "custom_freqs"
    private const val KEY_BASS = "bass"
    private const val KEY_VIRTUALIZER = "virtualizer"
    private const val KEY_LOUDNESS = "loudness_mb"
    private const val KEY_BALANCE = "balance"
    private const val KEY_REVERB = "reverb"
    private const val KEY_CHARACTER = "character"

    fun load(context: Context): AudioFxSettings {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return AudioFxSettings(
            enabled = prefs.getBoolean(KEY_ENABLED, true),
            presetName = prefs.getString(KEY_PRESET, AudioFxPresets.FLAT_NAME)
                ?: AudioFxPresets.FLAT_NAME,
            customBandGainsMb = parseInts(prefs.getString(KEY_CUSTOM_GAINS, "")),
            customBandFreqsHz = parseInts(prefs.getString(KEY_CUSTOM_FREQS, "")),
            bassStrength = prefs.getInt(KEY_BASS, 0).coerceIn(0, 1000),
            virtualizerStrength = prefs.getInt(KEY_VIRTUALIZER, 0).coerceIn(0, 1000),
            loudnessGainMb = prefs.getInt(KEY_LOUDNESS, 0).coerceIn(0, MAX_LOUDNESS_MB),
            balance = prefs.getFloat(KEY_BALANCE, 0f).coerceIn(-1f, 1f),
            reverbPreset = prefs.getInt(KEY_REVERB, PresetReverb.PRESET_NONE.toInt()),
            characterPreset = prefs.getString(KEY_CHARACTER, "").orEmpty()
        )
    }

    fun save(context: Context, settings: AudioFxSettings) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_ENABLED, settings.enabled)
            .putString(KEY_PRESET, settings.presetName)
            .putString(KEY_CUSTOM_GAINS, settings.customBandGainsMb.joinToString(","))
            .putString(KEY_CUSTOM_FREQS, settings.customBandFreqsHz.joinToString(","))
            .putInt(KEY_BASS, settings.bassStrength.coerceIn(0, 1000))
            .putInt(KEY_VIRTUALIZER, settings.virtualizerStrength.coerceIn(0, 1000))
            .putInt(KEY_LOUDNESS, settings.loudnessGainMb.coerceIn(0, MAX_LOUDNESS_MB))
            .putFloat(KEY_BALANCE, settings.balance.coerceIn(-1f, 1f))
            .putInt(KEY_REVERB, settings.reverbPreset)
            .putString(KEY_CHARACTER, settings.characterPreset)
            .apply()
    }

    /**
     * Loudness boost ceiling (+12 dB). The previous +20 dB ceiling pushed most
     * material into hard clipping, which sounded harsh and distorted; +12 dB
     * plus the limiter stage keeps the boost clean.
     */
    const val MAX_LOUDNESS_MB = 1200

    private fun parseInts(value: String?): List<Int> =
        value.orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }
}

/**
 * Applies [AudioFxSettings] to a [FallbackMediaPlayer] audio session using
 * Android AudioEffect APIs: multi-band Equalizer with presets and custom
 * curves, BassBoost, Virtualizer (3D surround), LoudnessEnhancer (volume
 * boost intended gain), PresetReverb, plus the software stereo-balance
 * processor inside the player sink. Everything is best-effort: devices
 * without a given effect simply skip it. Effects are (re)created whenever
 * the player's audio session id changes.
 */
@UnstableApi
class AudioFxEngine(context: Context) {
    private val appContext: Context = context.applicationContext

    private var sessionId: Int = 0
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var dynamicsProcessing: DynamicsProcessing? = null
    private var presetReverb: PresetReverb? = null

    @Synchronized
    fun applyFromPrefs(player: FallbackMediaPlayer) {
        val loaded = AudioFxSettingsStore.load(appContext)
        val effective = if (MusicPlayerSettingsStore.equalizer10Band(appContext)) {
            loaded
        } else {
            loaded.copy(enabled = false)
        }
        apply(player, effective)
    }

    @Synchronized
    fun apply(player: FallbackMediaPlayer, settings: AudioFxSettings) {
        val effective = AudioFxPresets.withCharacter(settings)
        player.setStereoBalance(if (effective.enabled) effective.balance else 0f)
        // Keep the mpv fallback engine in sync too: platform audio effects
        // cannot reach its output, so it receives the same EQ curve natively.
        runCatching { player.setAudioFxSettings(effective) }
        val currentSessionId = runCatching { player.audioSessionId() }
            .getOrDefault(C.AUDIO_SESSION_ID_UNSET)
        if (currentSessionId == C.AUDIO_SESSION_ID_UNSET || currentSessionId == 0) return
        if (currentSessionId != sessionId) {
            releaseLocked()
            sessionId = currentSessionId
            createLocked(currentSessionId)
        }
        applyLocked(effective)
    }

    @Synchronized
    fun release() {
        releaseLocked()
        sessionId = 0
    }

    private fun createLocked(audioSessionId: Int) {
        equalizer = runCatching { Equalizer(0, audioSessionId) }.getOrNull()
        bassBoost = runCatching { BassBoost(0, audioSessionId) }.getOrNull()
        virtualizer = runCatching { Virtualizer(0, audioSessionId) }.getOrNull()
        loudnessEnhancer = runCatching { LoudnessEnhancer(audioSessionId) }.getOrNull()
        // Limiter stage that keeps the loudness boost from clipping: it is only
        // enabled while the booster is on (see applyLocked). The platform
        // default EQ/multiband stages are disabled so the effect only limits.
        dynamicsProcessing = runCatching {
            val processing = DynamicsProcessing(audioSessionId)
            val channels = runCatching { processing.channelCount }.getOrDefault(0)
            for (channel in 0 until channels) {
                runCatching { processing.getPreEqByChannelIndex(channel)?.setEnabled(false) }
                runCatching { processing.getMbcByChannelIndex(channel)?.setEnabled(false) }
                runCatching { processing.getPostEqByChannelIndex(channel)?.setEnabled(false) }
            }
            runCatching {
                processing.setLimiterAllChannelsTo(
                    DynamicsProcessing.Limiter(
                        true, true, 0, 5f, 100f, 20f, -1f, 0f
                    )
                )
            }
            processing
        }.getOrNull()
        presetReverb = runCatching { PresetReverb(0, audioSessionId) }.getOrNull()
    }

    private fun applyLocked(settings: AudioFxSettings) {
        equalizer?.let { effect ->
            runCatching {
                val range = effect.bandLevelRange
                val minLevel = if (range.size >= 2) range[0].toInt() else AudioFxDeviceInfo.DEFAULT_RANGE_MB.first
                val maxLevel = if (range.size >= 2) range[1].toInt() else AudioFxDeviceInfo.DEFAULT_RANGE_MB.last
                val bands = effect.numberOfBands
                for (band in 0 until bands) {
                    val freqHz = effect.getCenterFreq(band.toShort()) / 1000
                    val gain = AudioFxPresets.gainMbFor(settings, freqHz)
                        .coerceIn(minLevel, maxLevel)
                    effect.setBandLevel(band.toShort(), gain.toShort())
                }
                effect.enabled = settings.enabled
            }
        }
        bassBoost?.let { effect ->
            runCatching {
                effect.setStrength(settings.bassStrength.coerceIn(0, 1000).toShort())
                effect.enabled = settings.enabled && settings.bassStrength > 0
            }
        }
        virtualizer?.let { effect ->
            runCatching {
                effect.setStrength(settings.virtualizerStrength.coerceIn(0, 1000).toShort())
                effect.enabled = settings.enabled && settings.virtualizerStrength > 0
            }
        }
        loudnessEnhancer?.let { effect ->
            runCatching {
                effect.setTargetGain(settings.loudnessGainMb.coerceIn(0, AudioFxSettingsStore.MAX_LOUDNESS_MB))
                effect.enabled = settings.enabled && settings.loudnessGainMb > 0
            }
        }
        dynamicsProcessing?.let { effect ->
            runCatching {
                effect.enabled = settings.enabled && settings.loudnessGainMb > 0
            }
        }
        presetReverb?.let { effect ->
            runCatching {
                effect.preset = settings.reverbPreset.toShort()
                effect.enabled = settings.enabled &&
                    settings.reverbPreset != PresetReverb.PRESET_NONE.toInt()
            }
        }
    }

    private fun releaseLocked() {
        equalizer?.let { runCatching { it.release() } }
        bassBoost?.let { runCatching { it.release() } }
        virtualizer?.let { runCatching { it.release() } }
        loudnessEnhancer?.let { runCatching { it.release() } }
        dynamicsProcessing?.let { runCatching { it.release() } }
        presetReverb?.let { runCatching { it.release() } }
        equalizer = null
        bassBoost = null
        virtualizer = null
        loudnessEnhancer = null
        dynamicsProcessing = null
        presetReverb = null
    }
}
