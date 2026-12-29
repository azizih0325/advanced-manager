// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.storagecleaner

import android.os.Bundle
import android.text.format.Formatter
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import com.wisso.wizefiles.R
import com.wisso.wizefiles.feature.filebrowser.HomeDashboardBinder
import android.content.Intent
import android.widget.LinearLayout
import android.widget.TextView
import com.wisso.wizefiles.feature.filebrowser.FileListActivity
import com.wisso.wizefiles.feature.filebrowser.MediaFolderHelper
import com.wisso.wizefiles.storage.path.LocalAppPath
import com.wisso.wizefiles.util.extraPath
import com.wisso.wizefiles.databinding.ActivityStorageDiskMapBinding
import java.text.DateFormat
import java.util.Date

class StorageDiskMapActivity : AppCompatActivity() {
    private lateinit var binding: ActivityStorageDiskMapBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityStorageDiskMapBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBarInsets()
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        title = getString(R.string.storage_disk_map_title)
        renderUsageRing()
        renderCachedAnalysis(StorageCleanerCacheStore(this).load())
        loadLargestFiles()
        loadStorageChart()
    }

    private fun renderUsageRing() {
        // Same shared snapshot and rounding as the home-screen percentages.
        val usage = HomeDashboardBinder.currentStorageUsage() ?: return
        binding.storageUsageRing.setUsage(
            usage.fraction,
            "${usage.percent}%",
            getString(
                R.string.storage_usage_used_of_total,
                Formatter.formatFileSize(this, usage.usedBytes),
                Formatter.formatFileSize(this, usage.totalBytes)
            )
        )
    }

    private fun renderCachedAnalysis(cached: CachedStorageAnalysis?) {
        val categories = cached?.analysis?.compositionCategories.orEmpty().filter { it.bytes > 0L }
        val hasData = categories.isNotEmpty()
        binding.diskMapDetails.isVisible = hasData
        binding.diskMapEmptyText.isVisible = !hasData
        if (!hasData) return

        val analyzedBytes = categories.sumOf { it.bytes }
        val totalBytes = cached?.analysis?.totalStorageBytes ?: 0L
        binding.diskMapSummaryText.text = if (totalBytes > 0L) {
            getString(
                R.string.storage_disk_map_analyzed_of_total,
                Formatter.formatFileSize(this, analyzedBytes),
                Formatter.formatFileSize(this, totalBytes)
            )
        } else {
            getString(
                R.string.storage_disk_map_analyzed,
                Formatter.formatFileSize(this, analyzedBytes)
            )
        }
        binding.diskMapLastScanText.text = getString(
            R.string.storage_disk_map_last_scan,
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                .format(Date(cached!!.lastUpdatedMillis))
        )

        binding.storageTreemap.setEntries(categories.map { summary ->
            StorageTreemapView.Entry(
                category = summary.category,
                label = summary.category.displayName(),
                bytes = summary.bytes,
                itemCount = summary.itemCount,
                color = ContextCompat.getColor(this, summary.category.colorRes())
            )
        })
        binding.storageTreemap.onEntryClick = { entry ->
            Toast.makeText(
                this,
                getString(
                    R.string.storage_disk_map_category_details,
                    entry.label,
                    Formatter.formatFileSize(this, entry.bytes),
                    entry.itemCount
                ),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun loadLargestFiles() {
        Thread {
            val appContext = applicationContext
            val files = runCatching { MediaFolderHelper.findLargestFiles(appContext, 15) }
                .getOrDefault(emptyList())
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val container = binding.largestFilesContainer
                val title = binding.largestFilesTitle
                container.removeAllViews()
                val show = files.isNotEmpty()
                title.isVisible = show
                container.isVisible = show
                if (!show) return@runOnUiThread
                val density = resources.displayMetrics.density
                files.forEach { file ->
                    val parent = file.parentFile
                    val row = TextView(this).apply {
                        text = "${file.name}\n" +
                            "${Formatter.formatFileSize(this@StorageDiskMapActivity, file.length())}" +
                            " \u2022 ${parent?.absolutePath.orEmpty()}"
                        textSize = 13f
                        setPadding(
                            0, (10 * density).toInt(), 0, (10 * density).toInt()
                        )
                        setOnClickListener {
                            if (parent != null) {
                                startActivity(
                                    Intent(this@StorageDiskMapActivity, FileListActivity::class.java)
                                        .apply { extraPath = LocalAppPath(parent) }
                                )
                            }
                        }
                    }
                    container.addView(row)
                }
            }
        }.start()
    }

    private fun loadStorageChart() {
        runCatching {
            HomeDashboardBinder.currentStorageUsage()?.let { usage ->
                StorageUsageHistory.record(this, usage)
            }
        }
        val points = StorageUsageHistory.load(this)
        val titleView = binding.storageChartTitle
        val chartContainer = binding.storageChartContainer
        val show = points.size >= 2
        titleView.isVisible = show
        chartContainer.isVisible = show
        if (!show) return
        chartContainer.removeAllViews()
        chartContainer.addView(
            StorageUsageChartView(this).apply { this.points = points },
            android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
    }

    private fun applySystemBarInsets() {
        val root = binding.root
        val initialLeft = root.paddingLeft
        val initialTop = root.paddingTop
        val initialRight = root.paddingRight
        val initialBottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.updatePadding(
                left = initialLeft + systemBars.left,
                top = initialTop + systemBars.top,
                right = initialRight + systemBars.right,
                bottom = initialBottom + systemBars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    override fun onSupportNavigateUp(): Boolean {
        onBackPressedDispatcher.onBackPressed()
        return true
    }
}
