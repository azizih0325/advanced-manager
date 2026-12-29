// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.filebrowser

import android.content.Context
import android.content.Intent
import com.wisso.wizefiles.storage.path.toAppPathOrNull
import com.wisso.wizefiles.util.extraPath
import android.os.Environment

/** File extensions and the entry points of the media categories (movies, images, music, ...). */
object MediaKinds {
    const val EXTRA_KIND = "com.wisso.wizefiles.media_folders.KIND"
    const val KIND_MOVIES = "movies"
    const val KIND_IMAGES = "images"
    const val KIND_MUSIC = "music"
    const val KIND_DOCUMENTS = "documents"
    const val KIND_ARCHIVES = "archives"

    val videoExts = setOf(
        "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "3gp", "m4v", "ts", "mpg", "mpeg"
    )
    val imageExts = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "tif", "tiff"
    )
    val audioExts = setOf(
        "mp3", "m4a", "aac", "flac", "ogg", "oga", "opus", "wav", "amr", "wma", "mid", "midi"
    )
    val docExts = setOf(
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "rtf", "csv", "md",
        "epub", "mobi", "azw", "azw3", "odt", "ods", "odp", "djvu", "xps"
    )
    val archiveExts = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz")

    /**
     * Standard storage directory names for a category (e.g. Documents/Download for
     * documents). Used to show the usual category folders immediately, without waiting
     * for a full-storage scan.
     */
    fun standardDirectoriesFor(kind: String?): List<String> = when (kind) {
        KIND_MOVIES -> listOf(
            Environment.DIRECTORY_MOVIES, Environment.DIRECTORY_DCIM,
            Environment.DIRECTORY_DOWNLOADS
        )
        KIND_IMAGES -> listOf(Environment.DIRECTORY_PICTURES, Environment.DIRECTORY_DCIM)
        KIND_MUSIC -> listOf(Environment.DIRECTORY_MUSIC, Environment.DIRECTORY_DOWNLOADS)
        KIND_DOCUMENTS -> listOf(
            Environment.DIRECTORY_DOCUMENTS, Environment.DIRECTORY_DOWNLOADS
        )
        KIND_ARCHIVES -> listOf(
            Environment.DIRECTORY_DOWNLOADS, Environment.DIRECTORY_DOCUMENTS
        )
        else -> emptyList()
    }

    /** Extensions of a category, or null when the category shows every file. */
    fun extensionsFor(kind: String?): Set<String>? = when (kind) {
        KIND_MOVIES -> videoExts
        KIND_IMAGES -> imageExts
        KIND_MUSIC -> audioExts
        KIND_DOCUMENTS -> docExts
        KIND_ARCHIVES -> archiveExts
        else -> null
    }

    /**
     * Opens a category (images, movies, music, documents, archives) in the file manager at
     * the internal-storage root. There, the storage view shows the folders that contain files
     * of this category directly (searched on internal storage and SD cards); opening one
     * keeps the view filtered to this category. The root path is always attached: without it
     * the file browser would restore its previous session and ignore the category entirely.
     */
    fun browserIntent(context: Context, kind: String): Intent {
        val rootPath = Environment.getExternalStorageDirectory().absolutePath
        return Intent(context, FileListActivity::class.java).putExtra(EXTRA_KIND, kind).apply {
            rootPath.toAppPathOrNull()?.let { extraPath = it }
        }
    }
}
