// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.filebrowser

import android.content.Context

enum class AppThemeStyle(val key: String) {
    DEFAULT("default"),
    GLASS_LIGHT("glass_light"),
    GLASS_DARK("glass_dark"),
    AMOLED_DARK("amoled_dark");

    companion object {
        fun fromKey(key: String?): AppThemeStyle =
            entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

object AppThemeStyleManager {
    private const val PREFS_NAME = "app_theme_style_prefs"
    private const val KEY_STYLE = "theme_style"

    fun setStyle(context: Context, style: AppThemeStyle) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_STYLE, style.key)
            .apply()
    }

    fun getStyle(context: Context): AppThemeStyle {
        val key = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_STYLE, null)
        return AppThemeStyle.fromKey(key)
    }
}
