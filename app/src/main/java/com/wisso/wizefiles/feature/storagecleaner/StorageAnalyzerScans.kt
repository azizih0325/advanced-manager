// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.storagecleaner

import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import com.wisso.wizefiles.data.recyclebin.RecycleBinManager
import java.io.File

/** One row shown by the storage analyzer (scan screen previews and details). */
data class AnalyzerEntry(
    val path: String,
    val name: String,
    val size: Long,
    val isDirectory: Boolean,
    val modifiedMillis: Long = 0L,
    val subtitle: String? = null,
    val trashEntryPath: String? = null,
    val trashRoot: String? = null
)

/** One ES-style analyzer category with its scanned entries. */
data class AnalyzerCategoryData(
    val key: String,
    val title: String,
    val description: String,
    val totalBytes: Long,
    val entries: List<AnalyzerEntry>,
    val showTotal: Boolean = true
)

/** In-memory result of the last analyzer scan, shared with the details screen. */
object StorageAnalyzerSession {
    @Volatile
    var categories: Map<String, AnalyzerCategoryData>? = null

    @Volatile
    var composition: List<StorageCompositionSummary> = emptyList()
}

/**
 * Scan steps behind the storage analyzer. Large/junk/duplicate data comes
 * from the existing cleaner repository; recent files, top-level folders,
 * app folders and trash are lightweight scans of their own.
 */
object StorageAnalyzerScans {

    const val KEY_ALL = "all"
    const val KEY_RECENT = "recent"
    const val KEY_JUNK = "junk"
    const val KEY_DUPLICATES = "duplicates"
    const val KEY_LARGE = "large"
    const val KEY_APP_FOLDERS = "appfolders"
    const val KEY_TRASH = "trash"

    suspend fun analyzeCore(context: Context): StorageAnalysisResult = runCatching {
        StorageAnalysisRepository(context.applicationContext)
            .analyze(ScanFilters(maxFilesToHash = 2000), emptySet())
    }.getOrElse {
        StorageAnalysisResult(
            compositionCategories = emptyList(),
            recommendations = emptyList(),
            progress = ScanProgress(0, 0, "", true),
            missingCapabilities = emptyList()
        )
    }

    fun buildCategories(
        large: List<AnalyzerEntry>,
        junk: List<AnalyzerEntry>,
        duplicates: List<AnalyzerEntry>,
        recent: List<AnalyzerEntry>,
        all: List<AnalyzerEntry>,
        appFolders: List<AnalyzerEntry>,
        trash: List<AnalyzerEntry>
    ): Map<String, AnalyzerCategoryData> = mapOf(
        KEY_ALL to AnalyzerCategoryData(
            KEY_ALL,
            "همه فایل‌ها",
            "همهٔ فایل‌ها مطابق با مقدار فضایی که اشغال می‌کنند در لیست قرار می‌گیرند. می‌توانید جزئیات را مشاهده کرده و فایل‌ها را در صورت لزوم حذف کنید.",
            all.sumOf { it.size },
            all
        ),
        KEY_RECENT to AnalyzerCategoryData(
            KEY_RECENT,
            "فایل‌های ایجاد شده اخیر",
            "",
            recent.sumOf { it.size },
            recent
        ),
        KEY_JUNK to AnalyzerCategoryData(
            KEY_JUNK,
            "فایل‌های بی‌مصرف",
            "فایل‌های موقتی (tmp.) و فایل‌های گزارش (log.) ایجاد شده توسط برنامه‌های شما و فایل‌ها و پوشه‌های خالی را پیشنهاد به حذف می‌کند.",
            junk.sumOf { it.size },
            junk
        ),
        KEY_DUPLICATES to AnalyzerCategoryData(
            KEY_DUPLICATES,
            "فایل‌های تکراری",
            "فایل‌های یکسان در دایرکتوری‌های مختلف. می‌توانید فایل‌های تکراری را حذف کنید تا فضای دستگاهتان خالی شود.",
            duplicates.sumOf { it.size },
            duplicates
        ),
        KEY_LARGE to AnalyzerCategoryData(
            KEY_LARGE,
            "فایل‌های بزرگ",
            "",
            large.sumOf { it.size },
            large
        ),
        KEY_APP_FOLDERS to AnalyzerCategoryData(
            KEY_APP_FOLDERS,
            "پوشه برنامه مربوطه",
            "همه پوشه‌های ایجاد شده توسط برنامه‌ها لیست می‌شوند. می‌توانید پوشه‌های دستی محتوای غیرضروری را حذف کنید.",
            appFolders.sumOf { it.size },
            appFolders,
            showTotal = false
        ),
        KEY_TRASH to AnalyzerCategoryData(
            KEY_TRASH,
            "فایل‌های سطل زباله",
            "فایل‌هایی که به سطل زبالهٔ برنامه منتقل شده‌اند و هنوز قابل بازیابی هستند.",
            trash.sumOf { it.size },
            trash
        )
    )

    fun largeEntries(result: StorageAnalysisResult): List<AnalyzerEntry> =
        result.recommendations
            .filter { it.type == RecommendationType.LARGE_FILE && it.path != null }
            .map { rec ->
                val path = rec.path!!
                AnalyzerEntry(
                    path = path,
                    name = File(path).name,
                    size = rec.reclaimableBytes,
                    isDirectory = false,
                    modifiedMillis = runCatching { File(path).lastModified() }.getOrDefault(0L)
                )
            }
            .sortedByDescending { it.size }

    fun junkEntries(result: StorageAnalysisResult): List<AnalyzerEntry> =
        result.recommendations
            .filter { it.type == RecommendationType.JUNK && it.path != null }
            .map { rec ->
                val path = rec.path!!
                AnalyzerEntry(
                    path = path,
                    name = File(path).name,
                    size = rec.reclaimableBytes,
                    isDirectory = runCatching { File(path).isDirectory }.getOrDefault(false),
                    modifiedMillis = runCatching { File(path).lastModified() }.getOrDefault(0L)
                )
            }
            .distinctBy { it.path }
            .sortedByDescending { it.size }

    fun duplicateEntries(result: StorageAnalysisResult): List<AnalyzerEntry> {
        val dupTypes = setOf(
            RecommendationType.DUPLICATE,
            RecommendationType.DUPLICATE_FILES,
            RecommendationType.DUPLICATE_MEDIA
        )
        return result.recommendations
            .filter { it.type in dupTypes }
            .flatMap { rec ->
                val group = rec.duplicateGroup ?: return@flatMap emptyList()
                group.candidates
                    .filter { it.path != group.keepCandidatePath }
                    .map { candidate ->
                        AnalyzerEntry(
                            path = candidate.path,
                            name = File(candidate.path).name,
                            size = candidate.size,
                            isDirectory = false,
                            modifiedMillis = candidate.modifiedTimeMillis
                        )
                    }
            }
            .distinctBy { it.path }
            .sortedByDescending { it.size }
    }

    /** Files created/modified in the last 7 days, newest first (MediaStore). */
    fun scanRecent(context: Context): List<AnalyzerEntry> {
        val entries = mutableListOf<AnalyzerEntry>()
        val cutoffSec = (System.currentTimeMillis() - 7L * 24L * 60L * 60L * 1000L) / 1000L
        runCatching {
            context.contentResolver.query(
                MediaStore.Files.getContentUri("external"),
                arrayOf(
                    MediaStore.MediaColumns.DATA,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATE_MODIFIED
                ),
                "${MediaStore.MediaColumns.DATE_MODIFIED} >= ?",
                arrayOf(cutoffSec.toString()),
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATA)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
                while (cursor.moveToNext() && entries.size < 300) {
                    val path = cursor.getString(dataCol) ?: continue
                    val file = File(path)
                    if (!runCatching { file.isFile }.getOrDefault(false)) continue
                    val name = cursor.getString(nameCol) ?: file.name
                    val size = cursor.getLong(sizeCol)
                        .takeIf { it > 0L }
                        ?: runCatching { file.length() }.getOrDefault(0L)
                    entries += AnalyzerEntry(
                        path = path,
                        name = name,
                        size = size,
                        isDirectory = false,
                        modifiedMillis = cursor.getLong(dateCol) * 1000L
                    )
                }
            }
        }
        return entries
    }

    /** Immediate children of internal storage with their total sizes. */
    fun scanTopLevelFolders(): List<AnalyzerEntry> {
        val root = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
            ?: return emptyList()
        val children = runCatching { root.listFiles() }.getOrNull().orEmpty()
        return children
            .map { child ->
                val isDir = runCatching { child.isDirectory }.getOrDefault(false)
                AnalyzerEntry(
                    path = child.absolutePath,
                    name = child.name,
                    size = if (isDir) {
                        measureDir(child, maxDepth = 10) { dir -> isExcludedTopDir(dir, root) }
                    } else {
                        runCatching { child.length() }.getOrDefault(0L)
                    },
                    isDirectory = isDir
                )
            }
            .sortedByDescending { it.size }
            .take(60)
    }

    /** Per-app folders under Android/data with best-effort sizes. */
    fun scanAppFolders(context: Context): List<AnalyzerEntry> {
        val root = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
            ?: return emptyList()
        val dataDir = File(root, "Android/data")
        val packageDirs = runCatching { dataDir.listFiles() }.getOrNull().orEmpty()
            .filter { runCatching { it.isDirectory }.getOrDefault(false) }
        val pm = context.packageManager
        return packageDirs
            .map { dir ->
                val pkg = dir.name
                val label = runCatching {
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                }.getOrDefault(pkg)
                AnalyzerEntry(
                    path = dir.absolutePath,
                    name = label,
                    size = measureDir(dir, maxDepth = 3) { false },
                    isDirectory = true,
                    subtitle = pkg
                )
            }
            .sortedWith(compareByDescending<AnalyzerEntry> { it.size }.thenBy { it.name })
            .take(100)
    }

    /** Current recycle-bin contents from both bin roots. */
    fun scanTrash(): List<AnalyzerEntry> {
        val roots = listOf(
            RecycleBinManager.recycleBinRootPath,
            RecycleBinManager.legacyRecycleBinRootPath
        )
        return roots
            .flatMap { root ->
                runCatching { RecycleBinManager.listEntries(root) }.getOrDefault(emptyList())
                    .map { entry ->
                        AnalyzerEntry(
                            path = entry.metadata.originalPath,
                            name = entry.metadata.displayName,
                            size = entrySize(entry.path.toFile()),
                            isDirectory = entry.metadata.isDirectory,
                            modifiedMillis = entry.metadata.deletedAtMillis,
                            subtitle = entry.metadata.originalPath,
                            trashEntryPath = entry.path.toString(),
                            trashRoot = root.toString()
                        )
                    }
            }
            .sortedByDescending { it.modifiedMillis }
    }

    /** Load one category: session cache first, otherwise scan just that category. */
    suspend fun loadCategory(context: Context, key: String): AnalyzerCategoryData {
        StorageAnalyzerSession.categories?.get(key)?.let { return it }
        val empty = { k: String -> AnalyzerCategoryData(k, k, "", 0L, emptyList()) }
        val cats = when (key) {
            KEY_LARGE, KEY_JUNK, KEY_DUPLICATES -> {
                val core = analyzeCore(context)
                buildCategories(
                    largeEntries(core), junkEntries(core), duplicateEntries(core),
                    emptyList(), emptyList(), emptyList(), emptyList()
                )
            }
            KEY_RECENT -> buildCategories(
                emptyList(), emptyList(), emptyList(), scanRecent(context),
                emptyList(), emptyList(), emptyList()
            )
            KEY_ALL -> buildCategories(
                emptyList(), emptyList(), emptyList(), emptyList(),
                scanTopLevelFolders(), emptyList(), emptyList()
            )
            KEY_APP_FOLDERS -> buildCategories(
                emptyList(), emptyList(), emptyList(), emptyList(),
                emptyList(), scanAppFolders(context), emptyList()
            )
            KEY_TRASH -> buildCategories(
                emptyList(), emptyList(), emptyList(), emptyList(),
                emptyList(), emptyList(), scanTrash()
            )
            else -> return empty(key)
        }
        return cats[key] ?: empty(key)
    }

    private fun entrySize(file: File): Long = runCatching {
        if (file.isDirectory) {
            file.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        } else {
            file.length()
        }
    }.getOrDefault(0L)

    private fun isExcludedTopDir(dir: File, root: File): Boolean {
        val path = dir.absolutePath
        if (path == File(root, "Android/data").absolutePath) return true
        if (path == File(root, "Android/obb").absolutePath) return true
        if (path == File(root, "Android/media").absolutePath) return true
        val recycleRoots = listOf(
            runCatching { RecycleBinManager.recycleBinRootPath.toFile().absolutePath }.getOrNull(),
            runCatching { RecycleBinManager.legacyRecycleBinRootPath.toFile().absolutePath }.getOrNull()
        ).filterNotNull()
        return recycleRoots.any { path == it || path.startsWith("$it/") }
    }

    private fun measureDir(rootDir: File, maxDepth: Int, skip: (File) -> Boolean): Long {
        var total = 0L
        val visited = HashSet<String>()
        val stack = ArrayDeque<Pair<File, Int>>()
        stack.add(rootDir to 0)
        while (stack.isNotEmpty()) {
            val (dir, depth) = stack.removeLast()
            val key = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
            if (!visited.add(key)) continue
            if (skip(dir)) continue
            val children = runCatching { dir.listFiles() }.getOrNull().orEmpty()
            for (child in children) {
                val isDir = runCatching { child.isDirectory }.getOrDefault(false)
                if (!isDir) {
                    total += runCatching { child.length() }.getOrDefault(0L)
                } else if (depth < maxDepth) {
                    stack.add(child to depth + 1)
                } else {
                    // Beyond depth cap: count only direct files of this child.
                    val direct = runCatching { child.listFiles() }.getOrNull().orEmpty()
                    total += direct
                        .filter { runCatching { it.isFile }.getOrDefault(false) }
                        .sumOf { runCatching { it.length() }.getOrDefault(0L) }
                }
            }
        }
        return total
    }
}
