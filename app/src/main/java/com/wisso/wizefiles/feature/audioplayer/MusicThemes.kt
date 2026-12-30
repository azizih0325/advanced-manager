// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.audioplayer

import android.content.Context
import android.graphics.BitmapFactory
import android.view.View
import android.widget.ImageView
import com.wisso.wizefiles.R
import java.io.File

/**
 * Built-in background presets shown on the themes page in the same order as
 * the reference gallery, plus applying the chosen background (preset or
 * custom gallery image) to the music home and player screens.
 */
internal object MusicBackgrounds {

    data class Preset(
        val id: String,
        val drawableRes: Int,
        val wide: Boolean = false
    )

    val presets: List<Preset> = listOf(
        Preset("dandelion", R.drawable.bg_dandelion),
        Preset("flowers", R.drawable.bg_flowers),
        Preset("dry_grass", R.drawable.bg_dry_grass),
        Preset("yellow_flower", R.drawable.bg_yellow_flower),
        Preset("geometric", R.drawable.bg_geometric),
        Preset("puppy", R.drawable.bg_puppy),
        Preset("kitten", R.drawable.bg_kitten),
        Preset("bokeh", R.drawable.bg_bokeh),
        Preset("city_night", R.drawable.bg_city_night),
        Preset("daisies", R.drawable.bg_daisies),
        Preset("roses", R.drawable.bg_roses),
        Preset("lighthouse", R.drawable.bg_lighthouse),
        Preset("orange_branch", R.drawable.bg_orange_branch),
        Preset("fog", R.drawable.bg_fog),
        Preset("boat", R.drawable.bg_boat),
        Preset("castle_lake", R.drawable.bg_castle_lake),
        Preset("cartoon", R.drawable.bg_cartoon),
        Preset("grass_phones", R.drawable.bg_grass_phones),
        Preset("city_wide", R.drawable.bg_city_wide, wide = true)
    )

    fun applyTo(context: Context, imageView: ImageView, overlay: View? = null) {
        val customPath = MusicPlayerSettingsStore.backgroundCustomPath(context)
        var shown = customPath.isNotBlank() && showCustom(imageView, customPath)
        if (!shown) {
            val presetId = MusicPlayerSettingsStore.backgroundPreset(context)
            val res = presets.firstOrNull { preset -> preset.id == presetId }
                ?.drawableRes ?: 0
            if (res != 0) {
                imageView.setImageResource(res)
                imageView.visibility = View.VISIBLE
                shown = true
            }
        }
        if (!shown) {
            imageView.setImageDrawable(null)
            imageView.visibility = View.GONE
        }
        overlay?.visibility = if (shown) View.VISIBLE else View.GONE
    }

    fun hasCustomSelection(context: Context): Boolean {
        val path = MusicPlayerSettingsStore.backgroundCustomPath(context)
        return path.isNotBlank() && File(path).isFile
    }

    private fun showCustom(imageView: ImageView, path: String): Boolean {
        if (!File(path).isFile) return false
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        while (bounds.outWidth / sample > 1280 || bounds.outHeight / sample > 1280) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = BitmapFactory.decodeFile(path, options) ?: return false
        imageView.setImageBitmap(bitmap)
        imageView.visibility = View.VISIBLE
        return true
    }
}
