// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.filebrowser

import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import com.wisso.wizefiles.util.AppLog
import java.io.File

/** Extensions of one category, and the folders that may be shown while browsing it. */
class MediaMatch(
    val extensions: Set<String>,
    /** Folders that contain matching files, plus every parent up to the storage root. */
    val visibleDirectories: Set<String>,
    /** Folders that directly contain matching files, mapped to their matching-file counts. */
    val folderCounts: Map<String, Int> = emptyMap()
)

object MediaFolderHelper {

    private const val MAX_DEPTH = 16
    private const val STORAGE_ROOT = "/storage"

    /**
     * Scans internal storage and every SD card for files with [exts].
     * Returns the folders that contain them, together with all their parent folders, so the
     * file manager can show the path down to every matching folder.
     */
    fun findMatchingDirectories(context: Context, exts: Set<String>): Set<String> {
        val visible = HashSet<String>()
        for (folder in scanFolderCounts(context, exts).keys) {
            addWithAncestors(folder, visible)
        }
        return visible
    }

    /**
     * Every folder that directly contains files with [exts], mapped to how many such files it
     * contains. Used by the file browser's category mode to show the matching folders
     * directly in the storage view.
     */
    fun findMatchingFolderCounts(context: Context, exts: Set<String>): Map<String, Int> {
        val counts = HashMap(scanFolderCounts(context, exts))
        // Second source: the media index. Raw File traversal can miss non-media files
        // (documents above all) under scoped storage even when browsing them works, so
        // merge in the folders the media index knows about.
        mergeMediaStoreCounts(context, exts, counts)
        AppLog.i("MediaCategory", "folder counts=${counts.size} for exts=$exts")
        return counts
    }

    private fun mergeMediaStoreCounts(
        context: Context,
        exts: Set<String>,
        counts: MutableMap<String, Int>
    ) {
        val clauses = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (exts.any { it in MediaKinds.videoExts }) clauses += "mime_type LIKE 'video/%'"
        if (exts.any { it in MediaKinds.audioExts }) clauses += "mime_type LIKE 'audio/%'"
        if (exts.any { it in MediaKinds.imageExts }) clauses += "mime_type LIKE 'image/%'"
        for ((ext, mime) in MIME_BY_EXTENSION) {
            if (ext in exts) {
                clauses += "mime_type=?"
                args += mime
            }
        }
        if (clauses.isEmpty()) return
        runCatching {
            val uri = MediaStore.Files.getContentUri("external")
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DATA),
                clauses.joinToString(" OR ") { "($it)" },
                args.toTypedArray(),
                null
            )?.use { cursor ->
                val dataColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATA)
                while (cursor.moveToNext()) {
                    val parent = cursor.getString(dataColumn)?.let { File(it).parentFile }
                        ?: continue
                    val key = parent.absolutePath
                    counts[key] = (counts[key] ?: 0) + 1
                }
            }
        }
    }

    private val MIME_BY_EXTENSION = mapOf(
        "pdf" to "application/pdf",
        "doc" to "application/msword",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xls" to "application/vnd.ms-excel",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "ppt" to "application/vnd.ms-powerpoint",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "txt" to "text/plain",
        "rtf" to "application/rtf",
        "csv" to "text/csv",
        "epub" to "application/epub+zip",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "png" to "image/png",
        "gif" to "image/gif",
        "webp" to "image/webp",
        "bmp" to "image/bmp",
        "heic" to "image/heic",
        "heif" to "image/heif",
        "mp4" to "video/mp4",
        "mkv" to "video/x-matroska",
        "mp3" to "audio/mpeg",
        "m4a" to "audio/mp4",
        "aac" to "audio/aac",
        "ogg" to "audio/ogg",
        "flac" to "audio/flac",
        "wav" to "audio/wav",
        "zip" to "application/zip",
        "rar" to "application/vnd.rar",
        "7z" to "application/x-7z-compressed",
        "tar" to "application/x-tar",
        "gz" to "application/gzip",
        "bz2" to "application/x-bzip2",
        "xz" to "application/x-xz"
    )

    /** [folders] plus every parent of each folder, up to the storage root. */
    fun visibleDirectoriesFor(folders: Collection<String>): Set<String> {
        val visible = HashSet<String>()
        for (folder in folders) {
            addWithAncestors(folder, visible)
        }
        return visible
    }

    /** Internal storage plus every removable (SD card) volume the system exposes. */
    fun storageRoots(context: Context): List<File> {
        val roots = linkedSetOf<File>()
        roots.add(Environment.getExternalStorageDirectory())
        context.getExternalFilesDirs(null).forEach { dir ->
            val base = dir?.absolutePath?.substringBefore("/Android/data") ?: return@forEach
            if (base.isNotEmpty()) roots.add(File(base))
        }
        // Deliberately no canRead() gate: under scoped storage the access-check can
        // disagree with directory listing, which silently emptied every scan. Listing
        // is null-safe below, so unreadable roots simply contribute nothing.
        return roots.filter { it.isDirectory }
    }

    /**
     * Counts of matching files directly inside the well-known [dirNames] folders under each
     * storage root. Fast (no recursion): lets the standard category folders (Documents,
     * Download, DCIM, ...) appear instantly while the full scan is still running.
     */
    fun directFolderCounts(
        roots: List<File>,
        dirNames: List<String>,
        exts: Set<String>
    ): Map<String, Int> {
        val counts = LinkedHashMap<String, Int>()
        for (root in roots) {
            for (name in dirNames) {
                val dir = File(root, name)
                if (!dir.isDirectory) continue
                val count = dir.listFiles()?.count { child ->
                    !child.isDirectory && child.extension.lowercase() in exts
                } ?: 0
                if (count > 0) counts[dir.absolutePath] = count
            }
        }
        return counts
    }

    /** The [limit] largest files on internal storage and SD cards, largest first. */
    fun findLargestFiles(context: Context, limit: Int = 15): List<File> {
        if (limit <= 0) return emptyList()
        fun File.sizeOrZero(): Long = runCatching { length() }.getOrDefault(0L)
        val largest = java.util.PriorityQueue<File>(limit, compareBy<File> { it.sizeOrZero() })
        val visited = HashSet<String>()
        val stack = ArrayDeque<Pair<File, Int>>()
        storageRoots(context).forEach { stack.addLast(it to 0) }
        while (stack.isNotEmpty()) {
            val (dir, depth) = stack.removeLast()
            val key = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
            if (!visited.add(key)) continue
            val children = dir.listFiles() ?: continue
            for (child in children) {
                if (child.isDirectory) {
                    if (depth == 0 && child.name == "Android") continue
                    if (depth < 12) stack.addLast(child to depth + 1)
                } else if (child.isFile) {
                    val size = child.sizeOrZero()
                    if (size <= 0L) continue
                    if (largest.size < limit) {
                        largest.add(child)
                    } else if (size > (largest.peek()?.sizeOrZero() ?: 0L)) {
                        largest.poll()
                        largest.add(child)
                    }
                }
            }
        }
        return largest.sortedByDescending { it.sizeOrZero() }
    }

    private fun scanFolderCounts(context: Context, exts: Set<String>): Map<String, Int> {
        val counts = HashMap<String, Int>()
        val visited = HashSet<String>()
        val stack = ArrayDeque<Pair<File, Int>>()
        storageRoots(context).forEach { stack.addLast(it to 0) }
        while (stack.isNotEmpty()) {
            val (dir, depth) = stack.removeLast()
            // Canonical paths stop symbolic-link loops from being scanned twice or forever.
            val key = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
            if (!visited.add(key)) continue
            val children = dir.listFiles() ?: continue
            for (child in children) {
                if (child.isDirectory) {
                    if (depth == 0 && child.name == "Android") continue
                    if (depth < MAX_DEPTH) stack.addLast(child to depth + 1)
                } else if (child.extension.lowercase() in exts) {
                    counts[dir.absolutePath] = (counts[dir.absolutePath] ?: 0) + 1
                }
            }
        }
        return counts
    }

    private fun addWithAncestors(folder: String, out: MutableSet<String>) {
        var current: File? = File(folder)
        while (current != null && out.add(current.absolutePath)) {
            if (current.absolutePath == STORAGE_ROOT) break
            current = current.parentFile
        }
    }
}
