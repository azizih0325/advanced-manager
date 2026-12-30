// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.audioplayer
import androidx.core.view.updatePadding
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.ViewCompat

import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import com.wisso.wizefiles.R
import com.wisso.wizefiles.core.app.BaseThemedActivity
import com.wisso.wizefiles.databinding.ActivityMusicThemesBinding
import java.io.File
import kotlin.math.roundToInt

/**
 * Backgrounds page (drawer "Themes" item) matching the reference gallery:
 * a three-column grid of preset wallpapers with a gallery upload tile first
 * and a check mark on the currently applied background. Picking a photo
 * from the gallery stores a custom background instead.
 */
class MusicThemesActivity : BaseThemedActivity() {
    private lateinit var binding: ActivityMusicThemesBinding
    private val checkViews = mutableMapOf<String, ImageView>()
    private lateinit var uploadCheck: ImageView

    private val galleryPicker = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) saveCustomBackground(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMusicThemesBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBarInsets()

        binding.backButton.setOnClickListener { finish() }
        binding.editButton.setOnClickListener { galleryPicker.launch("image/*") }
        buildGrid()
    }

    override fun onResume() {
        super.onResume()
        if (::uploadCheck.isInitialized) refreshSelection()
    }

    private fun buildGrid() {
        val availableWidth = resources.displayMetrics.widthPixels - dp(10) - dp(12)
        val tileHeight = (availableWidth / 3f * 1.57f).roundToInt()
            .coerceAtLeast(dp(120))

        val cells = mutableListOf<MusicBackgrounds.Preset?>(null)
        cells.addAll(MusicBackgrounds.presets)

        var row: LinearLayout? = null
        var usedSpan = 0
        cells.forEach { preset ->
            val span = if (preset?.wide == true) 2 else 1
            if (row == null || usedSpan + span > 3) {
                val newRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                }
                binding.themesRows.addView(
                    newRow,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(5) }
                )
                row = newRow
                usedSpan = 0
            }
            val tile = if (preset == null) makeUploadTile() else makePresetTile(preset)
            row?.addView(
                tile,
                LinearLayout.LayoutParams(0, tileHeight, span.toFloat()).apply {
                    marginStart = dp(2)
                    marginEnd = dp(2)
                }
            )
            usedSpan += span
        }
        refreshSelection()
    }

    private fun makeUploadTile(): FrameLayout {
        val tile = FrameLayout(this).apply {
            setBackgroundResource(R.drawable.themes_upload_bg)
            isClickable = true
            setOnClickListener { galleryPicker.launch("image/*") }
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val circle = FrameLayout(this).apply {
            setBackgroundResource(R.drawable.themes_upload_circle)
        }
        val uploadIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_music_theme_upload_24dp)
            setColorFilter(Color.WHITE)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
        }
        circle.addView(
            uploadIcon,
            FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER)
        )
        column.addView(circle, LinearLayout.LayoutParams(dp(62), dp(62)))
        val label = TextView(this).apply {
            text = getString(R.string.music_themes_gallery)
            textSize = 14f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        column.addView(
            label,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        )
        tile.addView(
            column,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )
        uploadCheck = makeCheckView()
        tile.addView(
            uploadCheck,
            FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER)
        )
        return tile
    }

    private fun makePresetTile(preset: MusicBackgrounds.Preset): FrameLayout {
        val tile = FrameLayout(this).apply {
            isClickable = true
            setOnClickListener { selectPreset(preset.id) }
        }
        val image = ImageView(this).apply {
            setImageResource(preset.drawableRes)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        tile.addView(
            image,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        val check = makeCheckView()
        checkViews[preset.id] = check
        tile.addView(
            check,
            FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER)
        )
        return tile
    }

    private fun makeCheckView(): ImageView = ImageView(this).apply {
        setImageResource(R.drawable.ic_music_theme_selected_24dp)
        visibility = View.GONE
    }

    private fun selectPreset(presetId: String) {
        MusicPlayerSettingsStore.setBackgroundPreset(this, presetId)
        MusicPlayerSettingsStore.setBackgroundCustomPath(this, "")
        refreshSelection()
        Toast.makeText(this, R.string.music_themes_applied, Toast.LENGTH_SHORT).show()
    }

    private fun refreshSelection() {
        val customActive = MusicBackgrounds.hasCustomSelection(this)
        val presetId = MusicPlayerSettingsStore.backgroundPreset(this)
        uploadCheck.visibility = if (customActive) View.VISIBLE else View.GONE
        checkViews.forEach { (id, view) ->
            view.visibility =
                if (!customActive && id == presetId) View.VISIBLE else View.GONE
        }
    }

    private fun saveCustomBackground(uri: Uri) {
        Thread {
            try {
                val directory = File(filesDir, "backgrounds")
                directory.mkdirs()
                val target = File(directory, "custom_bg.jpg")
                val input = contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("Cannot open picked image")
                input.use { stream ->
                    target.outputStream().use { output -> stream.copyTo(output) }
                }
                MusicPlayerSettingsStore.setBackgroundCustomPath(
                    this,
                    target.absolutePath
                )
                MusicPlayerSettingsStore.setBackgroundPreset(this, "")
                runOnUiThread {
                    refreshSelection()
                    Toast.makeText(
                        this,
                        R.string.music_themes_applied,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } catch (error: Exception) {
                runOnUiThread {
                    Toast.makeText(this, R.string.audio_player_failed, Toast.LENGTH_SHORT)
                        .show()
                }
            }
        }.start()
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
