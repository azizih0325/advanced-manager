// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.filebrowser

import android.os.Environment
import android.os.StatFs
import android.view.View
import android.widget.TextView
import com.wisso.wizefiles.R
import java.util.Locale
import kotlin.math.roundToInt

object HomeDashboardBinder {

    /** One storage snapshot, shared so every percentage on screen is calculated identically. */
    data class StorageUsage(val usedBytes: Long, val totalBytes: Long) {
        val fraction: Float
            get() = if (totalBytes > 0L) usedBytes.toFloat() / totalBytes.toFloat() else 0f

        /** Rounded (not truncated) used percentage — the single rounding rule everywhere. */
        val percent: Int
            get() = (fraction * 100f).roundToInt()
    }

    fun currentStorageUsage(): StorageUsage? = runCatching {
        val stat = StatFs(Environment.getExternalStorageDirectory().path)
        val totalBytes = stat.totalBytes
        val availableBytes = stat.availableBytes
        StorageUsage(
            usedBytes = (totalBytes - availableBytes).coerceAtLeast(0L),
            totalBytes = totalBytes
        )
    }.getOrNull()

    fun bindStorageUsage(root: View) {
        val usage = currentStorageUsage() ?: return
        root.findViewById<TextView>(R.id.storageUsageText)?.text = String.format(
            Locale.getDefault(),
            "%.2f GB / %.2f GB",
            usage.usedBytes / (1024.0 * 1024.0 * 1024.0),
            usage.totalBytes / (1024.0 * 1024.0 * 1024.0)
        )
        // Internal-storage circle and space-analyzer circle: same snapshot, same percentage.
        root.findViewById<TextView>(R.id.storagePercentBadge)?.text = "${usage.percent}%"
        root.findViewById<TextView>(R.id.spaceAnalyzerPercentBadge)?.text = "${usage.percent}%"
    }
}
