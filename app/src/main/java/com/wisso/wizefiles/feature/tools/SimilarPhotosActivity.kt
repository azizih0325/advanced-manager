// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.tools

import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.text.format.Formatter
import android.view.Gravity
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import coil.load
import com.wisso.wizefiles.data.recyclebin.RecycleBinManager
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Near-duplicate photo finder using a perceptual dHash. Exact duplicates are
 * already handled by the storage cleaner's recommendation engine; this tool
 * groups photos that merely look alike (crops, re-compressions) so the user
 * can keep the best copy and send the rest to the recycle bin.
 */
class SimilarPhotosActivity : AppCompatActivity() {

    private data class PhotoItem(val path: String, val size: Long, val hash: Long)
    private data class Group(val items: MutableList<PhotoItem>)

    private lateinit var statusView: TextView
    private lateinit var groupsContainer: LinearLayout
    private lateinit var deleteButton: Button
    private val groups = mutableListOf<Group>()
    private val deleteSelectedPaths = mutableSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val density = resources.displayMetrics.density
        val padding = (16 * density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }
        root.addView(TextView(this).apply {
            text = "عکس‌های مشابه"
            textSize = 20f
        })
        root.addView(actionButton("اسکن عکس‌ها") { scan() })
        statusView = TextView(this).apply {
            textSize = 14f
            setPadding(0, padding, 0, 0)
        }
        root.addView(statusView)
        deleteButton = actionButton("انتقال انتخاب‌شده‌ها به سطل زباله") { deleteSelected() }
            .apply { visibility = android.view.View.GONE }
        root.addView(deleteButton)
        groupsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, padding, 0, 0)
        }
        root.addView(groupsContainer)
        setContentView(ScrollView(this).apply { addView(root) })
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun actionButton(label: String, onClick: () -> Unit): Button {
        val density = resources.displayMetrics.density
        return Button(this).apply {
            text = label
            textAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (12 * density).toInt() }
            setOnClickListener { onClick() }
        }
    }

    private fun scan() {
        statusView.text = "در حال اسکن عکس‌ها…"
        groupsContainer.removeAllViews()
        groups.clear()
        deleteSelectedPaths.clear()
        deleteButton.visibility = android.view.View.GONE
        lifecycleScope.launch(Dispatchers.IO) {
            val items = mutableListOf<PhotoItem>()
            runCatching {
                contentResolver.query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.SIZE),
                    null,
                    null,
                    "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
                )?.use { cursor ->
                    val dataCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATA)
                    val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                    var processed = 0
                    while (cursor.moveToNext() && items.size < 2500) {
                        val path = cursor.getString(dataCol) ?: continue
                        val file = File(path)
                        if (!file.isFile) continue
                        val hash = computeDHash(file) ?: continue
                        items.add(
                            PhotoItem(
                                path,
                                runCatching { cursor.getLong(sizeCol) }.getOrDefault(file.length()),
                                hash
                            )
                        )
                        processed++
                        if (processed % 200 == 0) {
                            val count = items.size
                            withContext(Dispatchers.Main) {
                                statusView.text = "در حال بررسی… $count عکس خوانده شد."
                            }
                        }
                    }
                }
            }
            val found = groupSimilar(items)
            withContext(Dispatchers.Main) {
                groups.addAll(found)
                renderGroups()
                statusView.text = if (found.isEmpty()) {
                    "عکس مشابهی پیدا نشد (از ${items.size} عکس بررسی‌شده)."
                } else {
                    "${found.size} گروه مشابه از ${items.size} عکس پیدا شد. بزرگ‌ترین نسخه هر گروه پیش‌فرض نگه داشته می‌شود."
                }
            }
        }
    }

    private fun computeDHash(file: File): Long? {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        var w = bounds.outWidth
        var h = bounds.outHeight
        while (kotlin.math.max(w, h) > 96) {
            w /= 2
            h /= 2
            sample *= 2
        }
        val options = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = android.graphics.BitmapFactory.decodeFile(file.absolutePath, options) ?: return null
        return try {
            val scaled = android.graphics.Bitmap.createScaledBitmap(decoded, 9, 8, true)
            val pixels = IntArray(9 * 8)
            scaled.getPixels(pixels, 0, 9, 0, 0, 9, 8)
            if (scaled !== decoded) scaled.recycle()
            var hash = 0L
            for (row in 0 until 8) {
                for (col in 0 until 8) {
                    val left = luminance(pixels[row * 9 + col])
                    val right = luminance(pixels[row * 9 + col + 1])
                    hash = (hash shl 1) or if (left > right) 1L else 0L
                }
            }
            hash
        } finally {
            decoded.recycle()
        }
    }

    private fun luminance(argb: Int): Int {
        val r = android.graphics.Color.red(argb)
        val g = android.graphics.Color.green(argb)
        val b = android.graphics.Color.blue(argb)
        return (r * 299 + g * 587 + b * 114) / 1000
    }

    private fun groupSimilar(items: List<PhotoItem>): List<Group> {
        if (items.isEmpty()) return emptyList()
        val parent = IntArray(items.size) { it }
        fun find(x: Int): Int {
            var root = x
            while (parent[root] != root) root = parent[root]
            var cur = x
            while (parent[cur] != root) {
                val next = parent[cur]
                parent[cur] = root
                cur = next
            }
            return root
        }
        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[rb] = ra
        }
        for (i in items.indices) {
            for (j in i + 1 until items.size) {
                val distance = java.lang.Long.bitCount(items[i].hash xor items[j].hash)
                if (distance <= 8) union(i, j)
            }
        }
        val byRoot = linkedMapOf<Int, MutableList<PhotoItem>>()
        items.forEachIndexed { index, item ->
            byRoot.getOrPut(find(index)) { mutableListOf() }.add(item)
        }
        return byRoot.values
            .filter { it.size >= 2 }
            .map { list -> Group(list.sortedByDescending { it.size }.toMutableList()) }
            .sortedByDescending { group -> group.items.sumOf { it.size } }
            .take(60)
    }

    private fun renderGroups() {
        groupsContainer.removeAllViews()
        val density = resources.displayMetrics.density
        groups.forEachIndexed { groupIndex, group ->
            val totalSize = group.items.sumOf { it.size }
            groupsContainer.addView(TextView(this).apply {
                text = "گروه ${groupIndex + 1}: ${group.items.size} عکس مشابه • " +
                    Formatter.formatFileSize(context, totalSize)
                textSize = 15f
                setPadding(0, (16 * density).toInt(), 0, (6 * density).toInt())
            })
            group.items.forEachIndexed { itemIndex, item ->
                val file = File(item.path)
                val isKeeper = itemIndex == 0
                if (!isKeeper) deleteSelectedPaths.add(item.path)
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val thumb = ImageView(this).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        (56 * density).toInt(), (56 * density).toInt()
                    )
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    load(file)
                }
                row.addView(thumb)
                val checkBox = CheckBox(this).apply {
                    isChecked = !isKeeper
                    text = "${file.name}\n" +
                        Formatter.formatFileSize(context, item.size) +
                        if (isKeeper) " (نگه‌داشته می‌شود)" else ""
                    setOnCheckedChangeListener { _, checked ->
                        if (checked) {
                            deleteSelectedPaths.add(item.path)
                        } else {
                            deleteSelectedPaths.remove(item.path)
                        }
                        updateDeleteButton()
                    }
                }
                row.addView(checkBox)
                groupsContainer.addView(row)
            }
        }
        updateDeleteButton()
    }

    private fun updateDeleteButton() {
        val count = deleteSelectedPaths.size
        deleteButton.visibility = if (count > 0) android.view.View.VISIBLE else android.view.View.GONE
        deleteButton.text = "انتقال $count فایل انتخاب‌شده به سطل زباله"
    }

    private fun deleteSelected() {
        val paths = deleteSelectedPaths.toList()
        if (paths.isEmpty()) return
        statusView.text = "در حال انتقال ${paths.size} فایل به سطل زباله…"
        lifecycleScope.launch(Dispatchers.IO) {
            var moved = 0
            paths.forEach { path ->
                runCatching {
                    val file = File(path)
                    if (file.exists()) {
                        RecycleBinManager.moveToRecycleBin(file.toPath())
                        moved++
                    }
                }
            }
            withContext(Dispatchers.Main) {
                Toast.makeText(
                    this@SimilarPhotosActivity,
                    "$moved فایل به سطل زباله منتقل شد.",
                    Toast.LENGTH_SHORT
                ).show()
                scan()
            }
        }
    }
}
