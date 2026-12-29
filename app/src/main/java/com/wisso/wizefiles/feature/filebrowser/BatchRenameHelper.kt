// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.filebrowser

import java.io.File

data class RenamePreview(
    val source: File,
    val target: File
)

object BatchRenameHelper {
    fun buildPreview(files: List<File>, prefix: String, startIndex: Int = 1): List<RenamePreview> {
        return files.mapIndexed { idx, file ->
            val ext = file.extension
            val num = startIndex + idx
            val newName = if (ext.isNotEmpty()) "${prefix}_$num.$ext" else "${prefix}_$num"
            RenamePreview(file, File(file.parentFile, newName))
        }
    }

    fun execute(previews: List<RenamePreview>): Int {
        var success = 0
        for (p in previews) {
            if (!p.target.exists() && p.source.renameTo(p.target)) success++
        }
        return success
    }
}
