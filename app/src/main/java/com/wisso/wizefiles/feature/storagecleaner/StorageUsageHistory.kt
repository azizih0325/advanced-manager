// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.storagecleaner

import android.content.Context
import com.wisso.wizefiles.feature.filebrowser.HomeDashboardBinder

/**
 * Persists periodic internal-storage usage snapshots so the Space Analyzer
 * can chart how consumption grows over time. A snapshot is recorded at most
 * once every six hours; only the newest [MAX_POINTS] are retained.
 */
object StorageUsageHistory {

    private const val PREFS_NAME = "storage_usage_history"
    private const val KEY_POINTS = "points_v1"
    private const val MAX_POINTS = 120
    private const val MIN_INTERVAL_MS = 6L * 60L * 60L * 1000L

    /** (timestampMs, usedBytes, totalBytes) */
    fun load(context: Context): List<Triple<Long, Long, Long>> {
        val raw = runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_POINTS, null)
        }.getOrNull().orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split(";").mapNotNull { token ->
            val parts = token.split(":")
            if (parts.size != 3) return@mapNotNull null
            val ts = parts[0].toLongOrNull() ?: return@mapNotNull null
            val used = parts[1].toLongOrNull() ?: return@mapNotNull null
            val total = parts[2].toLongOrNull() ?: return@mapNotNull null
            Triple(ts, used, total)
        }
    }

    fun record(context: Context, usage: HomeDashboardBinder.StorageUsage) {
        val now = System.currentTimeMillis()
        val points = load(context).toMutableList()
        val last = points.lastOrNull()
        if (last != null && now - last.first < MIN_INTERVAL_MS) return
        points.add(Triple(now, usage.usedBytes, usage.totalBytes))
        while (points.size > MAX_POINTS) points.removeAt(0)
        val encoded = points.joinToString(";") { "${it.first}:${it.second}:${it.third}" }
        runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_POINTS, encoded).apply()
        }
    }
}
