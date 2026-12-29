// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.tools

import android.os.Bundle
import android.os.Environment
import android.text.format.Formatter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.wisso.wizefiles.data.recyclebin.RecycleBinManager
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Deep clean: findseffectively empty folders (folders containing no files at
 * all, only empty sub-folders), zero-byte files and screenshots older than
 * 30 days. Empty/zero-byte items are deleted directly; old screenshots go to
 * the recycle bin so they can still be restored.
 */
class DeepCleanActivity : AppCompatActivity() {

    private lateinit var statusView: TextView
    private lateinit var emptyInfo: TextView
    private lateinit var zeroInfo: TextView
    private lateinit var screenshotsInfo: TextView
    private lateinit var emptyButton: Button
    private lateinit var zeroButton: Button
    private lateinit var screenshotsButton: Button

    private val emptyDirs = mutableListOf<File>()
    private val zeroFiles = mutableListOf<File>()
    private val oldScreenshots = mutableListOf<File>()
    private var scanning = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val density = resources.displayMetrics.density
        val padding = (16 * density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }
        root.addView(TextView(this).apply {
            text = "پاک‌سازی عمیق"
            textSize = 20f
        })
        root.addView(actionButton("اسکن") { scan() })
        statusView = TextView(this).apply {
            textSize = 14f
            setPadding(0, padding, 0, 0)
        }
        root.addView(statusView)
        emptyInfo = sectionInfo(root, "پوشه‌های خالی")
        emptyButton = actionButton("حذف پوشه‌های خالی") { deleteEmptyDirs() }
            .apply { isEnabled = false }
        root.addView(emptyButton)
        zeroInfo = sectionInfo(root, "فایل‌های صفر بایتی")
        zeroButton = actionButton("حذف فایل‌های صفر بایتی") { deleteZeroFiles() }
            .apply { isEnabled = false }
        root.addView(zeroButton)
        screenshotsInfo = sectionInfo(root, "اسکرین‌شات‌های قدیمی‌تر از ۳۰ روز")
        screenshotsButton = actionButton("انتقال اسکرین‌شات‌ها به سطل زباله") { recycleScreenshots() }
            .apply { isEnabled = false }
        root.addView(screenshotsButton)
        setContentView(ScrollView(this).apply { addView(root) })
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun sectionInfo(root: LinearLayout, title: String): TextView {
        val density = resources.displayMetrics.density
        val titleView = TextView(this).apply {
            text = title
            textSize = 16f
            setPadding(0, (18 * density).toInt(), 0, 0)
        }
        root.addView(titleView)
        return TextView(this).apply {
            text = "هنوز اسکن نشده است."
            textSize = 14f
            setPadding(0, (4 * density).toInt(), 0, 0)
        }.also { root.addView(it) }
    }

    private fun actionButton(label: String, onClick: () -> Unit): Button {
        val density = resources.displayMetrics.density
        return Button(this).apply {
            text = label
            textAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (10 * density).toInt() }
            setOnClickListener { onClick() }
        }
    }

    private fun isSkippedDir(dir: File, root: File): Boolean {
        val path = dir.absolutePath
        if (path == File(root, "Android/data").absolutePath) return true
        if (path == File(root, "Android/obb").absolutePath) return true
        val recycleRoot = runCatching { RecycleBinManager.recycleBinRootPath.toFile().absolutePath }
            .getOrNull()
        if (recycleRoot != null && (path == recycleRoot || path.startsWith("$recycleRoot/"))) return true
        return false
    }

    private fun scan() {
        if (scanning) return
        scanning = true
        statusView.text = "در حال اسکن فضای ذخیره‌سازی…"
        emptyDirs.clear()
        zeroFiles.clear()
        oldScreenshots.clear()
        emptyInfo.text = "در حال بررسی…"
        zeroInfo.text = "در حال بررسی…"
        screenshotsInfo.text = "در حال بررسی…"
        lifecycleScope.launch(Dispatchers.IO) {
            val root = Environment.getExternalStorageDirectory()
            val visited = HashSet<String>()
            scanDir(root, root, 0, visited)
            val cutoff = System.currentTimeMillis() - 30L * 24L * 60L * 60L * 1000L
            listOf(
                File(root, "Pictures/Screenshots"),
                File(root, "DCIM/Screenshots")
            ).forEach { dir ->
                dir.listFiles()?.forEach { file ->
                    if (file.isFile && file.lastModified() < cutoff) {
                        oldScreenshots.add(file)
                    }
                }
            }
            withContext(Dispatchers.Main) {
                scanning = false
                statusView.text = "اسکن تمام شد."
                emptyInfo.text = "تعداد: ${emptyDirs.size}"
                zeroInfo.text = "تعداد: ${zeroFiles.size}"
                val shotBytes = oldScreenshots.sumOf { runCatching { it.length() }.getOrDefault(0L) }
                screenshotsInfo.text = "تعداد: ${oldScreenshots.size} • حجم: " +
                    Formatter.formatFileSize(this@DeepCleanActivity, shotBytes)
                emptyButton.isEnabled = emptyDirs.isNotEmpty()
                zeroButton.isEnabled = zeroFiles.isNotEmpty()
                screenshotsButton.isEnabled = oldScreenshots.isNotEmpty()
            }
        }
    }

    /** Returns true when [dir] contains no files anywhere below it. */
    private fun scanDir(dir: File, root: File, depth: Int, visited: MutableSet<String>): Boolean {
        val key = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
        if (!visited.add(key)) return false
        val children = dir.listFiles() ?: return false
        var hasFile = false
        for (child in children) {
            if (child.isDirectory) {
                if (isSkippedDir(child, root)) {
                    hasFile = true
                } else if (depth < 12 && !scanDir(child, root, depth + 1, visited)) {
                    hasFile = true
                } else if (depth >= 12) {
                    hasFile = true
                }
            } else if (child.isFile) {
                hasFile = true
                if (runCatching { child.length() }.getOrDefault(-1L) == 0L) {
                    zeroFiles.add(child)
                }
            }
        }
        if (!hasFile && dir.absolutePath != root.absolutePath) {
            emptyDirs.add(dir)
        }
        return !hasFile
    }

    private fun deleteEmptyDirs() {
        val targets = emptyDirs.sortedByDescending { it.absolutePath.length }
        statusView.text = "در حال حذف ${targets.size} پوشهٔ خالی…"
        lifecycleScope.launch(Dispatchers.IO) {
            var removed = 0
            targets.forEach { dir -> if (runCatching { dir.deleteRecursively() }.getOrDefault(false)) removed++ }
            withContext(Dispatchers.Main) {
                Toast.makeText(this@DeepCleanActivity, "$removed پوشه حذف شد.", Toast.LENGTH_SHORT).show()
                scan()
            }
        }
    }

    private fun deleteZeroFiles() {
        val targets = zeroFiles.toList()
        statusView.text = "در حال حذف ${targets.size} فایل صفر بایتی…"
        lifecycleScope.launch(Dispatchers.IO) {
            var removed = 0
            targets.forEach { file -> if (runCatching { file.delete() }.getOrDefault(false)) removed++ }
            withContext(Dispatchers.Main) {
                Toast.makeText(this@DeepCleanActivity, "$removed فایل حذف شد.", Toast.LENGTH_SHORT).show()
                scan()
            }
        }
    }

    private fun recycleScreenshots() {
        val targets = oldScreenshots.toList()
        statusView.text = "در حال انتقال ${targets.size} اسکرین‌شات به سطل زباله…"
        lifecycleScope.launch(Dispatchers.IO) {
            var moved = 0
            targets.forEach { file ->
                if (runCatching { RecycleBinManager.moveToRecycleBin(file.toPath()) }.isSuccess) moved++
            }
            withContext(Dispatchers.Main) {
                Toast.makeText(
                    this@DeepCleanActivity,
                    "$moved اسکرین‌شات به سطل زباله منتقل شد.",
                    Toast.LENGTH_SHORT
                ).show()
                scan()
            }
        }
    }
}
