// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.filebrowser

import android.os.Environment
import android.os.StatFs
import android.view.View
import android.widget.TextView
import com.wisso.wizefiles.R
import java.util.Locale

object HomeDashboardBinder {
    fun bindStorageUsage(root: View) {
        val textView = root.findViewById<TextView>(R.id.storageUsageText) ?: return
        runCatching {
            val stat = StatFs(Environment.getExternalStorageDirectory().path)
            val totalBytes = stat.blockCountLong * stat.blockSizeLong
            val availableBytes = stat.availableBlocksLong * stat.blockSizeLong
            val usedBytes = (totalBytes - availableBytes).coerceAtLeast(0L)
            val usedGb = usedBytes / (1024.0 * 1024.0 * 1024.0)
            val totalGb = totalBytes / (1024.0 * 1024.0 * 1024.0)
            textView.text = String.format(Locale.getDefault(), "%.2f GB / %.2f GB", usedGb, totalGb)
        }
    }
}
