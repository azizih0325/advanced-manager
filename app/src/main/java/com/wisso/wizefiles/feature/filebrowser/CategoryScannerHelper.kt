// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.filebrowser

import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import java.io.File

data class CategoryFileItem(
    val path: String,
    val name: String,
    val mimeType: String
)

object CategoryScannerHelper {
    private val docExts = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "rtf", "csv", "md")
    private val archiveExts = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz")

    fun findImages(context: Context): List<CategoryFileItem> =
        queryMedia(context, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*")

    fun findAudio(context: Context): List<CategoryFileItem> =
        queryMedia(context, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, "audio/*")

    fun findDocuments(): List<CategoryFileItem> =
        scanByExtension(docExts, "*/*")

    fun findArchives(): List<CategoryFileItem> =
        scanByExtension(archiveExts, "application/zip")

    private fun queryMedia(
        context: Context,
        uri: android.net.Uri,
        defaultMime: String
    ): List<CategoryFileItem> {
        val list = mutableListOf<CategoryFileItem>()
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.DISPLAY_NAME),
                null,
                null,
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            )?.use { c ->
                val dataCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATA)
                val nameCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                while (c.moveToNext() && list.size < 200) {
                    val path = c.getString(dataCol) ?: continue
                    val name = c.getString(nameCol) ?: File(path).name
                    list.add(CategoryFileItem(path, name, defaultMime))
                }
            }
        }
        return list
    }

    private fun scanByExtension(exts: Set<String>, mime: String): List<CategoryFileItem> {
        val out = mutableListOf<CategoryFileItem>()
        scanDir(Environment.getExternalStorageDirectory(), exts, mime, out, 5, 0)
        return out
    }

    private fun scanDir(
        dir: File,
        exts: Set<String>,
        mime: String,
        out: MutableList<CategoryFileItem>,
        maxDepth: Int,
        depth: Int
    ) {
        if (depth > maxDepth || !dir.isDirectory || !dir.canRead() || out.size >= 200) return
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (out.size >= 200) return
            if (child.isDirectory) {
                if (child.name == "Android" && depth == 0) continue
                scanDir(child, exts, mime, out, maxDepth, depth + 1)
            } else if (child.extension.lowercase() in exts) {
                out.add(CategoryFileItem(child.absolutePath, child.name, mime))
            }
        }
    }
}
