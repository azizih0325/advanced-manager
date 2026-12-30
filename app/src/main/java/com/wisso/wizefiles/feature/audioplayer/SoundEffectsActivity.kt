// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.audioplayer
import androidx.core.view.updatePadding
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.ViewCompat

import android.graphics.Color
import android.media.audiofx.PresetReverb
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.view.isVisible
import com.wisso.wizefiles.R
import com.wisso.wizefiles.core.app.BaseThemedActivity
import com.wisso.wizefiles.databinding.ActivitySoundEffectBinding
import com.wisso.wizefiles.feature.playback.AudioFxSettings
import com.wisso.wizefiles.feature.playback.AudioFxSettingsStore
import com.wisso.wizefiles.feature.playback.WaveformDecorView

/**
 * Sound Effect page matching the reference gallery: master card with the
 * active effect, enable switch, volume slider and boost toggle, plus the
 * list of audio effect presets. Each preset writes the shared
 * [AudioFxSettingsStore] values and re-applies them through the playback
 * controller, so the FX dialog and this page stay in sync.
 */
class SoundEffectsActivity : BaseThemedActivity() {
    private lateinit var binding: ActivitySoundEffectBinding
    private lateinit var controller: AudioPlaybackController
    private var updatingSwitch = false

    private data class EffectPreset(
        val id: String,
        val nameRes: Int,
        val iconRes: Int,
        val transform: (AudioFxSettings) -> AudioFxSettings
    )

    private val presets: List<EffectPreset> = listOf(
        EffectPreset(
            id = "electronic_tube",
            nameRes = R.string.sound_effect_electronic_tube,
            iconRes = R.drawable.ic_music_fx_headphones_24dp
        ) { settings ->
            settings.copy(
                enabled = true,
                bassStrength = 750,
                virtualizerStrength = 0,
                loudnessGainMb = 300,
                reverbPreset = PresetReverb.PRESET_NONE.toInt()
            )
        },
        EffectPreset(
            id = "3d_rotate",
            nameRes = R.string.sound_effect_3d_rotate,
            iconRes = R.drawable.ic_music_fx_3d_24dp
        ) { settings ->
            settings.copy(
                enabled = true,
                bassStrength = 200,
                virtualizerStrength = 900,
                loudnessGainMb = 200,
                reverbPreset = PresetReverb.PRESET_SMALLROOM.toInt()
            )
        },
        EffectPreset(
            id = "tone_low",
            nameRes = R.string.sound_effect_tone_low,
            iconRes = R.drawable.ic_music_fx_speaker_low_24dp
        ) { settings ->
            settings.copy(
                enabled = true,
                bassStrength = 1000,
                virtualizerStrength = 0,
                loudnessGainMb = 150,
                reverbPreset = PresetReverb.PRESET_NONE.toInt()
            )
        },
        EffectPreset(
            id = "surround",
            nameRes = R.string.sound_effect_surround,
            iconRes = R.drawable.ic_music_fx_surround_24dp
        ) { settings ->
            settings.copy(
                enabled = true,
                bassStrength = 300,
                virtualizerStrength = 1000,
                loudnessGainMb = 300,
                reverbPreset = PresetReverb.PRESET_MEDIUMHALL.toInt()
            )
        },
        EffectPreset(
            id = "magic",
            nameRes = R.string.sound_effect_magic,
            iconRes = R.drawable.ic_music_fx_magic_24dp
        ) { settings ->
            settings.copy(
                enabled = true,
                bassStrength = 400,
                virtualizerStrength = 400,
                loudnessGainMb = 500,
                reverbPreset = PresetReverb.PRESET_PLATE.toInt()
            )
        },
        EffectPreset(
            id = "live_treble",
            nameRes = R.string.sound_effect_live_treble,
            iconRes = R.drawable.ic_music_settings_mic_24dp
        ) { settings ->
            settings.copy(
                enabled = true,
                bassStrength = 100,
                virtualizerStrength = 0,
                loudnessGainMb = 400,
                reverbPreset = PresetReverb.PRESET_NONE.toInt()
            )
        }
    )

    private val rowViews = mutableMapOf<String, LinearLayout>()
    private val pillViews = mutableMapOf<String, TextView>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySoundEffectBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBarInsets()

        binding.waveformContainer.addView(
            WaveformDecorView(this),
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                dp(92)
            ).apply {
                gravity = Gravity.CENTER
                marginStart = dp(44)
                marginEnd = dp(44)
            }
        )

        binding.backButton.setOnClickListener { finish() }
        binding.effectSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (!updatingSwitch) setEffectsEnabled(isChecked)
        }
        binding.boostButton.setOnClickListener { toggleBoost() }
        binding.volumeSlider.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    seekBar: SeekBar?,
                    progress: Int,
                    fromUser: Boolean
                ) {
                    if (fromUser && ::controller.isInitialized) {
                        controller.setVolumeRatio(progress / 100f)
                    }
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            }
        )

        buildRows()
        refreshMaster()
        refreshRows()

        controller = AudioPlaybackController(this)
        controller.connect({ refreshVolumeSlider() }, {})
    }

    override fun onResume() {
        super.onResume()
        refreshMaster()
        refreshRows()
        refreshVolumeSlider()
    }

    override fun onDestroy() {
        if (::controller.isInitialized) controller.release()
        super.onDestroy()
    }

    private fun buildRows() {
        presets.forEach { preset ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.fx_row_bg)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                isClickable = true
                setOnClickListener { applyPreset(preset) }
            }
            val iconCircle = FrameLayout(this).apply {
                setBackgroundResource(R.drawable.fx_icon_circle)
            }
            val icon = ImageView(this).apply {
                setImageResource(preset.iconRes)
                setColorFilter(Color.WHITE)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
            }
            iconCircle.addView(
                icon,
                FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER)
            )
            row.addView(
                iconCircle,
                LinearLayout.LayoutParams(dp(52), dp(52))
            )
            val name = TextView(this).apply {
                text = getString(preset.nameRes)
                textSize = 16f
                setTextColor(Color.WHITE)
            }
            row.addView(
                name,
                LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                ).apply { marginStart = dp(14) }
            )
            val pill = TextView(this).apply {
                text = getString(R.string.sound_effects_use)
                textSize = 13f
                setTextColor(Color.parseColor("#E8A81C"))
                gravity = Gravity.CENTER
                minWidth = dp(64)
                setPadding(dp(16), dp(7), dp(16), dp(7))
                setBackgroundResource(R.drawable.fx_use_pill)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            }
            row.addView(pill)
            rowViews[preset.id] = row
            pillViews[preset.id] = pill
            binding.rowsContainer.addView(
                row,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            )
        }
    }

    private fun applyPreset(preset: EffectPreset) {
        val current = AudioFxSettingsStore.load(this)
        AudioFxSettingsStore.save(this, preset.transform(current))
        MusicPlayerSettingsStore.setSoundEffectName(this, preset.id)
        if (::controller.isInitialized) controller.applyAudioFx()
        refreshMaster()
        refreshRows()
    }

    private fun setEffectsEnabled(enabled: Boolean) {
        val current = AudioFxSettingsStore.load(this)
        AudioFxSettingsStore.save(this, current.copy(enabled = enabled))
        if (::controller.isInitialized) controller.applyAudioFx()
        refreshMaster()
    }

    private fun toggleBoost() {
        val current = AudioFxSettingsStore.load(this)
        val boostOn = current.loudnessGainMb >= 500
        AudioFxSettingsStore.save(
            this,
            current.copy(loudnessGainMb = if (boostOn) 0 else 700)
        )
        if (::controller.isInitialized) controller.applyAudioFx()
        refreshMaster()
    }

    private fun refreshMaster() {
        val settings = AudioFxSettingsStore.load(this)
        updatingSwitch = true
        binding.effectSwitch.isChecked = settings.enabled
        updatingSwitch = false
        binding.statusText.text = getString(
            if (settings.enabled) {
                R.string.sound_effects_in_use
            } else {
                R.string.sound_effects_not_used
            }
        )
        val activeId = MusicPlayerSettingsStore.soundEffectName(this)
        val activePreset = presets.firstOrNull { preset -> preset.id == activeId }
        binding.effectNameText.text = activePreset?.let { preset ->
            getString(preset.nameRes)
        } ?: getString(R.string.sound_effects_none)
        val boostOn = settings.loudnessGainMb >= 500
        binding.boostButton.setBackgroundResource(
            if (boostOn) R.drawable.fx_use_pill_active else R.drawable.fx_use_pill
        )
        binding.boostButton.setTextColor(
            Color.parseColor(if (boostOn) "#14181D" else "#E8A81C")
        )
    }

    private fun refreshRows() {
        val activeId = MusicPlayerSettingsStore.soundEffectName(this)
        val settings = AudioFxSettingsStore.load(this)
        presets.forEach { preset ->
            val active = preset.id == activeId && settings.enabled
            rowViews[preset.id]?.setBackgroundResource(
                if (active) R.drawable.fx_row_active_bg else R.drawable.fx_row_bg
            )
            pillViews[preset.id]?.let { pill ->
                pill.setBackgroundResource(
                    if (active) {
                        R.drawable.fx_use_pill_active
                    } else {
                        R.drawable.fx_use_pill
                    }
                )
                pill.setTextColor(
                    Color.parseColor(if (active) "#14181D" else "#E8A81C")
                )
            }
        }
    }

    private fun refreshVolumeSlider() {
        if (!::controller.isInitialized) return
        val progress = Math.round(controller.volumeRatio() * 100f)
            .coerceIn(0, 100)
        if (binding.volumeSlider.progress != progress) {
            binding.volumeSlider.progress = progress
        }
    }

    private fun applySystemBarInsets() {
        val root = binding.root
        val initialLeft = root.paddingLeft
        val initialTop = root.paddingTop
        val initialRight = root.paddingRight
        val initialBottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.updatePadding(
                left = initialLeft + bars.left,
                top = initialTop + bars.top,
                right = initialRight + bars.right,
                bottom = initialBottom + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
