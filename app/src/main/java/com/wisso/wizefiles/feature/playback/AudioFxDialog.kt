// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.playback

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.audiofx.PresetReverb
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.wisso.wizefiles.R
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Full-screen audio-effects page with VOL / EQ tabs, shared by the music
 * player and the video player. Every change is persisted through
 * [AudioFxSettingsStore] and reported via [onSettingsChanged] so the owning
 * player applies it to its live audio session immediately. When volume
 * callbacks are supplied, the VOL tab also drives the real playback volume.
 */
object AudioFxDialog {

    const val TAB_EQ = 0
    const val TAB_EFFECTS = 1
    const val TAB_PITCH = 2

    fun show(
        activity: FragmentActivity,
        getVolume: (() -> Float)? = null,
        setVolume: ((Float) -> Unit)? = null,
        initialTab: Int = TAB_EQ,
        getPlaybackSpeed: (() -> Float)? = null,
        getPlaybackPitch: (() -> Float)? = null,
        setPlaybackSpeedPitch: ((Float, Float) -> Unit)? = null,
        onSettingsChanged: () -> Unit
    ) {
        lateinit var dialog: Dialog
        val root = createRootView(
            activity = activity,
            getVolume = getVolume,
            setVolume = setVolume,
            initialTab = initialTab,
            getPlaybackSpeed = getPlaybackSpeed,
            getPlaybackPitch = getPlaybackPitch,
            setPlaybackSpeedPitch = setPlaybackSpeedPitch,
            onSettingsChanged = onSettingsChanged,
            onClose = {
                if (runCatching { dialog }.isSuccess) dialog.dismiss()
            },
            onReset = {
                if (runCatching { dialog }.isSuccess) dialog.dismiss()
                show(
                    activity,
                    getVolume,
                    setVolume,
                    initialTab,
                    getPlaybackSpeed,
                    getPlaybackPitch,
                    setPlaybackSpeedPitch,
                    onSettingsChanged
                )
            }
        )
        dialog = Dialog(activity).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(root)
            setCanceledOnTouchOutside(true)
            window?.apply {
                setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setBackgroundDrawable(ColorDrawable(0xFF26313B.toInt()))
            }
            show()
        }
    }

    /**
     * Builds the tabbed EQ / Effects / Pitch panel without showing it, so the
     * music player can embed it directly in its page. [onClose] is invoked by
     * the header back button and [onReset] after the header reset button
     * restores the default settings (the caller rebuilds the panel).
     */
    fun createRootView(
        activity: FragmentActivity,
        getVolume: (() -> Float)? = null,
        setVolume: ((Float) -> Unit)? = null,
        initialTab: Int = TAB_EQ,
        getPlaybackSpeed: (() -> Float)? = null,
        getPlaybackPitch: (() -> Float)? = null,
        setPlaybackSpeedPitch: ((Float, Float) -> Unit)? = null,
        onSettingsChanged: () -> Unit,
        onClose: () -> Unit,
        onReset: () -> Unit
    ): View {
        val hasPitchControls = getPlaybackSpeed != null &&
            getPlaybackPitch != null && setPlaybackSpeedPitch != null
        val context = activity
        var settings = AudioFxSettingsStore.load(context)
        val frequencies = AudioFxDeviceInfo.bandFrequenciesHz()
        val range = AudioFxDeviceInfo.bandLevelRangeMb()
        var bandGainsMb = frequencies
            .map { frequency -> AudioFxPresets.gainMbFor(settings, frequency).coerceIn(range) }
            .toMutableList()

        val pageBackground = 0xFF26313B.toInt()
        val barBackground = 0xFF1B2530.toInt()
        val buttonBackground = 0xFF1C2531.toInt()
        val buttonStroke = 0xFF3A4A5C.toInt()
        val accentBlue = 0xFF35A5E8.toInt()
        val textWhite = 0xFFF2F6FA.toInt()
        val textDim = 0xFFAFC6DA.toInt()
        val textFaint = 0xFF7E93A8.toInt()
        val switchOffTrack = 0xFF54657A.toInt()

        fun dp(value: Int): Int =
            (value * context.resources.displayMetrics.density).toInt()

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

        fun formatGain(mb: Int): String = when {
            mb % 100 == 0 -> {
                val db = mb / 100
                if (db > 0) "+$db" else "$db"
            }

            else -> String.format(Locale.US, "%+.1f", mb / 100f)
        }

        fun formatFreqShort(freqHz: Int): String {
            if (freqHz < 1000) return freqHz.toString()
            val kilo = freqHz / 1000f
            return if (kilo == kilo.toInt().toFloat()) {
                "${kilo.toInt()}k"
            } else {
                String.format(Locale.US, "%.1fk", kilo)
            }
        }

        fun roundedBackground(fill: Int, stroke: Int?, radiusDp: Int = 10): GradientDrawable =
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(radiusDp).toFloat()
                setColor(fill)
                if (stroke != null) setStroke(dp(1), stroke)
            }

        fun makeLabel(
            textRes: Int,
            sizeSp: Float,
            color: Int,
            bold: Boolean = false
        ): TextView = TextView(context).apply {
            text = context.getString(textRes)
            textSize = sizeSp
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

        fun makeSwitch(checked: Boolean, onChange: (Boolean) -> Unit): SwitchCompat =
            SwitchCompat(context).apply {
                isChecked = checked
                thumbTintList = ColorStateList.valueOf(textWhite)
                trackTintList = ColorStateList(
                    arrayOf(
                        intArrayOf(android.R.attr.state_checked),
                        intArrayOf()
                    ),
                    intArrayOf(accentBlue, switchOffTrack)
                )
                setOnCheckedChangeListener { _, value -> onChange(value) }
            }

        fun makeSeekBar(
            minValue: Int,
            maxValue: Int,
            initialValue: Int,
            onLive: (Int) -> Unit,
            onSettled: (Int) -> Unit
        ): SeekBar = SeekBar(context).apply {
            min = minValue
            max = maxValue
            progress = initialValue.coerceIn(minValue, maxValue)
            progressDrawable = AppCompatResources.getDrawable(
                context,
                R.drawable.fx_seek_progress
            )
            thumb = AppCompatResources.getDrawable(context, R.drawable.fx_seek_thumb)
            splitTrack = false
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    seekBar: SeekBar,
                    progress: Int,
                    fromUser: Boolean
                ) {
                    if (fromUser) onLive(progress)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar) {
                    onSettled(seekBar.progress)
                }
            })
        }

        fun iconButton(drawableRes: Int, descriptionRes: Int, tint: Int): ImageButton =
            ImageButton(context).apply {
                setImageResource(drawableRes)
                setColorFilter(tint)
                background = null
                contentDescription = context.getString(descriptionRes)
            }

        // -------------------------------------------------------------- header

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pageBackground)
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(dp(14), dp(10), dp(14), dp(4))
        }

        val barsButton = iconButton(
            R.drawable.ic_audio_equalizer_24dp,
            R.string.audio_fx_reset,
            textDim
        ).apply {
            setOnClickListener {
                persist(AudioFxSettings())
                onReset()
            }
        }
        header.addView(barsButton, LinearLayout.LayoutParams(dp(26), dp(26)))

        fun makeTab(labelRes: Int): Pair<LinearLayout, TextView> {
            val column = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
            }
            val label = makeLabel(labelRes, 17f, textDim, bold = true).apply {
                gravity = Gravity.CENTER
            }
            column.addView(label)
            val underline = View(context).apply {
                setBackgroundColor(0)
            }
            column.addView(
                underline,
                LinearLayout.LayoutParams(dp(56), dp(3)).apply { topMargin = dp(3) }
            )
            column.setTag(underline)
            return column to label
        }

        val (eqTab, eqTabLabel) = makeTab(R.string.audio_fx2_tab_eq)
        val (volTab, volTabLabel) = makeTab(R.string.audio_fx2_tab_effects)
        val pitchTabPair = if (hasPitchControls) {
            makeTab(R.string.audio_fx2_tab_pitch)
        } else {
            null
        }
        val pitchTab = pitchTabPair?.first
        val pitchTabLabel = pitchTabPair?.second
        val tabWidthDp = if (hasPitchControls) 84 else 92
        val tabsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(eqTab, LinearLayout.LayoutParams(dp(tabWidthDp), LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(volTab, LinearLayout.LayoutParams(dp(tabWidthDp), LinearLayout.LayoutParams.WRAP_CONTENT))
            pitchTab?.let { tab ->
                addView(tab, LinearLayout.LayoutParams(dp(tabWidthDp), LinearLayout.LayoutParams.WRAP_CONTENT))
            }
        }
        header.addView(
            tabsRow,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )

        val backButton = iconButton(
            R.drawable.ic_player_arrow_24dp,
            R.string.audio_player_back,
            textWhite
        ).apply {
            setOnClickListener { onClose() }
        }
        header.addView(backButton, LinearLayout.LayoutParams(dp(40), dp(40)))
        root.addView(header)

        val pagesHolder = FrameLayout(context)
        root.addView(
            pagesHolder,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        // ------------------------------------------------------------ VOL page

        val volContent = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(24))
        }

        if (getVolume != null && setVolume != null) {
            val volumeLabel = makeLabel(R.string.audio_fx2_volume, 13f, textDim).apply {
                gravity = Gravity.START
                setTypeface(typeface, Typeface.BOLD)
            }
            volContent.addView(
                volumeLabel,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6) }
            )
            val initialVolume = (getVolume() * 1000f).roundToInt().coerceIn(0, 1000)
            volContent.addView(
                makeSeekBar(0, 1000, initialVolume, onLive = { setVolume(it / 1000f) }, onSettled = {}),
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(2) }
            )
        }

        val characterLabel = makeLabel(R.string.audio_fx2_character, 16f, textWhite)
        volContent.addView(
            characterLabel,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(18); bottomMargin = dp(10) }
        )
        val characterButtons = mutableListOf<Pair<TextView, String>>()
        fun refreshCharacterButtons() {
            characterButtons.forEach { (button, name) ->
                val selected = settings.characterPreset == name
                button.background = roundedBackground(
                    buttonBackground,
                    if (selected) accentBlue else buttonStroke
                )
                button.setTextColor(if (selected) accentBlue else textDim)
            }
        }
        AudioFxPresets.characterPresets.chunked(2).forEach { rowPresets ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            rowPresets.forEach { preset ->
                val button = makeLabel(preset.labelRes, 14f, textDim).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(4), dp(12), dp(4), dp(12))
                    isClickable = true
                    setOnClickListener {
                        val next = if (settings.characterPreset == preset.name) "" else preset.name
                        persist(settings.copy(characterPreset = next))
                        refreshCharacterButtons()
                    }
                }
                characterButtons += button to preset.name
                row.addView(
                    button,
                    LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        1f
                    ).apply { marginStart = dp(5); marginEnd = dp(5); bottomMargin = dp(10) }
                )
            }
            volContent.addView(row)
        }
        refreshCharacterButtons()

        var boosterOn = settings.loudnessGainMb > 0
        val boosterRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        boosterRow.addView(
            makeLabel(R.string.audio_fx2_booster, 16f, textWhite),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        val boosterSlider = makeSeekBar(
            minValue = 0,
            maxValue = 100,
            initialValue = (settings.loudnessGainMb / 12).coerceIn(0, 100),
            onLive = {},
            onSettled = { value ->
                if (boosterOn) persist(settings.copy(loudnessGainMb = value * 12, characterPreset = ""))
            }
        ).apply {
            isEnabled = boosterOn
            alpha = if (boosterOn) 1f else 0.45f
        }
        val boosterSwitch = makeSwitch(boosterOn) { checked ->
            boosterOn = checked
            boosterSlider.isEnabled = checked
            boosterSlider.alpha = if (checked) 1f else 0.45f
            val sliderGainMb = boosterSlider.progress * 12
            persist(
                settings.copy(
                    loudnessGainMb = if (checked) maxOf(sliderGainMb, 12) else 0, characterPreset = ""
                )
            )
        }
        boosterRow.addView(boosterSwitch)
        volContent.addView(
            boosterRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(18) }
        )
        volContent.addView(
            boosterSlider,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val reverbLabel = makeLabel(R.string.audio_fx2_reverb, 16f, textWhite)
        volContent.addView(
            reverbLabel,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(20); bottomMargin = dp(10) }
        )

        val reverbButtons = mutableListOf<Pair<TextView, Int>>()
        fun refreshReverbButtons() {
            reverbButtons.forEach { (button, preset) ->
                val selected = settings.reverbPreset == preset
                button.background = roundedBackground(
                    buttonBackground,
                    if (selected) accentBlue else buttonStroke
                )
                button.setTextColor(if (selected) accentBlue else textDim)
            }
        }

        val reverbOptions = listOf(
            R.string.audio_fx2_reverb_small_room to PresetReverb.PRESET_SMALLROOM.toInt(),
            R.string.audio_fx2_reverb_middle_room to PresetReverb.PRESET_MEDIUMROOM.toInt(),
            R.string.audio_fx2_reverb_large_room to PresetReverb.PRESET_LARGEROOM.toInt(),
            R.string.audio_fx2_reverb_medium_hall to PresetReverb.PRESET_MEDIUMHALL.toInt(),
            R.string.audio_fx2_reverb_large_hall to PresetReverb.PRESET_LARGEHALL.toInt(),
            R.string.audio_fx2_reverb_plate to PresetReverb.PRESET_PLATE.toInt()
        )
        reverbOptions.chunked(3).forEach { rowOptions ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            rowOptions.forEach { (labelRes, preset) ->
                val button = makeLabel(labelRes, 14f, textDim).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(4), dp(12), dp(4), dp(12))
                    isClickable = true
                    setOnClickListener {
                        val nextPreset = if (settings.reverbPreset == preset) {
                            PresetReverb.PRESET_NONE.toInt()
                        } else {
                            preset
                        }
                        persist(settings.copy(reverbPreset = nextPreset, characterPreset = ""))
                        refreshReverbButtons()
                    }
                }
                reverbButtons += button to preset
                row.addView(
                    button,
                    LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        1f
                    ).apply { marginStart = dp(5); marginEnd = dp(5); bottomMargin = dp(10) }
                )
            }
            volContent.addView(row)
        }
        refreshReverbButtons()

        var balanceOn = settings.balance != 0f
        var leftCut = if (settings.balance < 0f) -settings.balance else 0f
        var rightCut = if (settings.balance > 0f) settings.balance else 0f

        val balanceRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        balanceRow.addView(
            makeLabel(R.string.audio_fx2_balance, 16f, textWhite),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        val balanceSwitch = makeSwitch(balanceOn) { checked ->
            balanceOn = checked
            persist(settings.copy(balance = if (checked) rightCut - leftCut else 0f))
        }
        balanceRow.addView(balanceSwitch)
        volContent.addView(
            balanceRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        )

        fun knobColumn(
            labelRes: Int,
            knobSizeDp: Int
        ): Pair<LinearLayout, FxKnobView> {
            val column = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
            }
            val knob = FxKnobView(context)
            column.addView(
                knob,
                LinearLayout.LayoutParams(dp(knobSizeDp), dp(knobSizeDp)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                }
            )
            val label = makeLabel(labelRes, 14f, textFaint).apply {
                gravity = Gravity.CENTER
            }
            column.addView(
                label,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6) }
            )
            return column to knob
        }

        val (leftKnobColumn, leftKnob) = knobColumn(R.string.audio_fx2_left, 96)
        val (rightKnobColumn, rightKnob) = knobColumn(R.string.audio_fx2_right, 96)
        leftKnob.value = leftCut
        rightKnob.value = rightCut
        fun refreshBalanceKnobs() {
            val alpha = if (balanceOn) 1f else 0.45f
            leftKnobColumn.alpha = alpha
            rightKnobColumn.alpha = alpha
            leftKnob.isEnabled = balanceOn
            rightKnob.isEnabled = balanceOn
        }
        leftKnob.onValueSettled = { settled ->
            leftCut = settled
            if (balanceOn) persist(settings.copy(balance = rightCut - leftCut))
        }
        rightKnob.onValueSettled = { settled ->
            rightCut = settled
            if (balanceOn) persist(settings.copy(balance = rightCut - leftCut))
        }
        balanceSwitch.setOnCheckedChangeListener { _, checked ->
            balanceOn = checked
            refreshBalanceKnobs()
            persist(settings.copy(balance = if (checked) rightCut - leftCut else 0f))
        }
        refreshBalanceKnobs()

        val balanceKnobsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        balanceKnobsRow.addView(
            leftKnobColumn,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        balanceKnobsRow.addView(
            rightKnobColumn,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        volContent.addView(
            balanceKnobsRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16) }
        )

        fun strengthKnobColumn(
            labelRes: Int,
            initialStrength: Int,
            onPersist: (Int) -> Unit
        ): Pair<LinearLayout, FxKnobView> {
            val column = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
            }
            var on = initialStrength > 0
            val switch = makeSwitch(on) { checked -> on = checked }
            column.addView(
                switch,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(8) }
            )
            val knob = FxKnobView(context).apply {
                value = (initialStrength.coerceIn(0, 1000) / 1000f)
                alpha = if (on) 1f else 0.45f
                isEnabled = on
                onValueSettled = { settled ->
                    if (on) onPersist((settled * 1000f).roundToInt())
                }
            }
            switch.setOnCheckedChangeListener { _, checked ->
                on = checked
                knob.isEnabled = checked
                knob.alpha = if (checked) 1f else 0.45f
                onPersist(if (checked) (knob.value * 1000f).roundToInt() else 0)
            }
            column.addView(
                knob,
                LinearLayout.LayoutParams(dp(92), dp(92)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                }
            )
            val label = makeLabel(labelRes, 14f, textFaint).apply {
                gravity = Gravity.CENTER
            }
            column.addView(
                label,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6) }
            )
            return column to knob
        }

        val (bassColumn, _) = strengthKnobColumn(
            labelRes = R.string.audio_fx2_bass_boost,
            initialStrength = settings.bassStrength
        ) { strength -> persist(settings.copy(bassStrength = strength, characterPreset = "")) }
        val (virtualizerColumn, _) = strengthKnobColumn(
            labelRes = R.string.audio_fx2_virtualizer,
            initialStrength = settings.virtualizerStrength
        ) { strength -> persist(settings.copy(virtualizerStrength = strength, characterPreset = "")) }

        val knobsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        knobsRow.addView(
            bassColumn,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        knobsRow.addView(
            virtualizerColumn,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        volContent.addView(
            knobsRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(22) }
        )

        val volPage = ScrollView(context).apply { addView(volContent) }
        pagesHolder.addView(volPage)

        // ------------------------------------------------------------- EQ page

        val eqContent = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(24))
        }

        lateinit var presetNameText: TextView
        val bandSliders = mutableListOf<VerticalFxSliderView>()
        val bandValueLabels = mutableListOf<TextView>()

        fun refreshPresetName() {
            if (runCatching { presetNameText }.isSuccess) {
                presetNameText.text = settings.presetName
            }
        }

        fun refreshBandSliders() {
            bandSliders.forEachIndexed { index, slider ->
                val gain = bandGainsMb.getOrNull(index) ?: 0
                slider.value = gain
                bandValueLabels.getOrNull(index)?.text = formatGain(gain)
            }
        }

        fun nearestUserGain(preset: FxUserPreset, freqHz: Int): Int {
            if (preset.freqs.isEmpty() || preset.freqs.size != preset.gains.size) return 0
            var bestIndex = 0
            var bestDistance = Int.MAX_VALUE
            preset.freqs.forEachIndexed { index, candidate ->
                val distance = kotlin.math.abs(candidate - freqHz)
                if (distance < bestDistance) {
                    bestDistance = distance
                    bestIndex = index
                }
            }
            return preset.gains[bestIndex]
        }

        fun uniquePresetName(baseName: String, ignoreName: String? = null): String {
            val taken = (AudioFxPresets.presets.map { it.name } +
                FxUserPresetsStore.all(context).map { it.name })
                .filter { it != ignoreName }
                .toSet()
            var candidate = baseName
            var counter = 2
            while (candidate in taken) {
                candidate = "$baseName ($counter)"
                counter++
            }
            return candidate
        }

        fun sanitizePresetName(raw: String): String =
            raw.replace('\t', ' ').replace('\n', ' ').trim().take(48)

        fun showPresetChooser() {
            val builtins = AudioFxPresets.presets
            val userPresets = FxUserPresetsStore.all(context)
            val names = builtins.map { it.name } + userPresets.map { it.name }
            val checkedIndex = names.indexOf(settings.presetName).coerceAtLeast(0)
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.audio_fx_preset)
                .setSingleChoiceItems(names.toTypedArray(), checkedIndex) { choiceDialog, which ->
                    if (which < builtins.size) {
                        val preset = builtins[which]
                        bandGainsMb = frequencies
                            .map { frequency ->
                                AudioFxPresets.gainMbAt(preset, frequency).coerceIn(range)
                            }
                            .toMutableList()
                        persist(
                            settings.copy(
                                presetName = preset.name,
                                customBandGainsMb = emptyList(),
                                customBandFreqsHz = emptyList()
                            )
                        )
                    } else {
                        val userPreset = userPresets[which - builtins.size]
                        bandGainsMb = frequencies
                            .map { frequency -> nearestUserGain(userPreset, frequency) }
                            .toMutableList()
                        persist(
                            settings.copy(
                                presetName = userPreset.name,
                                customBandFreqsHz = userPreset.freqs,
                                customBandGainsMb = userPreset.gains
                            )
                        )
                    }
                    refreshPresetName()
                    refreshBandSliders()
                    choiceDialog.dismiss()
                }
                .show()
        }

        fun promptPresetName(
            titleRes: Int,
            initialName: String,
            onConfirm: (String) -> Unit
        ) {
            val editText = EditText(context).apply {
                hint = context.getString(R.string.audio_fx2_preset_name)
                inputType = InputType.TYPE_CLASS_TEXT
                setText(initialName)
                setSelection(initialName.length)
            }
            MaterialAlertDialogBuilder(context)
                .setTitle(titleRes)
                .setView(editText)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    val name = sanitizePresetName(editText.text?.toString().orEmpty())
                    if (name.isNotBlank()) onConfirm(name)
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }

        fun saveCurrentAsPreset(name: String) {
            val preset = FxUserPreset(name, frequencies, bandGainsMb.toList())
            FxUserPresetsStore.save(context, preset)
            persist(
                settings.copy(
                    presetName = name,
                    customBandFreqsHz = frequencies,
                    customBandGainsMb = bandGainsMb.toList()
                )
            )
            refreshPresetName()
            Toast.makeText(
                context,
                R.string.audio_fx2_preset_saved,
                Toast.LENGTH_SHORT
            ).show()
        }

        val presetBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBackground(barBackground, buttonStroke, radiusDp = 8)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        presetNameText = makeLabel(R.string.audio_fx_preset, 15f, textDim).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        presetBar.addView(
            presetNameText,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        val chevron = ImageView(context).apply {
            setImageResource(R.drawable.ic_music_settings_chevron_24dp)
            rotation = 90f
            setColorFilter(textFaint)
        }
        presetBar.addView(chevron, LinearLayout.LayoutParams(dp(20), dp(20)))
        val barDivider = View(context).apply { setBackgroundColor(buttonStroke) }
        presetBar.addView(
            barDivider,
            LinearLayout.LayoutParams(dp(1), dp(22)).apply {
                marginStart = dp(8)
                marginEnd = dp(8)
            }
        )
        val renameButton = iconButton(
            R.drawable.ic_fx_edit_24dp,
            R.string.audio_fx2_rename_preset_title,
            textDim
        ).apply {
            setOnClickListener {
                promptPresetName(
                    titleRes = R.string.audio_fx2_rename_preset_title,
                    initialName = settings.presetName
                ) { chosenName ->
                    val uniqueName = uniquePresetName(chosenName, ignoreName = settings.presetName)
                    val previousName = settings.presetName
                    FxUserPresetsStore.remove(context, previousName)
                    saveCurrentAsPreset(uniqueName)
                }
            }
        }
        presetBar.addView(renameButton, LinearLayout.LayoutParams(dp(34), dp(34)))
        val saveButton = iconButton(
            R.drawable.ic_fx_save_24dp,
            R.string.audio_fx2_save_preset_title,
            textDim
        ).apply {
            setOnClickListener {
                promptPresetName(
                    titleRes = R.string.audio_fx2_save_preset_title,
                    initialName = ""
                ) { chosenName ->
                    saveCurrentAsPreset(uniquePresetName(chosenName))
                }
            }
        }
        presetBar.addView(saveButton, LinearLayout.LayoutParams(dp(34), dp(34)))
        presetNameText.setOnClickListener { showPresetChooser() }
        chevron.setOnClickListener { showPresetChooser() }

        val eqGroup = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        eqGroup.addView(makeLabel(R.string.audio_fx2_tab_eq, 16f, textWhite, bold = true))
        val masterSwitch = makeSwitch(settings.enabled) { checked ->
            persist(settings.copy(enabled = checked))
        }
        eqGroup.addView(
            masterSwitch,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(10) }
        )

        val presetRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        presetRow.addView(eqGroup)
        presetRow.addView(
            presetBar,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(12)
            }
        )
        eqContent.addView(presetRow)
        refreshPresetName()

        if (frequencies.isEmpty() || bandGainsMb.size != frequencies.size) {
            eqContent.addView(
                makeLabel(R.string.audio_fx_unavailable, 14f, textFaint).apply {
                    setPadding(0, dp(24), 0, 0)
                }
            )
        } else {
            val slidersRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(18), 0, 0)
            }
            frequencies.forEachIndexed { index, freqHz ->
                val column = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                }
                val valueLabel = makeLabel(R.string.audio_fx_bands, 14f, textDim).apply {
                    gravity = Gravity.CENTER
                    text = formatGain(bandGainsMb[index])
                }
                column.addView(valueLabel)
                val slider = VerticalFxSliderView(context).apply {
                    minValue = range.first
                    maxValue = range.last
                    step = 100
                    value = bandGainsMb[index]
                    onValueChanged = { mb ->
                        bandGainsMb[index] = mb
                        valueLabel.text = formatGain(mb)
                    }
                    onValueSettled = { mb ->
                        bandGainsMb[index] = mb
                        persistCustomBands()
                        refreshPresetName()
                        refreshBandSliders()
                    }
                }
                column.addView(
                    slider,
                    LinearLayout.LayoutParams(dp(44), dp(232)).apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        topMargin = dp(6)
                        bottomMargin = dp(6)
                    }
                )
                val freqLabel = makeLabel(R.string.audio_fx_bands, 12f, textFaint).apply {
                    gravity = Gravity.CENTER
                    text = formatFreqShort(freqHz)
                }
                column.addView(freqLabel)
                bandSliders += slider
                bandValueLabels += valueLabel
                slidersRow.addView(
                    column,
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                )
            }
            eqContent.addView(slidersRow)
        }

        eqContent.addView(
            makeLabel(R.string.audio_fx_note, 12f, textFaint).apply {
                setPadding(0, dp(20), 0, 0)
            }
        )

        val eqPage = ScrollView(context).apply { addView(eqContent) }
        pagesHolder.addView(eqPage)

        // ---------------------------------------------------------- Pitch page

        var pitchPage: ScrollView? = null
        if (hasPitchControls) {
            val pitchContent = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(8), dp(20), dp(24))
            }

            var speedValue = (getPlaybackSpeed?.invoke() ?: 1f).coerceIn(0.5f, 2f)
            var pitchSemitones = Math.round(
                Math.log((getPlaybackPitch?.invoke() ?: 1f).coerceAtLeast(0.01f).toDouble()) /
                    Math.log(2.0) * 12.0
            ).toInt().coerceIn(-12, 12)

            fun formatSpeedValue(value: Float): String {
                var text = String.format(Locale.US, "%.2f", value)
                    .trimEnd('0').trimEnd('.')
                if (!text.contains('.')) text += ".0"
                return text
            }

            fun applySpeedPitch() {
                val pitch = Math.pow(2.0, pitchSemitones / 12.0).toFloat()
                setPlaybackSpeedPitch?.invoke(speedValue, pitch)
            }

            fun captionsRow(texts: List<String>): LinearLayout {
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                }
                val gravities = intArrayOf(Gravity.START, Gravity.CENTER, Gravity.END)
                texts.forEachIndexed { index, text ->
                    val label = TextView(context).apply {
                        this.text = text
                        textSize = 13f
                        setTextColor(textFaint)
                        gravity = gravities[index]
                    }
                    row.addView(
                        label,
                        LinearLayout.LayoutParams(
                            0,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            1f
                        )
                    )
                }
                return row
            }

            fun sectionHeader(
                titleRes: Int,
                valueLabel: TextView,
                onReset: () -> Unit
            ): LinearLayout {
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                row.addView(
                    makeLabel(titleRes, 16f, textWhite, bold = true),
                    LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        1f
                    )
                )
                row.addView(valueLabel)
                val resetButton = iconButton(
                    R.drawable.ic_music_more_reset_24dp,
                    R.string.reset,
                    textDim
                ).apply { setOnClickListener { onReset() } }
                row.addView(
                    resetButton,
                    LinearLayout.LayoutParams(dp(34), dp(34)).apply {
                        marginStart = dp(6)
                    }
                )
                return row
            }

            fun valueText(): TextView = TextView(context).apply {
                textSize = 14f
                setTextColor(accentBlue)
                setTypeface(typeface, Typeface.BOLD)
            }

            // Pitch section
            val pitchValueLabel = valueText()
            fun refreshPitchValue() {
                pitchValueLabel.text =
                    context.getString(R.string.audio_pitch_value, pitchSemitones)
            }
            lateinit var pitchSlider: SeekBar
            pitchSlider = makeSeekBar(
                minValue = -12,
                maxValue = 12,
                initialValue = pitchSemitones,
                onLive = { value ->
                    pitchSemitones = value
                    refreshPitchValue()
                    applySpeedPitch()
                },
                onSettled = {}
            ).apply {
                contentDescription = context.getString(R.string.audio_pitch_title)
            }
            refreshPitchValue()
            pitchContent.addView(
                sectionHeader(R.string.audio_pitch_title, pitchValueLabel) {
                    pitchSemitones = 0
                    pitchSlider.progress = 0
                    refreshPitchValue()
                    applySpeedPitch()
                },
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6) }
            )
            pitchContent.addView(
                pitchSlider,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(2) }
            )
            pitchContent.addView(
                captionsRow(listOf("-12", "0", "+12")),
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(2) }
            )

            // Speed section
            val speedValueLabel = valueText()
            fun refreshSpeedValue() {
                speedValueLabel.text =
                    context.getString(R.string.audio_speed_value, formatSpeedValue(speedValue))
            }
            lateinit var speedSlider: SeekBar
            speedSlider = makeSeekBar(
                minValue = 50,
                maxValue = 200,
                initialValue = (speedValue * 100f).roundToInt(),
                onLive = { value ->
                    speedValue = value / 100f
                    refreshSpeedValue()
                    applySpeedPitch()
                },
                onSettled = {}
            ).apply {
                contentDescription = context.getString(R.string.audio_player_speed)
            }
            refreshSpeedValue()
            pitchContent.addView(
                sectionHeader(R.string.audio_player_speed, speedValueLabel) {
                    speedValue = 1f
                    speedSlider.progress = 100
                    refreshSpeedValue()
                    applySpeedPitch()
                },
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(24) }
            )
            pitchContent.addView(
                speedSlider,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(2) }
            )
            pitchContent.addView(
                captionsRow(
                    listOf(
                        context.getString(R.string.audio_speed_slow),
                        context.getString(R.string.audio_speed_normal),
                        context.getString(R.string.audio_speed_fast)
                    )
                ),
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(2) }
            )

            val page = ScrollView(context).apply { addView(pitchContent) }
            pitchPage = page
            pagesHolder.addView(page)
        }

        // ------------------------------------------------------------- tabs logic

        fun selectTab(tab: Int) {
            volPage.isVisible = tab == TAB_EFFECTS
            eqPage.isVisible = tab == TAB_EQ
            pitchPage?.isVisible = tab == TAB_PITCH
            volTabLabel.setTextColor(if (tab == TAB_EFFECTS) accentBlue else textDim)
            eqTabLabel.setTextColor(if (tab == TAB_EQ) accentBlue else textDim)
            pitchTabLabel?.setTextColor(if (tab == TAB_PITCH) accentBlue else textDim)
            (volTab.getTag() as? View)?.setBackgroundColor(
                if (tab == TAB_EFFECTS) accentBlue else 0
            )
            (eqTab.getTag() as? View)?.setBackgroundColor(
                if (tab == TAB_EQ) accentBlue else 0
            )
            (pitchTab?.getTag() as? View)?.setBackgroundColor(
                if (tab == TAB_PITCH) accentBlue else 0
            )
        }
        volTab.setOnClickListener { selectTab(TAB_EFFECTS) }
        eqTab.setOnClickListener { selectTab(TAB_EQ) }
        pitchTab?.setOnClickListener { selectTab(TAB_PITCH) }
        selectTab(
            when {
                initialTab == TAB_PITCH && pitchPage != null -> TAB_PITCH
                initialTab == TAB_EFFECTS -> TAB_EFFECTS
                else -> TAB_EQ
            }
        )

        return root
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}

private data class FxUserPreset(
    val name: String,
    val freqs: List<Int>,
    val gains: List<Int>
)

/** User-saved EQ presets (name + band frequencies + gains), one per line. */
private object FxUserPresetsStore {
    private const val PREFS = "audio_fx_user_presets"
    private const val KEY = "presets"

    fun all(context: Context): List<FxUserPreset> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.lines().mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size != 3) return@mapNotNull null
            val freqs = parts[1].split(',').mapNotNull { it.toIntOrNull() }
            val gains = parts[2].split(',').mapNotNull { it.toIntOrNull() }
            if (freqs.isEmpty() || freqs.size != gains.size) return@mapNotNull null
            FxUserPreset(parts[0], freqs, gains)
        }
    }

    fun save(context: Context, preset: FxUserPreset) {
        writeAll(context, all(context).filter { it.name != preset.name } + preset)
    }

    fun remove(context: Context, name: String) {
        writeAll(context, all(context).filter { it.name != name })
    }

    private fun writeAll(context: Context, presets: List<FxUserPreset>) {
        val encoded = presets.joinToString("\n") { preset ->
            preset.name + "\t" +
                preset.freqs.joinToString(",") + "\t" +
                preset.gains.joinToString(",")
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, encoded)
            .apply()
    }
}
