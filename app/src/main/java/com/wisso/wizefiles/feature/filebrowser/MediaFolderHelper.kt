// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.filebrowser

import android.content.Context
import android.os.Environment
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
    fun findMatchingFolderCounts(context: Context, exts: Set<String>): Map<String, Int> =
        scanFolderCounts(context, exts)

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
        return roots.filter { it.isDirectory && it.canRead() }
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
                    if (depth < MAX_DEPTH && child.canRead()) stack.addLast(child to depth + 1)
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
