// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.tools

import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.text.format.Formatter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.wisso.wizefiles.data.recyclebin.RecycleBinManager
import com.wisso.wizefiles.feature.filebrowser.FileListActivity
import com.wisso.wizefiles.storage.path.LocalAppPath
import com.wisso.wizefiles.util.extraPath
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Largest-folders report: walks the internal storage bottom-up and lists the
 * biggest folders. Android/data and Android/obb are skipped on purpose —
 * those are per-app private caches already covered by the storage cleaner.
 * Tapping a folder opens it in the file manager.
 */
class FolderSizesActivity : AppCompatActivity() {

    private data class DirSize(val dir: File, val size: Long)

    private lateinit var statusView: TextView
    private lateinit var container: LinearLayout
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
            text = "بزرگ‌ترین پوشه‌ها"
            textSize = 20f
        })
        root.addView(TextView(this).apply {
            text = "حجم کل هر پوشه (همراه زیرپوشه‌ها) محاسبه می‌شود. پوشه‌های Android/data و Android/obb در این گزارش نیستند؛ کش برنامه‌ها در پاک‌سازی فضا مدیریت می‌شود."
            textSize = 13f
            setPadding(0, (6 * density).toInt(), 0, 0)
        })
        root.addView(Button(this).apply {
            text = "محاسبه حجم پوشه‌ها"
            textAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (12 * density).toInt() }
            setOnClickListener { scan() }
        })
        statusView = TextView(this).apply {
            textSize = 14f
            setPadding(0, padding, 0, 0)
        }
        root.addView(statusView)
        container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, padding, 0, 0)
        }
        root.addView(container)
        setContentView(ScrollView(this).apply { addView(root) })
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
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
        container.removeAllViews()
        statusView.text = "در حال محاسبهٔ حجم پوشه‌ها…"
        lifecycleScope.launch(Dispatchers.IO) {
            val root = Environment.getExternalStorageDirectory()
            val results = mutableListOf<DirSize>()
            val visited = HashSet<String>()
            val counter = AtomicInteger(0)
            fun measure(dir: File, depth: Int): Long {
                val key = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
                if (!visited.add(key)) return 0L
                if (counter.incrementAndGet() % 1000 == 0 && !isFinishing && !isDestroyed) {
                    val seen = counter.get()
                    runOnUiThread { statusView.text = "در حال محاسبه… $seen پوشه بررسی شد." }
                }
                val children = dir.listFiles() ?: return 0L
                var total = 0L
                for (child in children) {
                    if (child.isFile) {
                        total += runCatching { child.length() }.getOrDefault(0L)
                    } else if (child.isDirectory && !isSkippedDir(child, root)) {
                        total += if (depth < 10) {
                            measure(child, depth + 1)
                        } else {
                            child.listFiles()?.filter { it.isFile }
                                ?.sumOf { runCatching { it.length() }.getOrDefault(0L) } ?: 0L
                        }
                    }
                }
                results.add(DirSize(dir, total))
                return total
            }
            runCatching { measure(root, 0) }
            val top = results
                .filter { it.size > 0L && it.dir.absolutePath != root.absolutePath }
                .sortedByDescending { it.size }
                .take(40)
            withContext(Dispatchers.Main) {
                scanning = false
                render(top)
            }
        }
    }

    private fun render(top: List<DirSize>) {
        container.removeAllViews()
        if (top.isEmpty()) {
            statusView.text = "پوشه‌ای پیدا نشد."
            return
        }
        statusView.text = "بزرگ‌ترین پوشه‌ها (با لمس یک ردیف، پوشه باز می‌شود):"
        val density = resources.displayMetrics.density
        top.forEach { entry ->
            val row = TextView(this).apply {
                text = "${Formatter.formatFileSize(context, entry.size)}\n${entry.dir.absolutePath}"
                textSize = 13f
                setPadding(0, (10 * density).toInt(), 0, (10 * density).toInt())
                setOnClickListener {
                    startActivity(
                        Intent(this@FolderSizesActivity, FileListActivity::class.java)
                            .apply { extraPath = LocalAppPath(entry.dir) }
                    )
                }
            }
            container.addView(row)
        }
    }
}
