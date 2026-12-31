package dev.anilbeesetti.nextplayer.feature.player.service

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.PresetReverb
import android.media.audiofx.Virtualizer
import androidx.media3.common.C
import dev.anilbeesetti.nextplayer.core.model.AudioFxEffect
import dev.anilbeesetti.nextplayer.core.model.AudioFxState

/**
 * Owns the platform audio effects (equalizer, bass boost, virtualizer,
 * reverb, presence) bound to the ExoPlayer audio session. Effects are
 * created lazily once a valid audio session id is known and re-applied
 * whenever the user changes the music FX state. Every effect is optional:
 * devices that do not offer one simply skip it.
 */
class MusicAudioEffectsController {

    private var equalizer: Equalizer? = null
    private var bassBoostFx: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var presetReverb: PresetReverb? = null

    var state: AudioFxState = AudioFxState()
        private set

    fun attach(audioSessionId: Int) {
        releaseEffects()
        if (audioSessionId == C.AUDIO_SESSION_ID_UNSET) return
        equalizer = runCatching { Equalizer(0, audioSessionId) }.getOrNull()
        bassBoostFx = runCatching { BassBoost(0, audioSessionId) }.getOrNull()
        virtualizer = runCatching { Virtualizer(0, audioSessionId) }.getOrNull()
        presetReverb = runCatching { PresetReverb(0, audioSessionId) }.getOrNull()
        apply(state)
    }

    fun update(newState: AudioFxState) {
        state = newState
        apply(newState)
    }

    fun release() {
        releaseEffects()
    }

    private fun releaseEffects() {
        listOf(equalizer, bassBoostFx, virtualizer, presetReverb)
            .forEach { effect -> runCatching { effect?.release() } }
        equalizer = null
        bassBoostFx = null
        virtualizer = null
        presetReverb = null
    }

    private data class ResolvedFx(
        val bandsDb: List<Float>,
        val bassBoost: Int,
        val virtualizerStrength: Int,
        val reverbEnabled: Boolean,
    )

    private fun resolve(fxState: AudioFxState): ResolvedFx = when (fxState.effect) {
        AudioFxEffect.NONE -> ResolvedFx(
            bandsDb = if (fxState.eqEnabled) {
                fxState.eqBandsDb
            } else {
                List(AudioFxState.EQ_BAND_COUNT) { 0f }
            },
            bassBoost = if (fxState.eqEnabled) fxState.bassBoost else 0,
            virtualizerStrength = 0,
            reverbEnabled = false,
        )

        AudioFxEffect.TUBE -> ResolvedFx(
            bandsDb = listOf(5f, 4f, 3f, 1f, 0f, -1f, -2f, -3f, -4f, -5f),
            bassBoost = 45,
            virtualizerStrength = 0,
            reverbEnabled = false,
        )

        AudioFxEffect.ROTATE_3D -> ResolvedFx(
            bandsDb = if (fxState.eqEnabled) {
                fxState.eqBandsDb
            } else {
                List(AudioFxState.EQ_BAND_COUNT) { 0f }
            },
            bassBoost = if (fxState.eqEnabled) fxState.bassBoost else 0,
            virtualizerStrength = 850,
            reverbEnabled = false,
        )

        AudioFxEffect.BASS_TONE -> ResolvedFx(
            bandsDb = listOf(7f, 6f, 4f, 1f, 0f, 0f, 0f, 0f, -1f, -2f),
            bassBoost = 85,
            virtualizerStrength = 0,
            reverbEnabled = false,
        )

        AudioFxEffect.SURROUND -> ResolvedFx(
            bandsDb = List(AudioFxState.EQ_BAND_COUNT) { 0f },
            bassBoost = 20,
            virtualizerStrength = 550,
            reverbEnabled = true,
        )

        AudioFxEffect.MAGIC -> ResolvedFx(
            bandsDb = listOf(3f, 2f, 0f, -1f, 0f, -1f, 0f, 2f, 3f, 4f),
            bassBoost = 30,
            virtualizerStrength = 350,
            reverbEnabled = false,
        )

        AudioFxEffect.LIVE_TREBLE -> ResolvedFx(
            bandsDb = listOf(-2f, -1f, 0f, 0f, 1f, 2f, 3f, 4f, 6f, 7f),
            bassBoost = 10,
            virtualizerStrength = 0,
            reverbEnabled = false,
        )
    }

    private fun apply(fxState: AudioFxState) {
        val resolved = resolve(fxState)
        val preampDb = if (fxState.eqEnabled) fxState.eqPreampDb else 0f
        val trebleDb = if (fxState.eqEnabled) fxState.trebleBoost / 100f * 12f else 0f
        val eqActive = fxState.eqEnabled || fxState.effect != AudioFxEffect.NONE

        equalizer?.let { eq ->
            runCatching {
                eq.enabled = eqActive
                if (eqActive) {
                    val deviceBands = eq.numberOfBands.toInt()
                    val levelRange = eq.bandLevelRange
                    val minLevel = if (levelRange.size > 0) levelRange[0].toInt() else -1500
                    val maxLevel = if (levelRange.size > 1) levelRange[1].toInt() else 1500
                    for (band in 0 until deviceBands) {
                        val userBand = if (deviceBands <= 1) {
                            0
                        } else {
                            (band * resolved.bandsDb.lastIndex / (deviceBands - 1))
                                .coerceIn(0, resolved.bandsDb.lastIndex)
                        }
                        val isTrebleBand =
                            userBand >= resolved.bandsDb.lastIndex - 1
                        val db = resolved.bandsDb.getOrElse(userBand) { 0f } +
                            preampDb +
                            if (isTrebleBand) trebleDb else 0f
                        val levelMb = (db * 100).toInt().coerceIn(minLevel, maxLevel)
                        eq.setBandLevel(band.toShort(), levelMb.toShort())
                    }
                }
            }
        }

        bassBoostFx?.let { bass ->
            runCatching {
                bass.enabled = resolved.bassBoost > 0
                if (resolved.bassBoost > 0) {
                    bass.setStrength((resolved.bassBoost * 10).coerceIn(0, 1000).toShort())
                }
            }
        }

        virtualizer?.let { virt ->
            runCatching {
                val strength = resolved.virtualizerStrength
                virt.enabled = strength > 0
                if (strength > 0) {
                    virt.setStrength(strength.coerceIn(0, 1000).toShort())
                }
            }
        }

        presetReverb?.let { reverb ->
            runCatching {
                reverb.enabled = resolved.reverbEnabled
                if (resolved.reverbEnabled) {
                    reverb.preset = 5.toShort() // PresetReverb.PRESET_LARGE_HALL
                }
            }
        }

    }
}
