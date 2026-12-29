// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.filebrowser

import android.content.Context
import java.security.MessageDigest

object FolderLockManager {
    private const val PREFS_NAME = "folder_lock_prefs"

    private fun hashPin(pin: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(pin.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun lockFolder(context: Context, folderPath: String, pin: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(folderPath, hashPin(pin)).apply()
    }

    fun unlockFolder(context: Context, folderPath: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().remove(folderPath).apply()
    }

    fun isFolderLocked(context: Context, folderPath: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.contains(folderPath)
    }

    fun verifyPin(context: Context, folderPath: String, pin: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val stored = prefs.getString(folderPath, null) ?: return true
        return stored == hashPin(pin)
    }
}
