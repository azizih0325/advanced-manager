// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.filebrowser

import android.content.Context
import android.graphics.Color
import androidx.annotation.ColorInt
import androidx.annotation.StringRes
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.wisso.wizefiles.R

enum class FolderColorOption(
    val key: String,
    @ColorInt val colorInt: Int,
    @StringRes val labelRes: Int
) {
    DEFAULT("default", Color.parseColor("#1976D2"), R.string.folder_color_default),
    YELLOW("yellow", Color.parseColor("#FBC02D"), R.string.folder_color_yellow),
    AMBER("amber", Color.parseColor("#FFB300"), R.string.folder_color_amber),
    ORANGE("orange", Color.parseColor("#FB8C00"), R.string.folder_color_orange),
    RED("red", Color.parseColor("#E53935"), R.string.folder_color_red),
    GREEN("green", Color.parseColor("#43A047"), R.string.folder_color_green),
    EMERALD("emerald", Color.parseColor("#10B981"), R.string.folder_color_emerald),
    TEAL("teal", Color.parseColor("#00897B"), R.string.folder_color_teal),
    CYAN("cyan", Color.parseColor("#06B6D4"), R.string.folder_color_cyan),
    INDIGO("indigo", Color.parseColor("#4F46E5"), R.string.folder_color_indigo),
    PURPLE("purple", Color.parseColor("#8E24AA"), R.string.folder_color_purple),
    PINK("pink", Color.parseColor("#EC407A"), R.string.folder_color_pink),
    GLASS_LIGHT("glass_light", Color.parseColor("#CCFFFFFF"), R.string.folder_color_glass_light),
    GLASS_DARK("glass_dark", Color.parseColor("#99263238"), R.string.folder_color_glass_dark);

    companion object {
        fun fromKey(key: String?): FolderColorOption =
            entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

object FolderColorManager {
    private const val PREFS_NAME = "folder_colors_prefs"
    private const val KEY_GLOBAL_COLOR = "__global_default_folder_color__"

    fun setGlobalFolderColor(context: Context, color: FolderColorOption) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_GLOBAL_COLOR, color.key).apply()
    }

    fun getGlobalFolderColor(context: Context): FolderColorOption {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return FolderColorOption.fromKey(prefs.getString(KEY_GLOBAL_COLOR, null))
    }

    fun setFolderColor(context: Context, folderPath: String, color: FolderColorOption) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (color == FolderColorOption.DEFAULT) {
            prefs.edit().remove(folderPath).apply()
        } else {
            prefs.edit().putString(folderPath, color.key).apply()
        }
    }

    fun getFolderColor(context: Context, folderPath: String): FolderColorOption {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val perFolder = prefs.getString(folderPath, null)
        return if (perFolder != null) {
            FolderColorOption.fromKey(perFolder)
        } else {
            getGlobalFolderColor(context)
        }
    }

    @ColorInt
    fun getFolderColorInt(context: Context, folderPath: String): Int =
        getFolderColor(context, folderPath).colorInt

    fun showColorPickerDialog(
        context: Context,
        folderPath: String? = null,
        onSelected: (FolderColorOption) -> Unit = {}
    ) {
        val options = FolderColorOption.entries.toTypedArray()
        val labels = options.map { context.getString(it.labelRes) }.toTypedArray()
        val current = if (folderPath != null) {
            getFolderColor(context, folderPath)
        } else {
            getGlobalFolderColor(context)
        }
        val checkedIndex = options.indexOf(current).coerceAtLeast(0)
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.folder_color_title)
            .setSingleChoiceItems(labels, checkedIndex) { dialog, which ->
                val picked = options[which]
                if (folderPath != null) {
                    setFolderColor(context, folderPath, picked)
                } else {
                    setGlobalFolderColor(context, picked)
                }
                onSelected(picked)
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
