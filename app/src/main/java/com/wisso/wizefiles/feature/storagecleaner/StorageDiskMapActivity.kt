// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.storagecleaner

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Environment
import android.text.format.Formatter
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.wisso.wizefiles.R
import com.wisso.wizefiles.core.files.mime.MimeType
import com.wisso.wizefiles.core.files.mime.guessFromPath
import com.wisso.wizefiles.core.files.mime.iconRes
import com.wisso.wizefiles.feature.filebrowser.HomeDashboardBinder
import com.wisso.wizefiles.ui.StorageUsageRingView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Storage analyzer, ES-style two-phase flow: a scanning screen with a
 * per-category checklist first, then a results dashboard whose category
 * cards open operational detail lists.
 */
class StorageDiskMapActivity : AppCompatActivity() {

    private lateinit var scanRoot: LinearLayout
    private lateinit var resultsRoot: ScrollView
    private lateinit var resultsContainer: LinearLayout
    private lateinit var summaryCard: MaterialCardView
    private lateinit var summaryChevron: ImageView
    private val stepViews = mutableMapOf<String, FrameLayout>()
    private var summaryExpanded = true
    private var junkEntries: List<AnalyzerEntry> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.storage_disk_map_title)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        setContentView(buildRoot())
        recordHistory()
        runScan()
    }

    private fun dp(value: Float) = (value * resources.displayMetrics.density).toInt()

    // ------------------------------------------------------------------ UI

    private fun buildRoot(): LinearLayout {
        scanRoot = buildScanView()
        resultsRoot = ScrollView(this).apply {
            isVisible = false
            resultsContainer = LinearLayout(this@StorageDiskMapActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
            }
            addView(resultsContainer)
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(scanRoot, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(resultsRoot, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }
    }

    private fun buildScanView(): LinearLayout {
        val header = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF42A5F5.toInt(), 0xFF1976D2.toInt())
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(280f))
            addView(TextView(this@StorageDiskMapActivity).apply {
                text = "0101010101\n1010101010\n0101010101\n1010101010\n0101010101"
                textSize = 20f
                setTextColor(0x26FFFFFF)
                gravity = Gravity.CENTER
                setLineSpacing(0f, 1.7f)
            }, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT))
            val centerColumn = LinearLayout(this@StorageDiskMapActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(36f), 0, 0)
                addView(TextView(this@StorageDiskMapActivity).apply {
                    text = "محل ذخیره داخلی آنالیز"
                    textSize = 20f
                    paint.isFakeBoldText = true
                    setTextColor(0xFFFFFFFF.toInt())
                })
                addView(FrameLayout(this@StorageDiskMapActivity).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setStroke(dp(1.5f), 0xAAFFFFFF.toInt())
                        setColor(0x00000000)
                    }
                    addView(ImageView(this@StorageDiskMapActivity).apply {
                        setImageResource(R.drawable.ic_sd_card_white_24dp)
                    }, FrameLayout.LayoutParams(dp(88f), dp(88f), Gravity.CENTER))
                }, LinearLayout.LayoutParams(dp(170f), dp(170f)).apply {
                    topMargin = dp(24f)
                    gravity = Gravity.CENTER_HORIZONTAL
                })
            }
            addView(centerColumn, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT))
        }

        val pathStrip = TextView(this).apply {
            text = runCatching { Environment.getExternalStorageDirectory().absolutePath }
                .getOrDefault("/storage/emulated/0")
            textSize = 14f
            setTextColor(0xFF212121.toInt())
            setBackgroundColor(0xFFFFFFFF.toInt())
            gravity = Gravity.END
            setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
        }

        val checklist = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(8f), dp(16f), dp(8f))
            val steps = listOf(
                StorageAnalyzerScans.KEY_LARGE to "فایل‌های بزرگ",
                StorageAnalyzerScans.KEY_JUNK to "فایل‌های بی‌مصرف",
                StorageAnalyzerScans.KEY_RECENT to "فایل‌های ایجاد شده اخیر",
                StorageAnalyzerScans.KEY_ALL to "همه فایل‌ها",
                StorageAnalyzerScans.KEY_APP_FOLDERS to "پوشه برنامه مربوطه",
                StorageAnalyzerScans.KEY_TRASH to "فایل‌های سطل زباله"
            )
            steps.forEach { (key, label) ->
                val statusBox = FrameLayout(this@StorageDiskMapActivity).apply {
                    background = pendingCircle()
                }
                stepViews[key] = statusBox
                addView(LinearLayout(this@StorageDiskMapActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(10f), 0, dp(10f))
                    addView(TextView(this@StorageDiskMapActivity).apply {
                        text = label
                        textSize = 15f
                        setTextColor(0xFF212121.toInt())
                    }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    addView(statusBox, LinearLayout.LayoutParams(dp(26f), dp(26f)))
                })
            }
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFFF5F5F5.toInt())
            addView(header)
            addView(pathStrip)
            addView(checklist)
        }
    }

    private fun pendingCircle(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setStroke(dp(2f), 0xFFBDBDBD.toInt())
        setColor(0x00000000)
    }

    private fun setCurrentStep(key: String) {
        val box = stepViews[key] ?: return
        box.removeAllViews()
        box.background = null
        box.addView(ProgressBar(this).apply {
            indeterminateTintList = ColorStateList.valueOf(0xFF1E88E5.toInt())
        }, FrameLayout.LayoutParams(dp(26f), dp(26f), Gravity.CENTER))
    }

    private fun markDone(key: String) {
        val box = stepViews[key] ?: return
        box.removeAllViews()
        box.background = pendingCircle()
        box.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_check_circle_green_24dp)
        }, FrameLayout.LayoutParams(dp(26f), dp(26f), Gravity.CENTER))
    }

    private fun resetSteps() {
        stepViews.values.forEach { box ->
            box.removeAllViews()
            box.background = pendingCircle()
        }
    }

    // ---------------------------------------------------------------- scan

    private fun recordHistory() {
        runCatching {
            HomeDashboardBinder.currentStorageUsage()?.let { usage ->
                StorageUsageHistory.record(this, usage)
            }
        }
    }

    private fun runScan() {
        scanRoot.isVisible = true
        resultsRoot.isVisible = false
        resetSteps()
        setCurrentStep(StorageAnalyzerScans.KEY_LARGE)
        lifecycleScope.launch {
            val core = withContext(Dispatchers.IO) {
                StorageAnalyzerScans.analyzeCore(this@StorageDiskMapActivity)
            }
            markDone(StorageAnalyzerScans.KEY_LARGE)
            delay(200)
            markDone(StorageAnalyzerScans.KEY_JUNK)

            setCurrentStep(StorageAnalyzerScans.KEY_RECENT)
            val recent = withContext(Dispatchers.IO) {
                StorageAnalyzerScans.scanRecent(this@StorageDiskMapActivity)
            }
            markDone(StorageAnalyzerScans.KEY_RECENT)

            setCurrentStep(StorageAnalyzerScans.KEY_ALL)
            val all = withContext(Dispatchers.IO) {
                StorageAnalyzerScans.scanTopLevelFolders()
            }
            markDone(StorageAnalyzerScans.KEY_ALL)

            setCurrentStep(StorageAnalyzerScans.KEY_APP_FOLDERS)
            val appFolders = withContext(Dispatchers.IO) {
                StorageAnalyzerScans.scanAppFolders(this@StorageDiskMapActivity)
            }
            markDone(StorageAnalyzerScans.KEY_APP_FOLDERS)

            setCurrentStep(StorageAnalyzerScans.KEY_TRASH)
            val trash = withContext(Dispatchers.IO) {
                StorageAnalyzerScans.scanTrash()
            }
            markDone(StorageAnalyzerScans.KEY_TRASH)

            val categories = StorageAnalyzerScans.buildCategories(
                large = StorageAnalyzerScans.largeEntries(core),
                junk = StorageAnalyzerScans.junkEntries(core),
                duplicates = StorageAnalyzerScans.duplicateEntries(core),
                recent = recent,
                all = all,
                appFolders = appFolders,
                trash = trash
            )
            StorageAnalyzerSession.categories = categories
            StorageAnalyzerSession.composition = core.compositionCategories
            junkEntries = categories[StorageAnalyzerScans.KEY_JUNK]?.entries.orEmpty()
            delay(300)
            if (!isFinishing && !isDestroyed) {
                showResults(categories, core.compositionCategories)
            }
        }
    }

    // ------------------------------------------------------------- results

    private fun showResults(
        categories: Map<String, AnalyzerCategoryData>,
        composition: List<StorageCompositionSummary>
    ) {
        scanRoot.isVisible = false
        resultsRoot.isVisible = true
        resultsContainer.removeAllViews()

        // Collapsible summary header, like the ES analyzer.
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8f), dp(10f), dp(8f), dp(12f))
            addView(TextView(this@StorageDiskMapActivity).apply {
                text = "محل ذخیره داخلی آنالیز"
                textSize = 16f
                paint.isFakeBoldText = true
                setTextColor(0xFF212121.toInt())
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            summaryChevron = ImageView(this@StorageDiskMapActivity).apply {
                setImageResource(R.drawable.ic_bs_chevron_down_control_normal_24dp)
                setColorFilter(0xFF757575.toInt())
            }
            addView(summaryChevron, LinearLayout.LayoutParams(dp(20f), dp(20f)))
            background = selectableBg()
            setOnClickListener {
                summaryExpanded = !summaryExpanded
                summaryCard.isVisible = summaryExpanded
                summaryChevron.rotation = if (summaryExpanded) 0f else 180f
            }
        }
        resultsContainer.addView(headerRow)

        summaryCard = buildSummaryCard(composition)
        resultsContainer.addView(summaryCard)

        fun addCategory(key: String, titleOverride: String? = null, previewCount: Int = 2) {
            val data = categories[key] ?: return
            resultsContainer.addView(
                categoryCard(data, previewCount, titleOverride) { openDetails(data) }
            )
        }

        addCategory(StorageAnalyzerScans.KEY_ALL)
        addCategory(StorageAnalyzerScans.KEY_RECENT)
        categories[StorageAnalyzerScans.KEY_JUNK]?.let { junk ->
            resultsContainer.addView(junkCleanCard(junk))
        }
        addCategory(StorageAnalyzerScans.KEY_DUPLICATES)
        addCategory(StorageAnalyzerScans.KEY_LARGE)
        val junk = categories[StorageAnalyzerScans.KEY_JUNK]
        if (junk != null) {
            addCategory(
                StorageAnalyzerScans.KEY_JUNK,
                titleOverride = String.format(
                    Locale.getDefault(), "فایل‌های بی‌مصرف %d مورد", junk.entries.size
                ),
                previewCount = 0
            )
        }
        addCategory(StorageAnalyzerScans.KEY_APP_FOLDERS)
        addCategory(StorageAnalyzerScans.KEY_TRASH)
    }

    private fun compositionLabel(category: StorageCompositionCategory): String = when (category) {
        StorageCompositionCategory.IMAGES -> "تصویر"
        StorageCompositionCategory.VIDEOS -> "ویدئو"
        StorageCompositionCategory.AUDIO -> "صوتی"
        StorageCompositionCategory.DOCUMENTS -> "سند"
        StorageCompositionCategory.APKS -> "نرم‌افزار"
        StorageCompositionCategory.ARCHIVES -> "فشرده"
        StorageCompositionCategory.APP_STORAGE -> "دادهٔ برنامه‌ها"
        StorageCompositionCategory.OTHER -> "دیگر"
    }

    private fun buildSummaryCard(composition: List<StorageCompositionSummary>): MaterialCardView {
        val usage = HomeDashboardBinder.currentStorageUsage()
        val legend = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val rows = composition.filter { it.bytes > 0L }.chunked(2)
            if (rows.isEmpty()) {
                addView(TextView(this@StorageDiskMapActivity).apply {
                    text = "داده‌ای برای نمایش نیست"
                    textSize = 12f
                    setTextColor(0xFF757575.toInt())
                })
            }
            rows.forEach { pair ->
                val row = LinearLayout(this@StorageDiskMapActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                pair.forEach { summary ->
                    val color = ContextCompat.getColor(
                        this@StorageDiskMapActivity, summary.category.colorRes()
                    )
                    row.addView(LinearLayout(this@StorageDiskMapActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, dp(3f), dp(8f), dp(3f))
                        addView(View(this@StorageDiskMapActivity).apply {
                            background = GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                setColor(color)
                            }
                        }, LinearLayout.LayoutParams(dp(10f), dp(10f)).apply {
                            marginEnd = dp(6f)
                        })
                        addView(TextView(this@StorageDiskMapActivity).apply {
                            text = compositionLabel(summary.category)
                            textSize = 12f
                            setTextColor(0xFF212121.toInt())
                        })
                        addView(TextView(this@StorageDiskMapActivity).apply {
                            text = Formatter.formatFileSize(
                                this@StorageDiskMapActivity, summary.bytes
                            )
                            textSize = 12f
                            setTextColor(0xFF757575.toInt())
                            setPadding(dp(6f), 0, 0, 0)
                        })
                    }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                }
                addView(row)
            }
        }

        return MaterialCardView(this).apply {
            radius = dp(12f).toFloat()
            cardElevation = dp(2f).toFloat()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12f) }
            addView(LinearLayout(this@StorageDiskMapActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14f), dp(14f), dp(14f), dp(14f))
                if (usage != null) {
                    addView(StorageUsageRingView(this@StorageDiskMapActivity).apply {
                        setUsage(
                            usage.fraction,
                            "${usage.percent}%",
                            Formatter.formatFileSize(this@StorageDiskMapActivity, usage.usedBytes)
                        )
                    }, LinearLayout.LayoutParams(0, dp(110f), 1f))
                }
                addView(legend, LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.2f).apply {
                    marginStart = dp(10f)
                })
            })
        }
    }

    private fun categoryCard(
        data: AnalyzerCategoryData,
        previewCount: Int,
        titleOverride: String? = null,
        onFooter: () -> Unit
    ): MaterialCardView {
        return MaterialCardView(this).apply {
            radius = dp(12f).toFloat()
            cardElevation = dp(2f).toFloat()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12f) }
            addView(LinearLayout(this@StorageDiskMapActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14f), dp(14f), dp(14f), dp(14f))
                addView(LinearLayout(this@StorageDiskMapActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(TextView(this@StorageDiskMapActivity).apply {
                        text = titleOverride ?: data.title
                        textSize = 15f
                        paint.isFakeBoldText = true
                        setTextColor(0xFF212121.toInt())
                    }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    if (data.showTotal && data.totalBytes > 0L) {
                        addView(TextView(this@StorageDiskMapActivity).apply {
                            text = Formatter.formatFileSize(
                                this@StorageDiskMapActivity, data.totalBytes
                            )
                            textSize = 15f
                            paint.isFakeBoldText = true
                            setTextColor(0xFFF4511E.toInt())
                        })
                    }
                })
                if (data.description.isNotBlank()) {
                    addView(TextView(this@StorageDiskMapActivity).apply {
                        text = data.description
                        textSize = 12f
                        setTextColor(0xFF757575.toInt())
                        setPadding(0, dp(6f), 0, 0)
                    })
                }
                data.entries.take(previewCount).forEach { entry ->
                    addView(previewRow(entry, data.key))
                }
                addView(footerLink("جزئیات", onFooter))
            })
        }
    }

    private fun junkCleanCard(data: AnalyzerCategoryData): MaterialCardView {
        return MaterialCardView(this).apply {
            radius = dp(12f).toFloat()
            cardElevation = dp(2f).toFloat()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12f) }
            addView(LinearLayout(this@StorageDiskMapActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14f), dp(14f), dp(14f), dp(14f))
                addView(LinearLayout(this@StorageDiskMapActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(FrameLayout(this@StorageDiskMapActivity).apply {
                        background = resources.getDrawable(
                            R.drawable.bg_tool_cleaner, theme)
                        addView(ImageView(this@StorageDiskMapActivity).apply {
                            setImageResource(R.drawable.ic_bs_trash_24dp)
                            imageTintList = ColorStateList.valueOf(0xFFFFFFFF.toInt())
                        }, FrameLayout.LayoutParams(dp(26f), dp(26f), Gravity.CENTER))
                    }, LinearLayout.LayoutParams(dp(52f), dp(52f)).apply {
                        marginEnd = dp(12f)
                    })
                    addView(LinearLayout(this@StorageDiskMapActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(TextView(this@StorageDiskMapActivity).apply {
                            text = "فایل‌های بی‌مصرف"
                            textSize = 15f
                            paint.isFakeBoldText = true
                            setTextColor(0xFF212121.toInt())
                        })
                        addView(TextView(this@StorageDiskMapActivity).apply {
                            text = "اسکن تبلیغات ناخواسته و فایل‌های ناخواستهٔ دیگر"
                            textSize = 12f
                            setTextColor(0xFF757575.toInt())
                            setPadding(0, dp(4f), 0, 0)
                        })
                    }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                })
                addView(footerLink("پاکسازی کنید") { confirmCleanJunk(data.entries) })
            })
        }
    }

    private fun footerLink(label: String, onClick: () -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(dp(8f), dp(10f), dp(8f), dp(2f))
            background = selectableBg()
            addView(TextView(this@StorageDiskMapActivity).apply {
                text = label
                textSize = 13f
                paint.isFakeBoldText = true
                setTextColor(0xFF1565C0.toInt())
            })
            addView(ImageView(this@StorageDiskMapActivity).apply {
                setImageResource(R.drawable.ic_chevron_right_24dp)
                setColorFilter(0xFF1565C0.toInt())
            }, LinearLayout.LayoutParams(dp(16f), dp(16f)).apply {
                marginStart = dp(2f)
            })
            setOnClickListener { onClick() }
        }
    }

    private fun previewRow(entry: AnalyzerEntry, categoryKey: String): LinearLayout {
        val subtitle = when {
            categoryKey == StorageAnalyzerScans.KEY_RECENT && entry.modifiedMillis > 0L ->
                SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
                    .format(Date(entry.modifiedMillis))
            categoryKey == StorageAnalyzerScans.KEY_APP_FOLDERS ->
                entry.subtitle ?: entry.path
            entry.isDirectory -> entry.path
            else -> File(entry.path).parent ?: entry.path
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6f), 0, dp(6f))
            addView(ImageView(this@StorageDiskMapActivity).apply {
                setImageResource(
                    if (entry.isDirectory) R.drawable.ic_file_type_directory
                    else MimeType.guessFromPath(entry.name).iconRes
                )
            }, LinearLayout.LayoutParams(dp(36f), dp(36f)).apply {
                marginEnd = dp(10f)
            })
            addView(LinearLayout(this@StorageDiskMapActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(this@StorageDiskMapActivity).apply {
                    text = entry.name
                    textSize = 13f
                    setTextColor(0xFF212121.toInt())
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                addView(TextView(this@StorageDiskMapActivity).apply {
                    text = subtitle
                    textSize = 11f
                    setTextColor(0xFF9E9E9E.toInt())
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            if (entry.size > 0L) {
                addView(TextView(this@StorageDiskMapActivity).apply {
                    text = Formatter.formatFileSize(this@StorageDiskMapActivity, entry.size)
                    textSize = 12f
                    setTextColor(0xFF424242.toInt())
                })
            }
        }
    }

    private fun openDetails(data: AnalyzerCategoryData) {
        startActivity(
            Intent(this, StorageAnalyzerDetailsActivity::class.java)
                .putExtra(StorageAnalyzerDetailsActivity.EXTRA_KEY, data.key)
                .putExtra(StorageAnalyzerDetailsActivity.EXTRA_TITLE, data.title)
        )
    }

    private fun confirmCleanJunk(entries: List<AnalyzerEntry>) {
        if (entries.isEmpty()) {
            Toast.makeText(this, "فایل بی‌مصرفی پیدا نشد", Toast.LENGTH_SHORT).show()
            return
        }
        val total = entries.sumOf { it.size }
        MaterialAlertDialogBuilder(this)
            .setTitle("پاک‌سازی فایل‌های بی‌مصرف")
            .setMessage(
                "${entries.size} فایل به حجم " +
                    "${Formatter.formatFileSize(this, total)} حذف شود؟"
            )
            .setPositiveButton("پاک‌سازی") { _, _ -> cleanJunkNow(entries) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun cleanJunkNow(entries: List<AnalyzerEntry>) {
        lifecycleScope.launch {
            val deleted = withContext(Dispatchers.IO) {
                var count = 0
                entries.forEach { entry ->
                    val ok = runCatching {
                        val file = File(entry.path)
                        if (file.isDirectory) file.deleteRecursively() else file.delete()
                    }.getOrDefault(false)
                    if (ok) count++
                }
                count
            }
            Toast.makeText(
                this@StorageDiskMapActivity,
                "پاک شد: $deleted مورد",
                Toast.LENGTH_SHORT
            ).show()
            if (!isFinishing && !isDestroyed) {
                runScan()
            }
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
}
