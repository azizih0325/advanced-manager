// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.filebrowser

import android.content.Intent
import android.os.Bundle
import android.os.Environment
import com.wisso.wizefiles.util.extraPath
import com.wisso.wizefiles.storage.path.toAppPathOrNull
import android.os.StatFs
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.wisso.wizefiles.BuildConfig
import com.wisso.wizefiles.R
import com.wisso.wizefiles.feature.about.AboutActivity
import com.wisso.wizefiles.feature.appmanager.AppManagerActivity
import com.wisso.wizefiles.feature.nearby.NearbyTransferActivity
import com.wisso.wizefiles.feature.share.LocalShareActivity
import com.wisso.wizefiles.feature.transfer.TransferCenterActivity
import com.wisso.wizefiles.settings.SettingsActivity
import com.wisso.wizefiles.storage.AddLanSmbServerActivity
import com.wisso.wizefiles.storage.StorageListActivity
import com.wisso.wizefiles.storagecleaner.StorageCleanerActivity
import com.wisso.wizefiles.storagecleaner.StorageDiskMapActivity
import java.io.File
import java.util.concurrent.Executors

class HomeDashboardActivity : AppCompatActivity() {
    private val ioExecutor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.layout_home_dashboard)

        val root = findViewById<View>(android.R.id.content)
        HomeDashboardBinder.bindStorageUsage(root)

        runCatching {
            val stat = StatFs(Environment.getExternalStorageDirectory().path)
            val total = stat.blockCountLong * stat.blockSizeLong
            val avail = stat.availableBlocksLong * stat.blockSizeLong
            val used = (total - avail).coerceAtLeast(0L)
            val pct = if (total > 0) ((used * 100) / total).toInt() else 0
            findViewById<TextView>(R.id.storagePercentBadge)?.text = "$pct%"
        }

        val openBrowser = View.OnClickListener {
            startActivity(Intent(this, FileListActivity::class.java))
        }

        findViewById<View>(R.id.homeMenuButton)?.setOnClickListener {
            startActivity(Intent(this, FileListActivity::class.java).putExtra("open_drawer", true))
        }
        findViewById<View>(R.id.homeSearchButton)?.setOnClickListener { showHomeSearchDialog() }
        findViewById<View>(R.id.cardInternalStorage)?.setOnClickListener(openBrowser)
        findViewById<View>(R.id.cardSpaceAnalyzer)?.setOnClickListener {
            startActivity(Intent(this, StorageDiskMapActivity::class.java))
        }
        findViewById<View>(R.id.catImages)?.setOnClickListener {
            openMediaFolders(MediaKinds.KIND_IMAGES)
        }
        findViewById<View>(R.id.catMovies)?.setOnClickListener {
            openMediaFolders(MediaKinds.KIND_MOVIES)
        }
        findViewById<View>(R.id.catDocuments)?.setOnClickListener {
            openMediaFolders(MediaKinds.KIND_DOCUMENTS)
        }
        findViewById<View>(R.id.catMusic)?.setOnClickListener {
            openMediaFolders(MediaKinds.KIND_MUSIC)
        }
        findViewById<View>(R.id.catApps)?.setOnClickListener {
            startActivity(Intent(this, AppManagerActivity::class.java))
        }
        findViewById<View>(R.id.toolCleaner)?.setOnClickListener {
            startActivity(Intent(this, StorageCleanerActivity::class.java))
        }
        findViewById<View>(R.id.toolCloud)?.setOnClickListener {
            startActivity(Intent(this, StorageListActivity::class.java))
        }
        findViewById<View>(R.id.toolCompressed)?.setOnClickListener {
            openMediaFolders(MediaKinds.KIND_ARCHIVES)
        }
        findViewById<View>(R.id.toolSender)?.setOnClickListener {
            startActivity(Intent(this, NearbyTransferActivity::class.java))
        }
        findViewById<View>(R.id.toolNoteEditor)?.setOnClickListener { showQuickNoteEditorDialog() }
        findViewById<View>(R.id.toolNetwork)?.setOnClickListener {
            startActivity(Intent(this, AddLanSmbServerActivity::class.java))
        }
        findViewById<View>(R.id.toolRecycleBin)?.setOnClickListener { showRecycleBinDialog() }
        findViewById<View>(R.id.toolDownloader)?.setOnClickListener {
            startActivity(Intent(this, TransferCenterActivity::class.java))
        }
        findViewById<View>(R.id.toolViewOnPc)?.setOnClickListener {
            startActivity(Intent(this, LocalShareActivity::class.java))
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                MaterialAlertDialogBuilder(this@HomeDashboardActivity)
                    .setTitle(R.string.file_list_exit_confirmation_title)
                    .setPositiveButton(android.R.string.ok) { _, _ -> finish() }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
        })
    }

    private fun showQuickNoteEditorDialog() {
        val notesDir = File(Environment.getExternalStorageDirectory(), "AdvancedManager/Notes")
        notesDir.mkdirs()
        val input = android.widget.EditText(this).apply {
            hint = "متن یادداشت خود را بنویسید…"
            minLines = 4
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
            setPadding(48, 32, 48, 32)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("ویرایشگر یادداشت")
            .setView(input)
            .setPositiveButton("ذخیره یادداشت") { _, _ ->
                val text = input.text?.toString().orEmpty()
                if (text.isBlank()) {
                    Toast.makeText(this, "یادداشت خالی است", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val fileName = "note_${System.currentTimeMillis()}.txt"
                val noteFile = File(notesDir, fileName)
                try {
                    noteFile.writeText(text)
                    Toast.makeText(this, "ذخیره شد: $fileName", Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {
                    Toast.makeText(this, "خطا در ذخیره یادداشت", Toast.LENGTH_SHORT).show()
                }
            }
            .setNeutralButton("یادداشت‌های ذخیره‌شده") { _, _ ->
                showCategoryList("یادداشت‌های ذخیره‌شده") {
                    notesDir.listFiles()
                        ?.filter { it.isFile && it.extension.lowercase() == "txt" }
                        ?.sortedByDescending { it.lastModified() }
                        ?.map { CategoryFileItem(it.absolutePath, it.name, "text/plain") }
                        ?: emptyList()
                }
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun showRecycleBinDialog() {
        val root = Environment.getExternalStorageDirectory()
        val trashDirs = listOf(
            File(root, ".trash"),
            File(root, ".recycle"),
            File(root, "AdvancedManager/.trash")
        )
        val trashFiles = trashDirs
            .filter { it.exists() && it.isDirectory && it.canRead() }
            .flatMap { it.listFiles()?.toList().orEmpty() }
            .sortedByDescending { it.lastModified() }

        if (trashFiles.isEmpty()) {
            MaterialAlertDialogBuilder(this)
                .setTitle("سطل بازیافت")
                .setMessage("سطل بازیافت خالی است.")
                .setPositiveButton("پاک‌سازی فضا") { _, _ ->
                    startActivity(Intent(this, StorageCleanerActivity::class.java))
                }
                .setNegativeButton(R.string.close, null)
                .show()
            return
        }

        val labels = trashFiles.map { it.name }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle("سطل بازیافت (${trashFiles.size})")
            .setItems(labels) { _, which ->
                val target = trashFiles[which]
                if (target.deleteRecursively()) {
                    Toast.makeText(this, "حذف دائم: ${target.name}", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "خطا در حذف ${target.name}", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun showHomeSearchDialog() {
        val input = android.widget.EditText(this).apply {
            hint = getString(R.string.search)
            setPadding(48, 32, 48, 32)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.search)
            .setView(input)
            .setPositiveButton(R.string.search) { _, _ ->
                val query = input.text?.toString()?.trim().orEmpty()
                if (query.isNotEmpty()) {
                    showCategoryList("${getString(R.string.search)}: $query") {
                        val matches = mutableListOf<CategoryFileItem>()
                        searchFilesRecursive(Environment.getExternalStorageDirectory(), query.lowercase(), matches, 5, 0)
                        matches
                    }
                }
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun searchFilesRecursive(
        dir: File,
        queryLower: String,
        out: MutableList<CategoryFileItem>,
        maxDepth: Int,
        depth: Int
    ) {
        if (depth > maxDepth || !dir.isDirectory || !dir.canRead() || out.size >= 100) return
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (out.size >= 100) return
            if (child.name.lowercase().contains(queryLower) && child.isFile) {
                out.add(CategoryFileItem(child.absolutePath, child.name, "*/*"))
            }
            if (child.isDirectory && !(child.name == "Android" && depth == 0)) {
                searchFilesRecursive(child, queryLower, out, maxDepth, depth + 1)
            }
        }
    }

    private fun formatEntryWithFolder(name: String, path: String): String {
        val parent = File(path).parent ?: return name
        val storageRoot = Environment.getExternalStorageDirectory().absolutePath
        val displayDir = if (parent.startsWith(storageRoot)) {
            "حافظه داخلی" + parent.removePrefix(storageRoot)
        } else {
            parent
        }
        return "$name\n📁 $displayDir"
    }

    private fun openMediaFolders(kind: String) {
        startActivity(MediaKinds.browserIntent(this, kind))
    }

    private fun showCategoryList(title: String, loader: () -> List<CategoryFileItem>) {
        ioExecutor.execute {
            val files = loader()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (files.isEmpty()) {
                    MaterialAlertDialogBuilder(this)
                        .setTitle(title)
                        .setMessage(R.string.empty_placeholder)
                        .setPositiveButton(android.R.string.ok, null)
                        .show()
                } else {
                    val labels = files.map { formatEntryWithFolder(it.name, it.path) }.toTypedArray()
                    MaterialAlertDialogBuilder(this)
                        .setTitle("$title (${files.size})")
                        .setItems(labels) { _, which -> openFileWithViewer(files[which].path, files[which].mimeType) }
                        .setNegativeButton(R.string.close, null)
                        .show()
                }
            }
        }
    }

    private fun openFileWithViewer(path: String, mimeType: String) {
        val result = runCatching {
            val uri = FileProvider.getUriForFile(this, BuildConfig.FILE_PROVIDER_AUTHORITY, File(path))
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(intent)
        }
        if (result.isFailure) {
            Toast.makeText(this, "برنامه‌ای برای باز کردن این فایل یافت نشد", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        ioExecutor.shutdownNow()
    }
}
