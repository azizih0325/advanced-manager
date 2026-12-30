// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.mediapreview

import android.content.Context
import android.content.SharedPreferences
import com.wisso.wizefiles.storage.path.toLegacyPathOrNull

/**
 * Persists the last playback position per media file so the video preview
 * resumes where the user left off, across sessions (capability upgrade).
 * Keyed by local path (falling back to the raw path for streams), so the
 * same file always maps to the same entry. Positions at the very start or
 * after a finished playthrough are cleared by the caller.
 */
internal object MediaPreviewResumeStore {
    private const val PREFS = "media_preview_resume"

    private fun preferences(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun keyFor(item: MediaPreviewItem): String? {
        val legacyPath = try {
            item.path.toLegacyPathOrNull()
        } catch (_: RuntimeException) {
            null
        }
        return legacyPath?.toString() ?: item.path.rawPath.takeIf(String::isNotBlank)
    }

    fun savedPosition(context: Context, item: MediaPreviewItem): Long {
        val key = keyFor(item) ?: return 0L
        return preferences(context).getLong(key, 0L).coerceAtLeast(0L)
    }

    fun save(context: Context, item: MediaPreviewItem, positionMs: Long) {
        val key = keyFor(item) ?: return
        if (positionMs <= 0L) {
            clear(context, item)
            return
        }
        preferences(context).edit().putLong(key, positionMs).apply()
    }

    fun clear(context: Context, item: MediaPreviewItem) {
        val key = keyFor(item) ?: return
        preferences(context).edit().remove(key).apply()
    }
}
