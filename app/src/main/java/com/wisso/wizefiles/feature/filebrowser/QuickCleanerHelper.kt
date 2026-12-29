// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.filebrowser

import android.os.Environment
import java.io.File

data class CleanupReport(
    val files: List<File>,
    val totalBytes: Long
)

object QuickCleanerHelper {
    private val tempExtensions = setOf("tmp", "temp", "cache", "log", "bak", "old")

    fun scanJunk(maxDepth: Int = 4): CleanupReport {
        val root = Environment.getExternalStorageDirectory()
        val found = mutableListOf<File>()
        var total = 0L
        scanDir(root, found, maxDepth, 0) { bytes -> total += bytes }
        return CleanupReport(found, total)
    }

    private fun scanDir(
        dir: File,
        found: MutableList<File>,
        maxDepth: Int,
        depth: Int,
        onBytes: (Long) -> Unit
    ) {
        if (depth > maxDepth || !dir.isDirectory || !dir.canRead()) return
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (child.isDirectory) {
                if (child.name == "Android" && depth == 0) continue
                scanDir(child, found, maxDepth, depth + 1, onBytes)
            } else if (child.extension.lowercase() in tempExtensions || child.length() == 0L) {
                found.add(child)
                onBytes(child.length())
            }
        }
    }

    fun deleteFiles(files: List<File>): Int {
        var deleted = 0
        for (f in files) {
            if (f.exists() && f.delete()) deleted++
        }
        return deleted
    }
}
