// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.storagecleaner

import android.content.Intent
import android.os.Bundle
import android.text.format.Formatter
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.wisso.wizefiles.R
import com.wisso.wizefiles.core.files.mime.MimeType
import com.wisso.wizefiles.core.files.mime.guessFromPath
import com.wisso.wizefiles.core.files.mime.iconRes
import com.wisso.wizefiles.data.recyclebin.RecycleBinManager
import com.wisso.wizefiles.feature.filebrowser.FileListActivity
import com.wisso.wizefiles.feature.filebrowser.OpenFileActivity
import com.wisso.wizefiles.feature.internalviewer.InternalOpenIntents
import com.wisso.wizefiles.feature.mediapreview.MediaPreviewItem
import com.wisso.wizefiles.storage.path.LocalAppPath
import com.wisso.wizefiles.util.extraPath
import java.io.File
import java.nio.file.Paths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Operational detail list for one analyzer category: rows open their
 * file/folder, checkboxes drive bulk deletion, and trash entries can be
 * restored or deleted permanently.
 */
class StorageAnalyzerDetailsActivity : AppCompatActivity() {

    private var categoryKey: String = ""
    private var isTrash: Boolean = false
    private val entries = mutableListOf<AnalyzerEntry>()
    private val selected = mutableSetOf<String>()

    private lateinit var totalText: TextView
    private lateinit var statusText: TextView
    private lateinit var container: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var selectAllButton: Button
    private lateinit var selectedText: TextView
    private lateinit var deleteButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        categoryKey = intent.getStringExtra(EXTRA_KEY).orEmpty()
        isTrash = categoryKey == StorageAnalyzerScans.KEY_TRASH
        title = intent.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() }
            ?: getString(R.string.storage_disk_map_title)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        setContentView(buildRoot())
        load()
    }

    private fun dp(value: Float) = (value * resources.displayMetrics.density).toInt()

    private fun buildRoot(): LinearLayout {
        totalText = TextView(this).apply {
            textSize = 15f
            paint.isFakeBoldText = true
            setTextColor(0xFF212121.toInt())
        }
        statusText = TextView(this).apply {
            text = "در حال اسکن…"
            textSize = 13f
            setTextColor(0xFF757575.toInt())
            setPadding(0, dp(6f), 0, 0)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(12f), dp(16f), dp(8f))
            addView(totalText)
            addView(statusText)
        }
        container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(4f), dp(12f), dp(12f))
        }
        val scroll = ScrollView(this).apply {
            addView(container)
        }
        selectAllButton = Button(this).apply {
            text = "انتخاب همه"
            isAllCaps = false
            setOnClickListener {
                if (selected.size == entries.size && entries.isNotEmpty()) {
                    selected.clear()
                } else {
                    selected.clear()
                    selected.addAll(entries.map { it.path })
                }
                render()
            }
        }
        selectedText = TextView(this).apply {
            textSize = 13f
            setTextColor(0xFF424242.toInt())
            gravity = Gravity.CENTER
        }
        deleteButton = Button(this).apply {
            text = "حذف انتخاب‌شده‌ها"
            isAllCaps = false
            setTextColor(0xFFD32F2F.toInt())
            setOnClickListener { confirmDelete() }
        }
        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xFFFFFFFF.toInt())
            setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
            addView(selectAllButton, LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(selectedText, LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(deleteButton, LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        bottomBar.isVisible = !isTrash
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFFF7F7F7.toInt())
            addView(header)
            addView(scroll, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(bottomBar)
        }
    }

    private fun load() {
        statusText.isVisible = true
        lifecycleScope.launch {
            val data = withContext(Dispatchers.IO) {
                StorageAnalyzerScans.loadCategory(this@StorageAnalyzerDetailsActivity, categoryKey)
            }
            if (isFinishing || isDestroyed) return@launch
            entries.clear()
            entries.addAll(data.entries)
            selected.clear()
            statusText.isVisible = false
            render()
        }
    }

    private fun render() {
        val totalBytes = entries.sumOf { it.size }
        totalText.text = "${entries.size} مورد • ${Formatter.formatFileSize(this, totalBytes)}"
        container.removeAllViews()
        if (entries.isEmpty()) {
            container.addView(TextView(this).apply {
                text = "موردی پیدا نشد."
                textSize = 14f
                setTextColor(0xFF757575.toInt())
                setPadding(0, dp(24f), 0, 0)
            })
            updateBottom()
            return
        }
        entries.forEach { entry -> container.addView(rowView(entry)) }
        updateBottom()
    }

    private fun updateBottom() {
        if (!::selectedText.isInitialized) return
        val chosen = entries.filter { it.path in selected }
        val chosenBytes = chosen.sumOf { it.size }
        selectedText.text = "${chosen.size} انتخاب • ${Formatter.formatFileSize(this, chosenBytes)}"
        deleteButton.isEnabled = chosen.isNotEmpty()
        selectAllButton.text =
            if (entries.isNotEmpty() && selected.size == entries.size) "لغو انتخاب همه" else "انتخاب همه"
    }

    private fun rowView(entry: AnalyzerEntry): LinearLayout {
        val subtitle = if (isTrash) {
            entry.subtitle ?: entry.path
        } else {
            entry.path
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
            background = selectableBg()
            addView(ImageView(this@StorageAnalyzerDetailsActivity).apply {
                setImageResource(
                    if (entry.isDirectory) R.drawable.ic_file_type_directory
                    else MimeType.guessFromPath(entry.name).iconRes
                )
            }, LinearLayout.LayoutParams(dp(38f), dp(38f)).apply { marginEnd = dp(10f) })
            addView(LinearLayout(this@StorageAnalyzerDetailsActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(this@StorageAnalyzerDetailsActivity).apply {
                    text = entry.name
                    textSize = 14f
                    setTextColor(0xFF212121.toInt())
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                addView(TextView(this@StorageAnalyzerDetailsActivity).apply {
                    text = subtitle
                    textSize = 11f
                    setTextColor(0xFF9E9E9E.toInt())
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            if (entry.size > 0L) {
                addView(TextView(this@StorageAnalyzerDetailsActivity).apply {
                    text = Formatter.formatFileSize(this@StorageAnalyzerDetailsActivity, entry.size)
                    textSize = 12f
                    setTextColor(0xFF1565C0.toInt())
                    setPadding(dp(8f), 0, dp(8f), 0)
                })
            }
            if (isTrash) {
                addView(ImageView(this@StorageAnalyzerDetailsActivity).apply {
                    setImageResource(R.drawable.ic_chevron_right_24dp)
                }, LinearLayout.LayoutParams(dp(18f), dp(18f)))
            } else {
                addView(CheckBox(this@StorageAnalyzerDetailsActivity).apply {
                    isChecked = entry.path in selected
                    setOnCheckedChangeListener { _, checked ->
                        if (checked) selected.add(entry.path) else selected.remove(entry.path)
                        updateBottom()
                    }
                })
            }
            setOnClickListener {
                if (isTrash) showTrashActions(entry) else openEntry(entry)
            }
        }
    }

    private fun openEntry(entry: AnalyzerEntry) {
        if (entry.isDirectory) {
            startActivity(
                Intent(this, FileListActivity::class.java)
                    .apply { extraPath = LocalAppPath(File(entry.path)) }
            )
            return
        }
        val mime = MimeType.guessFromPath(entry.name)
        val shown = runCatching {
            val intent = InternalOpenIntents.create(
                this, MediaPreviewItem(LocalAppPath(File(entry.path)), mime)
            )
            if (intent != null) {
                startActivity(intent)
                true
            } else {
                false
            }
        }.getOrDefault(false)
        if (shown) return
        val result = runCatching {
            startActivity(OpenFileActivity.createIntent(Paths.get(entry.path), mime))
        }
        if (result.isFailure) {
            Toast.makeText(this, "برنامه‌ای برای باز کردن این فایل یافت نشد", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showTrashActions(entry: AnalyzerEntry) {
        val entryPath = entry.trashEntryPath?.let { Paths.get(it) } ?: return
        val rootPath = entry.trashRoot?.let { Paths.get(it) } ?: return
        MaterialAlertDialogBuilder(this)
            .setTitle(entry.name)
            .setMessage(entry.subtitle ?: entry.path)
            .setPositiveButton("بازگردانی") { _, _ ->
                lifecycleScope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            RecycleBinManager.restore(entryPath, rootPath)
                        }.isSuccess
                    }
                    if (ok) {
                        entries.removeAll { it.trashEntryPath == entry.trashEntryPath }
                        render()
                    }
                    Toast.makeText(
                        this@StorageAnalyzerDetailsActivity,
                        if (ok) "بازگردانی شد" else "بازگردانی ناموفق بود",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .setNeutralButton("حذف دائمی") { _, _ ->
                lifecycleScope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            RecycleBinManager.deletePermanently(entryPath, rootPath)
                        }.isSuccess
                    }
                    if (ok) {
                        entries.removeAll { it.trashEntryPath == entry.trashEntryPath }
                        render()
                    }
                    Toast.makeText(
                        this@StorageAnalyzerDetailsActivity,
                        if (ok) "حذف شد" else "حذف ناموفق بود",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmDelete() {
        val chosen = entries.filter { it.path in selected }
        if (chosen.isEmpty()) return
        val bytes = chosen.sumOf { it.size }
        MaterialAlertDialogBuilder(this)
            .setTitle("حذف انتخاب‌شده‌ها")
            .setMessage(
                "${chosen.size} مورد به حجم ${Formatter.formatFileSize(this, bytes)} حذف شود؟ این عمل قابل بازگشت نیست."
            )
            .setPositiveButton("حذف") { _, _ -> deleteChosen(chosen) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun deleteChosen(chosen: List<AnalyzerEntry>) {
        lifecycleScope.launch {
            val donePaths = withContext(Dispatchers.IO) {
                val done = mutableSetOf<String>()
                chosen.forEach { entry ->
                    val ok = runCatching {
                        val file = File(entry.path)
                        if (file.isDirectory) file.deleteRecursively() else file.delete()
                    }.getOrDefault(false)
                    if (ok) done.add(entry.path)
                }
                done
            }
            val failed = chosen.size - donePaths.size
            entries.removeAll { it.path in donePaths }
            selected.removeAll(donePaths)
            render()
            val message = "حذف شد: ${donePaths.size} مورد" +
                if (failed > 0) " • ناموفق: $failed" else ""
            Toast.makeText(this@StorageAnalyzerDetailsActivity, message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun selectableBg(): android.graphics.drawable.Drawable? {
        val typed = TypedValue()
        if (!theme.resolveAttribute(
                android.R.attr.selectableItemBackground, typed, true
            ) || typed.resourceId == 0
        ) return null
        return resources.getDrawable(typed.resourceId, theme)
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    companion object {
        const val EXTRA_KEY = "analyzer.category"
        const val EXTRA_TITLE = "analyzer.title"
    }
}
