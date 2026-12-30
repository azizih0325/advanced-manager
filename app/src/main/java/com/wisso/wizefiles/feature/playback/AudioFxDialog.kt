// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.playback

import android.app.AlertDialog
import android.content.Context
import android.media.audiofx.PresetReverb
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.fragment.app.FragmentActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.wisso.wizefiles.R
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Capability upgrade (additive): professional audio-effects panel shared by
 * the music player and the video player. Every change is persisted through
 * [AudioFxSettingsStore] and reported via [onSettingsChanged] so the owning
 * player applies it to its live audio session immediately.
 */
object AudioFxDialog {

    fun show(activity: FragmentActivity, onSettingsChanged: () -> Unit) {
        val context = activity
        var settings = AudioFxSettingsStore.load(context)
        val frequencies = AudioFxDeviceInfo.bandFrequenciesHz()
        val range = AudioFxDeviceInfo.bandLevelRangeMb()
        var bandGainsMb = frequencies
            .map { frequency -> AudioFxPresets.gainMbFor(settings, frequency).coerceIn(range) }
            .toMutableList()

        fun persist(newSettings: AudioFxSettings) {
            settings = newSettings
            AudioFxSettingsStore.save(context, settings)
            onSettingsChanged()
        }

        fun persistCustomBands() {
            persist(
                settings.copy(
                    presetName = AudioFxPresets.CUSTOM_NAME,
                    customBandGainsMb = bandGainsMb.toList(),
                    customBandFreqsHz = frequencies
                )
            )
        }

        lateinit var dialog: AlertDialog
        lateinit var presetButton: MaterialButton
        lateinit var reverbButton: MaterialButton

        val reverbOptions = listOf(
            R.string.audio_fx_reverb_none to PresetReverb.PRESET_NONE.toInt(),
            R.string.audio_fx_reverb_small_room to PresetReverb.PRESET_SMALLROOM.toInt(),
            R.string.audio_fx_reverb_medium_room to PresetReverb.PRESET_MEDIUMROOM.toInt(),
            R.string.audio_fx_reverb_large_hall to PresetReverb.PRESET_LARGEROOM.toInt(),
            R.string.audio_fx_reverb_plate to PresetReverb.PRESET_PLATE.toInt(),
            R.string.audio_fx_reverb_concert to PresetReverb.PRESET_CONCERT.toInt(),
            R.string.audio_fx_reverb_cave to PresetReverb.PRESET_CAVE.toInt()
        )

        fun reverbName(preset: Int): String {
            val labelRes = reverbOptions.firstOrNull { it.second == preset }?.first
                ?: R.string.audio_fx_reverb_none
            return context.getString(labelRes)
        }

        fun refreshPresetLabel() {
            presetButton.text = context.getString(R.string.audio_fx_preset_value, settings.presetName)
        }

        fun refreshReverbLabel() {
            reverbButton.text = context.getString(
                R.string.audio_fx_reverb_value,
                reverbName(settings.reverbPreset)
            )
        }

        fun formatFreq(freqHz: Int): String =
            if (freqHz < 1000) {
                "$freqHz Hz"
            } else {
                String.format(Locale.getDefault(), "%.1f kHz", freqHz / 1000f)
            }

        fun balanceLabel(value: Int): String = when {
            value < 0 -> context.getString(R.string.audio_fx_balance_left, -value * 2)
            value > 0 -> context.getString(R.string.audio_fx_balance_right, value * 2)
            else -> context.getString(R.string.audio_fx_balance_center)
        }

        fun heading(text: String): TextView = TextView(context).apply {
            this.text = text
            textSize = 15f
            setPadding(0, dp(context, 16), 0, dp(context, 4))
        }

        fun addSliderRow(
            parent: LinearLayout,
            label: String,
            minValue: Int,
            maxValue: Int,
            initialValue: Int,
            formatter: (Int) -> String,
            onStop: (Int) -> Unit
        ) {
            val container = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(context, 4), 0, dp(context, 4))
            }
            val labelView = TextView(context).apply {
                text = "$label  ${formatter(initialValue)}"
                textSize = 13f
            }
            val seekBar = SeekBar(context).apply {
                setMin(minValue)
                max = maxValue
                progress = initialValue
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                        labelView.text = "$label  ${formatter(progress)}"
                    }

                    override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

                    override fun onStopTrackingTouch(seekBar: SeekBar) {
                        onStop(seekBar.progress)
                    }
                })
            }
            container.addView(labelView)
            container.addView(seekBar)
            parent.addView(container)
        }

        val bandsContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        fun rebuildBandSliders() {
            bandsContainer.removeAllViews()
            if (frequencies.isEmpty() || bandGainsMb.size != frequencies.size) {
                bandsContainer.addView(TextView(context).apply {
                    text = context.getString(R.string.audio_fx_unavailable)
                    textSize = 13f
                })
                return
            }
            frequencies.forEachIndexed { index, freqHz ->
                addSliderRow(
                    parent = bandsContainer,
                    label = formatFreq(freqHz),
                    minValue = range.first,
                    maxValue = range.last,
                    initialValue = bandGainsMb[index],
                    formatter = { gainMb -> "${gainMb / 100f} dB" },
                    onStop = { value ->
                        if (index in bandGainsMb.indices) {
                            bandGainsMb[index] = value
                        }
                        persistCustomBands()
                    }
                )
            }
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 20), dp(context, 8), dp(context, 20), dp(context, 12))
        }
        val scrollView = ScrollView(context).apply { addView(root) }

        root.addView(SwitchCompat(context).apply {
            text = context.getString(R.string.audio_fx_enable)
            textSize = 15f
            isChecked = settings.enabled
            setOnCheckedChangeListener { _, checked ->
                persist(settings.copy(enabled = checked))
            }
        })

        presetButton = MaterialButton(context).apply {
            setOnClickListener {
                val names = AudioFxPresets.presets.map { it.name }
                val checkedIndex = names.indexOf(settings.presetName).coerceAtLeast(0)
                MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.audio_fx_preset)
                    .setSingleChoiceItems(names.toTypedArray(), checkedIndex) { choiceDialog, which ->
                        val preset = AudioFxPresets.presets[which]
                        bandGainsMb = frequencies
                            .map { frequency ->
                                AudioFxPresets.gainMbAt(preset, frequency).coerceIn(range)
                            }
                            .toMutableList()
                        persist(settings.copy(presetName = preset.name))
                        refreshPresetLabel()
                        rebuildBandSliders()
                        choiceDialog.dismiss()
                    }
                    .show()
            }
        }
        refreshPresetLabel()
        root.addView(presetButton)

        root.addView(heading(context.getString(R.string.audio_fx_bands)))
        rebuildBandSliders()
        root.addView(bandsContainer)

        addSliderRow(
            parent = root,
            label = context.getString(R.string.audio_fx_bass),
            minValue = 0,
            maxValue = 100,
            initialValue = settings.bassStrength / 10,
            formatter = { value -> "$value%" },
            onStop = { value -> persist(settings.copy(bassStrength = value * 10)) }
        )
        addSliderRow(
            parent = root,
            label = context.getString(R.string.audio_fx_virtualizer),
            minValue = 0,
            maxValue = 100,
            initialValue = settings.virtualizerStrength / 10,
            formatter = { value -> "$value%" },
            onStop = { value -> persist(settings.copy(virtualizerStrength = value * 10)) }
        )
        addSliderRow(
            parent = root,
            label = context.getString(R.string.audio_fx_loudness),
            minValue = 0,
            maxValue = 100,
            initialValue = settings.loudnessGainMb / 20,
            formatter = { value -> "$value%" },
            onStop = { value ->
                persist(settings.copy(loudnessGainMb = value * 20))
            }
        )
        addSliderRow(
            parent = root,
            label = context.getString(R.string.audio_fx_balance),
            minValue = -50,
            maxValue = 50,
            initialValue = (settings.balance * 50f).roundToInt(),
            formatter = { value -> balanceLabel(value) },
            onStop = { value -> persist(settings.copy(balance = value / 50f)) }
        )

        reverbButton = MaterialButton(context).apply {
            setOnClickListener {
                val labels = reverbOptions.map { context.getString(it.first) }
                val checkedIndex = reverbOptions.indexOfFirst { it.second == settings.reverbPreset }
                    .coerceAtLeast(0)
                MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.audio_fx_reverb)
                    .setSingleChoiceItems(labels.toTypedArray(), checkedIndex) { choiceDialog, which ->
                        persist(settings.copy(reverbPreset = reverbOptions[which].second))
                        refreshReverbLabel()
                        choiceDialog.dismiss()
                    }
                    .show()
            }
        }
        refreshReverbLabel()
        root.addView(reverbButton)

        root.addView(MaterialButton(context).apply {
            text = context.getString(R.string.audio_fx_reset)
            setOnClickListener {
                persist(AudioFxSettings())
                if (::dialog.isInitialized) dialog.dismiss()
                show(activity, onSettingsChanged)
            }
        })

        root.addView(TextView(context).apply {
            text = context.getString(R.string.audio_fx_note)
            textSize = 12f
            setPadding(0, dp(context, 12), 0, 0)
        })

        dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.audio_fx_title)
            .setView(scrollView)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}
