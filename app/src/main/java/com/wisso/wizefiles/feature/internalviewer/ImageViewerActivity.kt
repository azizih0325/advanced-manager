// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.internalviewer

import android.app.WallpaperManager
import android.content.ClipData
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.wisso.wizefiles.R
import com.wisso.wizefiles.core.app.BaseThemedActivity
import com.wisso.wizefiles.core.files.provider.legacy.fileProviderUri
import com.wisso.wizefiles.feature.filebrowser.PhotoAdjustments
import com.wisso.wizefiles.feature.filebrowser.PhotoEditorHelper
import com.wisso.wizefiles.feature.filebrowser.PhotoFilterPreset
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Date
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Professional internal photo viewer + editor.
 *
 * Viewer: pinch zoom, double-tap zoom, pan, swipe/button paging through
 * the folder siblings, thumbnail filmstrip, tap-to-hide chrome,
 * slideshow, image details (including EXIF), wallpaper, external open,
 * share and delete.
 *
 * Editor (preview-first, restored from the pre-MXPro media preview):
 * rotate, flip, interactive crop, 7 filter presets, live brightness /
 * contrast / saturation / warmth sliders, resize (percent and absolute
 * widths), text watermark and compress-to-target-KB. Every change is
 * applied to an in-memory pending bitmap only; nothing is written until
 * the user presses Save (which writes a new `_edited` copy next to the
 * original). Discard reverts everything, Undo pops the last edit.
 */
class ImageViewerActivity : BaseThemedActivity() {
    private lateinit var imageView: ImageView
    private lateinit var titleView: TextView
    private lateinit var counterView: TextView
    private lateinit var prevButton: ImageButton
    private lateinit var nextButton: ImageButton
    private lateinit var slideshowButton: ImageButton
    private lateinit var topBar: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var filmstripScroll: HorizontalScrollView
    private lateinit var filmstripRow: LinearLayout
    private lateinit var editorPanel: LinearLayout
    private lateinit var pendingSection: LinearLayout
    private lateinit var pendingLabelView: TextView
    private lateinit var saveFormatSpinner: Spinner
    private lateinit var cropOverlay: CropOverlayView
    private lateinit var cropStartButton: Button
    private lateinit var cropApplyButton: Button
    private lateinit var cropCancelButton: Button
    private lateinit var brightnessBar: SeekBar
    private lateinit var contrastBar: SeekBar
    private lateinit var saturationBar: SeekBar
    private lateinit var warmthBar: SeekBar
    private lateinit var brightnessValue: TextView
    private lateinit var contrastValue: TextView
    private lateinit var saturationValue: TextView
    private lateinit var warmthValue: TextView

    private var uris: List<Uri> = emptyList()
    private var index = 0
    private var sourceBitmap: Bitmap? = null
    private var pendingBitmap: Bitmap? = null
    private var pendingBytes: ByteArray? = null
    private val pendingLabels = mutableListOf<String>()
    private val pendingHistory = mutableListOf<Bitmap?>()

    private var adjBaseBitmap: Bitmap? = null
    private var adjPreviewBitmap: Bitmap? = null
    private var adjJob: Job? = null
    private var adjGeneration = 0
    private var resettingSliders = false

    private var chromeVisible = true
    private var slideshowOn = false
    private var editorOpen = false
    private var cropMode = false
    private val thumbViews = mutableListOf<ImageView>()
    private var filmstripBuildToken = 0

    private val matrix = Matrix()
    private var fitScale = 1f
    private var imgW = 0
    private var imgH = 0

    private var lastX = 0f
    private var lastY = 0f
    private var dragStartX = 0f
    private var dragStartY = 0f
    private var downTime = 0L
    private var lastTapTime = 0L
    private var moved = false

    private val scaleDetector by lazy {
        ScaleGestureDetector(
            this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    if (fitScale <= 0f || imgW == 0) return true
                    val zoom = currentScale() / fitScale
                    val target = (zoom * detector.scaleFactor).coerceIn(1f, MAX_ZOOM)
                    val factor = target / zoom
                    if (factor != 1f) {
                        matrix.postScale(factor, factor, detector.focusX, detector.focusY)
                        clampMatrix()
                        imageView.imageMatrix = matrix
                    }
                    return true
                }
            },
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initialIndex = intent.getIntExtra(EXTRA_INDEX, 0)
        uris = intent.getStringArrayListExtra(EXTRA_URIS)?.map { Uri.parse(it) }
            ?: intent.data?.let { listOf(it) }
            ?: emptyList()
        if (uris.isEmpty()) {
            finish()
            return
        }
        index = savedInstanceState?.getInt(KEY_INDEX, initialIndex) ?: initialIndex

        val root = buildContent()
        setContentView(root)
        applyInsets(root)
        imageView.setOnTouchListener { _, event ->
            handleTouch(event)
            true
        }
        imageView.post {
            show(index)
            buildFilmstrip()
        }
        lifecycleScope.launch {
            while (true) {
                delay(3000)
                if (slideshowOn && !editorOpen && !cropMode && uris.size > 1) {
                    show(if (index >= uris.lastIndex) 0 else index + 1)
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(KEY_INDEX, index)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        discardAdjustmentPreview()
        recycleThumbs()
        clearPendingAll()
        sourceBitmap?.recycle()
        sourceBitmap = null
        super.onDestroy()
    }

    // ------------------------------------------------------------------
    // UI construction
    // ------------------------------------------------------------------

    private fun buildContent(): View {
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }
        imageView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.MATRIX
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        root.addView(imageView)

        cropOverlay = CropOverlayView().apply {
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        root.addView(cropOverlay)

        filmstripScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(Color.argb(160, 0, 0, 0))
            setPadding(dp(6), dp(6), dp(6), dp(6))
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            ).apply { bottomMargin = dp(60) }
        }
        filmstripRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        filmstripScroll.addView(filmstripRow)
        root.addView(filmstripScroll)

        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.argb(160, 0, 0, 0))
            setPadding(dp(8), dp(8), dp(8), dp(8))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            )
        }
        prevButton = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_media_previous)
            setBackgroundColor(Color.TRANSPARENT)
            setColorFilter(Color.WHITE)
            setOnClickListener { show(index - 1) }
        }
        slideshowButton = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_media_play)
            setBackgroundColor(Color.TRANSPARENT)
            setColorFilter(Color.WHITE)
            contentDescription = "اسلایدشو"
            setOnClickListener {
                slideshowOn = !slideshowOn
                setImageResource(
                    if (slideshowOn) android.R.drawable.ic_media_pause
                    else android.R.drawable.ic_media_play,
                )
                showToast(if (slideshowOn) "اسلایدشو روشن شد" else "اسلایدشو خاموش شد")
            }
        }
        counterView = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(dp(16), 0, dp(16), 0)
        }
        nextButton = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_media_next)
            setBackgroundColor(Color.TRANSPARENT)
            setColorFilter(Color.WHITE)
            setOnClickListener { show(index + 1) }
        }
        val shareButton = ImageButton(this).apply {
            setImageResource(R.drawable.ic_share_control_normal_24dp)
            setBackgroundColor(Color.TRANSPARENT)
            setColorFilter(Color.WHITE)
            contentDescription = getString(R.string.share)
            setOnClickListener { shareCurrent() }
        }
        val editButton = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_edit)
            setBackgroundColor(Color.TRANSPARENT)
            setColorFilter(Color.WHITE)
            contentDescription = "ویرایش عکس"
            setOnClickListener { toggleEditor() }
        }
        val infoButton = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_info_details)
            setBackgroundColor(Color.TRANSPARENT)
            setColorFilter(Color.WHITE)
            contentDescription = "جزئیات تصویر"
            setOnClickListener { showInfoDialog() }
        }
        val moreButton = ImageButton(this).apply {
            setImageResource(R.drawable.ic_more_vertical_white_24dp)
            setBackgroundColor(Color.TRANSPARENT)
            setColorFilter(Color.WHITE)
            contentDescription = "بیشتر"
            setOnClickListener { showMoreActions() }
        }
        fun spacer() = View(this@ImageViewerActivity).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }
        fun gap(widthDp: Int) = View(this@ImageViewerActivity).apply {
            layoutParams = LinearLayout.LayoutParams(dp(widthDp), 1)
        }
        // Bottom-left: share + editor pencil. Center: prev/next paging.
        // Bottom-right: image details + more actions. Fixed gaps keep
        // the icon pairs from touching each other.
        bottomBar.addView(shareButton)
        bottomBar.addView(gap(28))
        bottomBar.addView(editButton)
        bottomBar.addView(spacer())
        bottomBar.addView(prevButton)
        bottomBar.addView(slideshowButton)
        bottomBar.addView(counterView)
        bottomBar.addView(nextButton)
        bottomBar.addView(spacer())
        bottomBar.addView(infoButton)
        bottomBar.addView(gap(28))
        bottomBar.addView(moreButton)
        root.addView(bottomBar)

        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.argb(160, 0, 0, 0))
            setPadding(dp(8), dp(8), dp(8), dp(8))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP,
            )
        }
        val backButton = ImageButton(this).apply {
            setImageResource(R.drawable.ic_back_white_24dp)
            setBackgroundColor(Color.TRANSPARENT)
            setColorFilter(Color.WHITE)
            contentDescription = getString(android.R.string.cancel)
            setOnClickListener { finish() }
        }
        titleView = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(8); marginEnd = dp(8) }
        }
        topBar.addView(backButton)
        topBar.addView(titleView)
        root.addView(topBar)

        root.addView(buildEditorPanel())
        return root
    }

    private fun buildEditorPanel(): View {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(16))
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        header.addView(TextView(this).apply {
            text = "ویرایشگر حرفه‌ای عکس"
            setTextColor(Color.WHITE)
            textSize = 17f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(toolButton("بستن") { toggleEditor(false) })
        content.addView(header)

        pendingSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        pendingLabelView = TextView(this).apply {
            setTextColor(Color.parseColor("#8FE388"))
            textSize = 13f
            setPadding(0, dp(8), 0, dp(4))
        }
        val pendingButtons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        pendingButtons.addView(toolButton("ذخیره عکس") { savePendingPhotoEdit() })
        pendingButtons.addView(toolButton("واگرد") { undoLastEdit() })
        pendingButtons.addView(toolButton("دور ریختن") { discardPending() })
        val formatRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        formatRow.addView(TextView(this).apply {
            text = "فرمت ذخیره:"
            setTextColor(Color.WHITE)
            textSize = 13f
        })
        saveFormatSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                context,
                android.R.layout.simple_spinner_item,
                listOf("JPEG", "PNG", "WebP"),
            ).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        }
        formatRow.addView(saveFormatSpinner)
        pendingSection.addView(pendingLabelView)
        pendingSection.addView(pendingButtons)
        pendingSection.addView(formatRow)
        content.addView(pendingSection)

        content.addView(sectionLabel("چرخش و برگرداندن"))
        val transformRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        transformRow.addView(toolButton("چرخش ۹۰°") {
            applyPending("چرخش ۹۰°") { bmp -> PhotoEditorHelper.rotate(bmp, 90f) }
        })
        transformRow.addView(toolButton("برگرداندن افقی") {
            applyPending("برگرداندن افقی") { bmp -> PhotoEditorHelper.flip(bmp, horizontal = true, vertical = false) }
        })
        transformRow.addView(toolButton("برگرداندن عمودی") {
            applyPending("برگرداندن عمودی") { bmp -> PhotoEditorHelper.flip(bmp, horizontal = false, vertical = true) }
        })
        content.addView(transformRow)

        val cropRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        cropStartButton = toolButton("شروع برش") { enterCropMode() }
        cropApplyButton = toolButton("اعمال برش") { applyCrop() }
        cropCancelButton = toolButton("لغو برش") { exitCropMode() }
        cropRow.addView(cropStartButton)
        cropRow.addView(cropApplyButton)
        cropRow.addView(cropCancelButton)
        content.addView(cropRow)
        updateCropButtons()

        content.addView(sectionLabel("فیلترها"))
        val filtersScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val filtersRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val filterLabels = listOf("اصلی", "سیاه‌وسفید", "سپیا", "گرم", "سرد", "قدیمی", "زنده")
        filterLabels.forEachIndexed { i, label ->
            filtersRow.addView(toolButton(label) {
                val preset = PhotoFilterPreset.values()[i]
                applyPending("فیلتر $label") { bmp ->
                    PhotoEditorHelper.applyAdjustments(bmp, PhotoAdjustments(filter = preset))
                }
            })
        }
        filtersScroll.addView(filtersRow)
        content.addView(filtersScroll)

        content.addView(sectionLabel("تنظیم رنگ — پیش‌نمایش زنده"))
        val brightness = adjustmentRow(content, "روشنایی", 0, 200, 100)
        brightnessBar = brightness.first
        brightnessValue = brightness.second
        val contrast = adjustmentRow(content, "کنتراست", 50, 200, 100)
        contrastBar = contrast.first
        contrastValue = contrast.second
        val saturation = adjustmentRow(content, "اشباع", 0, 200, 100)
        saturationBar = saturation.first
        saturationValue = saturation.second
        val warmth = adjustmentRow(content, "گرما", 0, 100, 50)
        warmthBar = warmth.first
        warmthValue = warmth.second
        val adjButtons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        adjButtons.addView(toolButton("اعمال تنظیمات") { applyAdjustmentSession() })
        adjButtons.addView(toolButton("بازنشانی تنظیمات") { resetAdjustmentSession() })
        content.addView(adjButtons)
        updateAdjustmentLabels()

        content.addView(sectionLabel("تغییر اندازه"))
        val resizeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(25, 50, 75, 100).forEach { percent ->
            resizeRow.addView(toolButton("$percent٪") {
                applyPending("تغییر اندازه $percent٪") { bmp -> PhotoEditorHelper.resizeByPercent(bmp, percent) }
            })
        }
        resizeRow.addView(toolButton("ابعاد ثابت...") { showResizeWidthsDialog() })
        content.addView(resizeRow)

        val miscRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        miscRow.addView(toolButton("واترمارک...") { showWatermarkDialog() })
        miscRow.addView(toolButton("فشرده‌سازی تا KB...") { showTargetSizeDialog() })
        content.addView(miscRow)

        val scroll = ScrollView(this).apply { addView(content) }
        editorPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(245, 18, 18, 22))
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(340),
                Gravity.BOTTOM,
            )
            addView(scroll)
        }
        return editorPanel
    }

    private fun sectionLabel(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(Color.parseColor("#9AA0AA"))
        textSize = 13f
        setPadding(0, dp(12), 0, dp(4))
    }

    private fun toolButton(text: String, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        textSize = 13f
        isAllCaps = false
        setPadding(dp(10), dp(6), dp(10), dp(6))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { marginEnd = dp(6); topMargin = dp(4) }
        setOnClickListener { onClick() }
    }

    private fun adjustmentRow(
        parent: LinearLayout,
        label: String,
        min: Int,
        max: Int,
        initial: Int,
    ): Pair<SeekBar, TextView> {
        val valueView = TextView(this).apply {
            setTextColor(Color.parseColor("#8FE388"))
            textSize = 13f
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        header.addView(TextView(this).apply {
            this.text = label
            setTextColor(Color.WHITE)
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(valueView)
        parent.addView(header)
        val bar = SeekBar(this).apply {
            this.min = min
            this.max = max
            progress = initial
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    updateAdjustmentLabels()
                    if (!resettingSliders) scheduleAdjustmentPreview()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        parent.addView(bar)
        return bar to valueView
    }

    private fun applyInsets(root: View) {
        val initialTop = topBar.paddingTop
        val initialBottom = bottomBar.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            topBar.updatePadding(top = initialTop + bars.top)
            bottomBar.updatePadding(bottom = initialBottom + bars.bottom)
            editorPanel.setPadding(
                editorPanel.paddingLeft,
                editorPanel.paddingTop,
                editorPanel.paddingRight,
                bars.bottom,
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    // ------------------------------------------------------------------
    // Showing images
    // ------------------------------------------------------------------

    private fun show(newIndex: Int) {
        if (uris.isEmpty()) return
        val clamped = newIndex.coerceIn(0, uris.lastIndex)
        clearPendingAll()
        exitCropMode()
        discardAdjustmentPreview()
        val uri = uris[clamped]
        val bitmap = decodeSampled(uri)
        val previousSource = sourceBitmap
        sourceBitmap = bitmap
        if (previousSource != null && previousSource !== bitmap) {
            previousSource.recycle()
        }
        index = clamped
        val name = uri.lastPathSegment?.let(Uri::decode) ?: uri.toString()
        titleView.text = name
        if (bitmap == null) {
            imgW = 0
            imgH = 0
            imageView.setImageBitmap(null)
            showToast(getString(R.string.error))
        } else {
            imgW = bitmap.width
            imgH = bitmap.height
            imageView.rotation = 0f
            imageView.setImageBitmap(bitmap)
            imageView.contentDescription = name
            resetToFit()
        }
        counterView.text = "${index + 1} / ${uris.size}"
        prevButton.alpha = if (index > 0) 1f else 0.35f
        nextButton.alpha = if (index < uris.lastIndex) 1f else 0.35f
        updateChromeVisibility()
        updateThumbSelection()
        lastTapTime = 0L
        moved = false
    }

    private fun decodeSampled(uri: Uri, reqW: Int = imageView.width, reqH: Int = imageView.height): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val targetW = maxOf(reqW, 1)
        val targetH = maxOf(reqH, 1)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= targetW && bounds.outHeight / (sample * 2) >= targetH) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply {
            inJustDecodeBounds = false
            inSampleSize = sample
        }
        return contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    private fun decodeThumb(uri: Uri): Bitmap? {
        val target = dp(160)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= target && bounds.outHeight / (sample * 2) >= target) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    private fun workingBitmap(): Bitmap? = pendingBitmap ?: sourceBitmap

    private fun displayBitmap(resetFit: Boolean) {
        val bmp = adjPreviewBitmap ?: pendingBitmap ?: sourceBitmap
        if (bmp == null) {
            imageView.setImageBitmap(null)
            return
        }
        imgW = bmp.width
        imgH = bmp.height
        imageView.setImageBitmap(bmp)
        if (resetFit) resetToFit() else imageView.imageMatrix = matrix
    }

    private fun buildFilmstrip() {
        val token = ++filmstripBuildToken
        recycleThumbs()
        filmstripRow.removeAllViews()
        thumbViews.clear()
        updateChromeVisibility()
        if (uris.size < 2 || uris.size > 60) return
        val snapshot = uris.toList()
        lifecycleScope.launch(Dispatchers.IO) {
            val thumbs = snapshot.map { decodeThumb(it) }
            var stale = false
            withContext(Dispatchers.Main) {
                if (token != filmstripBuildToken) {
                    stale = true
                    thumbs.forEach { it?.recycle() }
                    return@withContext
                }
                thumbs.forEachIndexed { i, bmp ->
                    val thumb = ImageView(this@ImageViewerActivity).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        setPadding(dp(2), dp(2), dp(2), dp(2))
                        layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)).apply {
                            marginEnd = dp(6)
                        }
                        if (bmp != null) setImageBitmap(bmp)
                        setOnClickListener { show(i) }
                    }
                    thumbViews.add(thumb)
                    filmstripRow.addView(thumb)
                }
                updateThumbSelection()
            }
            if (stale) return@launch
        }
    }

    private fun recycleThumbs() {
        thumbViews.forEach { view ->
            (view.drawable as? BitmapDrawable)?.bitmap?.recycle()
        }
    }

    private fun updateThumbSelection() {
        thumbViews.forEachIndexed { i, view ->
            val selected = i == index
            view.alpha = if (selected) 1f else 0.55f
            view.setBackgroundColor(
                if (selected) Color.argb(255, 57, 231, 95) else Color.TRANSPARENT,
            )
        }
        val child = thumbViews.getOrNull(index) ?: return
        filmstripScroll.post {
            val target = (child.left - filmstripScroll.width / 2 + child.width / 2).coerceAtLeast(0)
            filmstripScroll.smoothScrollTo(target, 0)
        }
    }

    private fun updateChromeVisibility() {
        topBar.visibility = if (chromeVisible) View.VISIBLE else View.GONE
        bottomBar.visibility = if (chromeVisible && uris.size > 1) View.VISIBLE else View.GONE
        filmstripScroll.visibility =
            if (chromeVisible && uris.size in 2..60) View.VISIBLE else View.GONE
    }

    private fun toggleChrome() {
        chromeVisible = !chromeVisible
        updateChromeVisibility()
    }

    // ------------------------------------------------------------------
    // Viewer actions
    // ------------------------------------------------------------------

    /**
     * [uris] usually holds plain file:// URIs (see InternalOpenIntents).
     * Sending a file:// URI to another app crashes with
     * FileUriExposedException, so local files are converted to
     * content:// URIs through the app's own FileProvider.
     */
    private fun shareableUri(uri: Uri): Uri {
        if (uri.scheme == ContentResolver.SCHEME_CONTENT) return uri
        val path = uri.path ?: return uri
        return runCatching { File(path).toPath().fileProviderUri }.getOrDefault(uri)
    }

    private fun shareCurrent() {
        val uri = uris.getOrNull(index) ?: return
        val shareUri = shareableUri(uri)
        val type = contentResolver.getType(shareUri)
            ?: contentResolver.getType(uri)
            ?: "image/*"
        val send = Intent(Intent.ACTION_SEND).apply {
            this.type = type
            putExtra(Intent.EXTRA_STREAM, shareUri)
            // Required so chooser targets actually receive read access
            // to the EXTRA_STREAM URI on modern Android.
            clipData = ClipData.newUri(contentResolver, "photo", shareUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(Intent.createChooser(send, null)) }
            .onFailure { showToast("خطا در اشتراک‌گذاری عکس") }
    }

    private fun showMoreActions() {
        val items = arrayOf(
            "جزئیات تصویر",
            "چرخش نما",
            if (slideshowOn) "خاموش کردن اسلایدشو" else "روشن کردن اسلایدشو",
            "تنظیم به‌عنوان والپیپر",
            "باز کردن با برنامهٔ دیگر",
            "حذف عکس",
        )
        MaterialAlertDialogBuilder(this)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> showInfoDialog()
                    1 -> imageView.rotation = (imageView.rotation + 90f) % 360f
                    2 -> {
                        slideshowOn = !slideshowOn
                        slideshowButton.setImageResource(
                            if (slideshowOn) android.R.drawable.ic_media_pause
                            else android.R.drawable.ic_media_play,
                        )
                    }
                    3 -> setAsWallpaper()
                    4 -> openExternally()
                    5 -> confirmDeleteCurrent()
                }
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun openExternally() {
        val uri = uris.getOrNull(index) ?: return
        val shareUri = shareableUri(uri)
        val type = contentResolver.getType(shareUri)
            ?: contentResolver.getType(uri)
            ?: "image/*"
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(shareUri, type)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(Intent.createChooser(view, null)) }
            .onFailure { showToast("خطا در باز کردن با برنامهٔ دیگر") }
    }

    private fun setAsWallpaper() {
        val uri = uris.getOrNull(index) ?: return
        lifecycleScope.launch {
            val bmp = withContext(Dispatchers.IO) { decodeSampled(uri, reqW = 1440, reqH = 2560) }
            val ok = withContext(Dispatchers.IO) {
                bmp?.let {
                    runCatching {
                        WallpaperManager.getInstance(this@ImageViewerActivity).setBitmap(it)
                        true
                    }.getOrDefault(false)
                } ?: false
            }
            bmp?.recycle()
            showToast(if (ok) "والپیپر تنظیم شد" else "خطا در تنظیم والپیپر")
        }
    }

    private fun confirmDeleteCurrent() {
        val uri = uris.getOrNull(index) ?: return
        val name = uri.lastPathSegment?.let(Uri::decode) ?: uri.toString()
        MaterialAlertDialogBuilder(this)
            .setTitle("حذف عکس")
            .setMessage("«$name» حذف شود؟")
            .setPositiveButton("حذف") { _, _ -> deleteCurrent(uri) }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun deleteCurrent(uri: Uri) {
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val path = uri.path
                    val file = if (uri.scheme == "content") null else path?.let { File(it) }
                    val fileDeleted = file?.exists() == true && file.delete()
                    val uriDeleted = if (uri.scheme == "content") {
                        runCatching { contentResolver.delete(uri, null, null) > 0 }
                            .getOrDefault(false)
                    } else {
                        false
                    }
                    if (fileDeleted || uriDeleted) {
                        true
                    } else if (path != null) {
                        contentResolver.delete(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            "${MediaStore.Images.Media.DATA}=?",
                            arrayOf(path),
                        ) > 0
                    } else {
                        false
                    }
                }.getOrDefault(false)
            }
            if (!ok) {
                showToast("خطا در حذف عکس")
                return@launch
            }
            showToast("عکس حذف شد")
            uris = uris.filterIndexed { i, _ -> i != index }
            if (uris.isEmpty()) {
                finish()
            } else {
                buildFilmstrip()
                show(index.coerceAtMost(uris.lastIndex))
            }
        }
    }

    private fun showInfoDialog() {
        val uri = uris.getOrNull(index) ?: return
        lifecycleScope.launch {
            val lines = withContext(Dispatchers.IO) { buildInfoLines(uri) }
            withContext(Dispatchers.Main) {
                MaterialAlertDialogBuilder(this@ImageViewerActivity)
                    .setTitle("جزئیات تصویر")
                    .setMessage(lines.joinToString("\n"))
                    .setPositiveButton(R.string.close, null)
                    .show()
            }
        }
    }

    private fun buildInfoLines(uri: Uri): List<String> {
        val lines = mutableListOf<String>()
        val name = uri.lastPathSegment?.let(Uri::decode) ?: uri.toString()
        lines += "نام: $name"
        uri.path?.let { lines += "مسیر: $it" }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth > 0) {
            lines += "ابعاد: ${bounds.outWidth}×${bounds.outHeight}"
        }
        val mime = contentResolver.getType(uri)
        if (!mime.isNullOrBlank()) lines += "فرمت: $mime"
        val file = uri.path?.let { File(it) }
        if (file != null && file.exists()) {
            lines += "حجم: ${android.text.format.Formatter.formatShortFileSize(this, file.length())}"
            lines += "آخرین تغییر: ${android.text.format.DateFormat.format("yyyy/MM/dd HH:mm", Date(file.lastModified()))}"
        }
        runCatching {
            contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                val make = exif.getAttribute(ExifInterface.TAG_MAKE)
                val model = exif.getAttribute(ExifInterface.TAG_MODEL)
                val camera = listOfNotNull(make, model).joinToString(" ").trim()
                if (camera.isNotEmpty()) lines += "دوربین: $camera"
                exif.getAttribute(ExifInterface.TAG_DATETIME)?.let { lines += "تاریخ عکس: $it" }
                val latLong = FloatArray(2)
                if (exif.getLatLong(latLong)) {
                    lines += "موقعیت: ${latLong[0]}, ${latLong[1]}"
                }
            }
        }
        return lines
    }

    // ------------------------------------------------------------------
    // Editor
    // ------------------------------------------------------------------

    private fun toggleEditor(force: Boolean? = null) {
        editorOpen = force ?: !editorOpen
        editorPanel.visibility = if (editorOpen) View.VISIBLE else View.GONE
        if (!editorOpen) {
            discardAdjustmentPreview()
            if (cropMode) exitCropMode()
            displayBitmap(resetFit = false)
        }
        updatePendingUi()
    }

    private fun updatePendingUi() {
        val hasEdits = pendingLabels.isNotEmpty()
        pendingSection.visibility = if (hasEdits) View.VISIBLE else View.GONE
        if (hasEdits) {
            pendingLabelView.text = "ویرایش‌های در انتظار: " + pendingLabels.joinToString(" ← ")
        }
        updateCropButtons()
    }

    private fun updateCropButtons() {
        if (!::cropStartButton.isInitialized) return
        cropStartButton.isEnabled = !cropMode
        cropApplyButton.isEnabled = cropMode
        cropCancelButton.isEnabled = cropMode
        cropStartButton.alpha = if (cropMode) 0.4f else 1f
        cropApplyButton.alpha = if (cropMode) 1f else 0.4f
        cropCancelButton.alpha = if (cropMode) 1f else 0.4f
    }

    private fun recycleIfNotLive(bmp: Bitmap?) {
        if (bmp == null) return
        if (bmp === sourceBitmap || bmp === pendingBitmap || bmp === adjPreviewBitmap) return
        runCatching { bmp.recycle() }
    }

    private fun commitPendingBitmap(label: String, newBitmap: Bitmap, bytes: ByteArray? = null) {
        if (newBitmap === pendingBitmap && bytes == null) {
            pendingLabels.add(label)
            updatePendingUi()
            return
        }
        pendingHistory.add(pendingBitmap)
        while (pendingHistory.size > 8) {
            val old = pendingHistory.removeAt(0)
            if (old != null && old !== newBitmap) recycleIfNotLive(old)
        }
        pendingBitmap = newBitmap
        pendingBytes = bytes
        pendingLabels.add(label)
        adjBaseBitmap = null
        updatePendingUi()
        displayBitmap(resetFit = true)
    }

    private fun applyPending(label: String, transform: (Bitmap) -> Bitmap) {
        val base = workingBitmap()
        if (base == null) {
            showToast("این تصویر قابل ویرایش نیست")
            return
        }
        lifecycleScope.launch {
            val out = withContext(Dispatchers.IO) {
                runCatching { transform(base) }.getOrNull()
            }
            withContext(Dispatchers.Main) {
                if (out == null) {
                    showToast("خطا در اعمال ویرایش")
                    return@withContext
                }
                discardAdjustmentPreview()
                commitPendingBitmap(label, out)
            }
        }
    }

    private fun undoLastEdit() {
        if (pendingLabels.isEmpty() || pendingHistory.isEmpty()) {
            showToast("ویرایشی برای واگرد نیست")
            return
        }
        discardAdjustmentPreview()
        val current = pendingBitmap
        val restored = pendingHistory.removeAt(pendingHistory.lastIndex)
        pendingLabels.removeAt(pendingLabels.lastIndex)
        pendingBitmap = restored
        pendingBytes = null
        if (current != null && current !== restored) recycleIfNotLive(current)
        updatePendingUi()
        displayBitmap(resetFit = true)
        showToast("آخرین ویرایش واگرد شد")
    }

    private fun discardPending() {
        clearPendingAll()
        displayBitmap(resetFit = true)
        showToast("تغییرات دور انداخته شد")
    }

    private fun clearPendingAll() {
        discardAdjustmentPreview()
        val oldPending = pendingBitmap
        pendingBitmap = null
        pendingBytes = null
        recycleIfNotLive(oldPending)
        pendingHistory.forEach { recycleIfNotLive(it) }
        pendingHistory.clear()
        pendingLabels.clear()
        if (::pendingSection.isInitialized) updatePendingUi()
    }

    private fun savePendingPhotoEdit() {
        val bmp = workingBitmap()
        if (bmp == null) {
            showToast("تغییری برای ذخیره نیست")
            return
        }
        val uri = uris.getOrNull(index)
        val sourcePath = uri?.path
        val sourceFile = sourcePath?.let { File(it) }
        if (sourceFile == null || !sourceFile.exists()) {
            showToast("این تصویر قابل ذخیره نیست")
            return
        }
        showToast("در حال ذخیره عکس…")
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    val selection = if (::saveFormatSpinner.isInitialized) {
                        saveFormatSpinner.selectedItemPosition
                    } else {
                        0
                    }
                    val (format, extension) = when (selection) {
                        1 -> Bitmap.CompressFormat.PNG to "png"
                        2 -> Bitmap.CompressFormat.WEBP_LOSSY to "webp"
                        else -> Bitmap.CompressFormat.JPEG to "jpg"
                    }
                    val bytes = pendingBytes ?: ByteArrayOutputStream().also { stream ->
                        bmp.compress(format, if (format == Bitmap.CompressFormat.PNG) 100 else 92, stream)
                    }.toByteArray()
                    PhotoEditorHelper.saveSafely(sourceFile, bytes, extension)
                }.getOrNull()
            }
            withContext(Dispatchers.Main) {
                if (saved != null) {
                    showToast("ذخیره شد: ${saved.name}")
                    clearPendingAll()
                    displayBitmap(resetFit = true)
                } else {
                    showToast("خطا در ذخیره تصویر")
                }
            }
        }
    }

    // ---- live adjustments ----

    private fun currentAdjustments(): PhotoAdjustments = PhotoAdjustments(
        brightness = (brightnessBar.progress - 100).toFloat(),
        contrast = contrastBar.progress / 100f,
        saturation = saturationBar.progress / 100f,
        warmth = (warmthBar.progress - 50).toFloat(),
    )

    private fun updateAdjustmentLabels() {
        if (!::brightnessBar.isInitialized) return
        brightnessValue.text = (brightnessBar.progress - 100).toString()
        contrastValue.text = String.format("%.2f", contrastBar.progress / 100f)
        saturationValue.text = String.format("%.2f", saturationBar.progress / 100f)
        warmthValue.text = (warmthBar.progress - 50).toString()
    }

    private fun scheduleAdjustmentPreview() {
        val base = adjBaseBitmap ?: workingBitmap() ?: return
        adjBaseBitmap = base
        val adjustments = currentAdjustments()
        val generation = ++adjGeneration
        adjJob?.cancel()
        adjJob = lifecycleScope.launch(Dispatchers.Default) {
            val out = runCatching { PhotoEditorHelper.applyAdjustments(base, adjustments) }.getOrNull()
            withContext(Dispatchers.Main) {
                if (generation != adjGeneration) {
                    out?.let { if (it !== base) it.recycle() }
                    return@withContext
                }
                if (out == null) return@withContext
                val previous = adjPreviewBitmap
                adjPreviewBitmap = out
                if (previous != null && previous !== out) recycleIfNotLive(previous)
                displayBitmap(resetFit = false)
            }
        }
    }

    private fun discardAdjustmentPreview() {
        adjGeneration++
        adjJob?.cancel()
        adjJob = null
        val preview = adjPreviewBitmap
        adjPreviewBitmap = null
        adjBaseBitmap = null
        if (preview != null) recycleIfNotLive(preview)
    }

    private fun resetAdjustmentSliders() {
        resettingSliders = true
        brightnessBar.progress = 100
        contrastBar.progress = 100
        saturationBar.progress = 100
        warmthBar.progress = 50
        resettingSliders = false
        updateAdjustmentLabels()
    }

    private fun resetAdjustmentSession() {
        discardAdjustmentPreview()
        resetAdjustmentSliders()
        displayBitmap(resetFit = false)
    }

    private fun applyAdjustmentSession() {
        val preview = adjPreviewBitmap
        if (preview == null) {
            showToast("تنظیمی برای اعمال نیست")
            return
        }
        adjPreviewBitmap = null
        adjBaseBitmap = null
        // Neutral sliders without firing a new preview against the
        // about-to-be-committed bitmap.
        resettingSliders = true
        brightnessBar.progress = 100
        contrastBar.progress = 100
        saturationBar.progress = 100
        warmthBar.progress = 50
        resettingSliders = false
        updateAdjustmentLabels()
        commitPendingBitmap("تنظیم رنگ", preview)
    }

    // ---- dialogs ----

    private fun showResizeWidthsDialog() {
        val widths = listOf(1920, 1280, 800, 480)
        val labels = widths.map { "عرض $it" }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle("تغییر اندازه به عرض ثابت")
            .setItems(labels) { _, which ->
                val targetWidth = widths[which]
                applyPending("تغییر اندازه به $targetWidth") { bmp ->
                    if (bmp.width <= targetWidth) {
                        bmp
                    } else {
                        val targetHeight = (bmp.height * targetWidth.toFloat() / bmp.width.toFloat())
                            .toInt().coerceAtLeast(1)
                        PhotoEditorHelper.resize(bmp, targetWidth, targetHeight)
                    }
                }
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun showWatermarkDialog() {
        val input = EditText(this).apply {
            hint = "متن واترمارک"
            setSingleLine(true)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("واترمارک روی عکس")
            .setView(input)
            .setPositiveButton("اعمال") { _, _ ->
                val text = input.text.toString().trim()
                if (text.isEmpty()) {
                    showToast("متن واترمارک را وارد کنید")
                } else {
                    applyPending("واترمارک") { bmp -> PhotoEditorHelper.addWatermark(bmp, text) }
                }
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun showTargetSizeDialog() {
        val input = EditText(this).apply {
            hint = "مثال: 200 (حجم هدف به کیلوبایت)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("فشرده‌سازی تا حجم هدف (KB)")
            .setMessage("حداکثر حجم دلخواه را به کیلوبایت وارد کنید (حداقل ۱۰ کیلوبایت):")
            .setView(input)
            .setPositiveButton("پیش‌نمایش فشرده‌سازی") { _, _ ->
                val kb = input.text.toString().trim().toLongOrNull()
                if (kb == null || kb < 10L) {
                    showToast("لطفاً عددی بزرگ‌تر یا مساوی ۱۰ وارد کنید")
                    return@setPositiveButton
                }
                val base = workingBitmap()
                if (base == null) {
                    showToast("این تصویر قابل فشرده‌سازی نیست")
                    return@setPositiveButton
                }
                lifecycleScope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            val bytes = PhotoEditorHelper.compressToTargetSize(base, kb * 1024L)
                            val preview = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            if (preview == null) null else preview to bytes
                        }.getOrNull()
                    }
                    withContext(Dispatchers.Main) {
                        if (result == null) {
                            showToast("خطا در فشرده‌سازی تصویر")
                            return@withContext
                        }
                        discardAdjustmentPreview()
                        commitPendingBitmap("فشرده‌سازی تا ${kb}KB", result.first, result.second)
                        showToast("پیش‌نمایش فشرده‌سازی آماده است — برای ذخیره «ذخیره عکس» را بزنید")
                    }
                }
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    // ---- interactive crop ----

    private fun currentImageRect(): RectF {
        val rect = RectF(0f, 0f, imgW.toFloat(), imgH.toFloat())
        matrix.mapRect(rect)
        return rect
    }

    private fun enterCropMode() {
        if (workingBitmap() == null) {
            showToast("این تصویر قابل برش نیست")
            return
        }
        discardAdjustmentPreview()
        imageView.rotation = 0f
        cropMode = true
        displayBitmap(resetFit = true)
        cropOverlay.initCropRect()
        cropOverlay.visibility = View.VISIBLE
        updateCropButtons()
        showToast("مستطیل برش را جابه‌جا کنید و گوشه‌ها را بکشید")
    }

    private fun exitCropMode() {
        if (!::cropOverlay.isInitialized) return
        cropMode = false
        cropOverlay.visibility = View.GONE
        updateCropButtons()
    }

    private fun applyCrop() {
        val bmp = workingBitmap()
        if (bmp == null) {
            exitCropMode()
            return
        }
        val inverse = Matrix()
        if (!matrix.invert(inverse)) {
            exitCropMode()
            return
        }
        val rect = cropOverlay.cropRect
        val points = floatArrayOf(rect.left, rect.top, rect.right, rect.bottom)
        inverse.mapPoints(points)
        val left = points[0].roundToInt().coerceIn(0, bmp.width - 1)
        val top = points[1].roundToInt().coerceIn(0, bmp.height - 1)
        val right = points[2].roundToInt().coerceIn(left + 1, bmp.width)
        val bottom = points[3].roundToInt().coerceIn(top + 1, bmp.height)
        exitCropMode()
        applyPending("برش") { source ->
            PhotoEditorHelper.crop(source, left, top, right - left, bottom - top)
        }
    }

    private inner class CropOverlayView : View(this@ImageViewerActivity) {
        val cropRect = RectF()
        private var dragMode = -1 // 0=move 1=TL 2=TR 3=BL 4=BR
        private var lastTouchX = 0f
        private var lastTouchY = 0f

        fun initCropRect() {
            val imageRect = currentImageRect()
            cropRect.set(
                imageRect.left + imageRect.width() * 0.15f,
                imageRect.top + imageRect.height() * 0.15f,
                imageRect.right - imageRect.width() * 0.15f,
                imageRect.bottom - imageRect.height() * 0.15f,
            )
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (cropRect.isEmpty) return
            val dimPath = Path().apply {
                addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
                addRect(cropRect, Path.Direction.CCW)
            }
            val dimPaint = Paint().apply {
                color = Color.argb(170, 0, 0, 0)
                style = Paint.Style.FILL
            }
            // EVEN_ODD is implied by the opposite winding of the two rects.
            canvas.drawPath(dimPath, dimPaint)
            val borderPaint = Paint().apply {
                color = Color.WHITE
                style = Paint.Style.STROKE
                strokeWidth = dp(2).toFloat()
            }
            canvas.drawRect(cropRect, borderPaint)
            val handlePaint = Paint().apply {
                color = Color.WHITE
                style = Paint.Style.FILL
            }
            val half = dp(8).toFloat()
            listOf(
                cropRect.left to cropRect.top,
                cropRect.right to cropRect.top,
                cropRect.left to cropRect.bottom,
                cropRect.right to cropRect.bottom,
            ).forEach { (x, y) ->
                canvas.drawRect(x - half, y - half, x + half, y + half, handlePaint)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastTouchX = event.x
                    lastTouchY = event.y
                    dragMode = hitMode(event.x, event.y)
                    return dragMode != -1
                }
                MotionEvent.ACTION_MOVE -> {
                    if (dragMode == -1) return false
                    val dx = event.x - lastTouchX
                    val dy = event.y - lastTouchY
                    lastTouchX = event.x
                    lastTouchY = event.y
                    when (dragMode) {
                        0 -> cropRect.offset(dx, dy)
                        1 -> { cropRect.left += dx; cropRect.top += dy }
                        2 -> { cropRect.right += dx; cropRect.top += dy }
                        3 -> { cropRect.left += dx; cropRect.bottom += dy }
                        4 -> { cropRect.right += dx; cropRect.bottom += dy }
                    }
                    clampCropRect()
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragMode = -1
                    return true
                }
            }
            return super.onTouchEvent(event)
        }

        private fun hitMode(x: Float, y: Float): Int {
            val radius = dp(36).toFloat()
            val corners = listOf(
                cropRect.left to cropRect.top,
                cropRect.right to cropRect.top,
                cropRect.left to cropRect.bottom,
                cropRect.right to cropRect.bottom,
            )
            corners.forEachIndexed { i, (cx, cy) ->
                if (abs(x - cx) <= radius && abs(y - cy) <= radius) return i + 1
            }
            return if (cropRect.contains(x, y)) 0 else -1
        }

        private fun clampCropRect() {
            val imageRect = currentImageRect()
            val minSize = dp(40).toFloat()
            cropRect.left = cropRect.left.coerceIn(imageRect.left, imageRect.right - minSize)
            cropRect.right = cropRect.right.coerceIn(cropRect.left + minSize, imageRect.right)
            cropRect.top = cropRect.top.coerceIn(imageRect.top, imageRect.bottom - minSize)
            cropRect.bottom = cropRect.bottom.coerceIn(cropRect.top + minSize, imageRect.bottom)
            if (cropRect.width() > imageRect.width()) {
                cropRect.right = imageRect.right
                cropRect.left = cropRect.right - imageRect.width()
            }
            if (cropRect.height() > imageRect.height()) {
                cropRect.bottom = imageRect.bottom
                cropRect.top = cropRect.bottom - imageRect.height()
            }
        }
    }

    // ------------------------------------------------------------------
    // Touch handling (zoom / pan / swipe / tap)
    // ------------------------------------------------------------------

    private fun handleTouch(event: MotionEvent) {
        if (cropMode) return
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y
                dragStartX = event.x
                dragStartY = event.y
                downTime = event.eventTime
                moved = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount != 1) {
                    if (event.pointerCount > 0) {
                        lastX = event.getX(0)
                        lastY = event.getY(0)
                        dragStartX = lastX
                        dragStartY = lastY
                        moved = true
                    }
                    return
                }
                val dx = event.x - lastX
                val dy = event.y - lastY
                if (abs(event.x - dragStartX) > dp(8) || abs(event.y - dragStartY) > dp(8)) {
                    moved = true
                }
                if (isZoomed()) {
                    matrix.postTranslate(dx, dy)
                    clampMatrix()
                    imageView.imageMatrix = matrix
                }
                lastX = event.x
                lastY = event.y
            }
            MotionEvent.ACTION_UP -> {
                if (event.pointerCount == 1) {
                    val horizontalDrag = event.x - dragStartX
                    if (!moved && event.eventTime - downTime < 300) {
                        val now = event.eventTime
                        if (now - lastTapTime < 350) {
                            if (isZoomed()) {
                                resetToFit()
                            } else {
                                zoomAt(event.x, event.y, 2.5f)
                            }
                            lastTapTime = 0L
                        } else {
                            lastTapTime = now
                            if (!editorOpen) toggleChrome()
                        }
                    } else if (!isZoomed() && abs(horizontalDrag) > dp(80)) {
                        // Swipe left goes to the next image, right to the previous.
                        if (horizontalDrag < 0 && index < uris.lastIndex) {
                            show(index + 1)
                        } else if (horizontalDrag > 0 && index > 0) {
                            show(index - 1)
                        }
                        lastTapTime = 0L
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> lastTapTime = 0L
        }
    }

    private fun currentScale(): Float {
        val values = FloatArray(9)
        matrix.getValues(values)
        return hypot(values[Matrix.MSCALE_X], values[Matrix.MSKEW_Y])
    }

    private fun isZoomed(): Boolean = fitScale > 0f && currentScale() > fitScale * 1.02f

    private fun zoomAt(x: Float, y: Float, targetZoom: Float) {
        if (fitScale <= 0f) return
        val factor = (fitScale * targetZoom / currentScale()).coerceIn(1f, MAX_ZOOM)
        matrix.postScale(factor, factor, x, y)
        clampMatrix()
        imageView.imageMatrix = matrix
    }

    private fun resetToFit() {
        matrix.reset()
        if (imgW == 0 || imgH == 0 || imageView.width == 0 || imageView.height == 0) {
            imageView.imageMatrix = matrix
            return
        }
        fitScale = min(
            imageView.width.toFloat() / imgW,
            imageView.height.toFloat() / imgH,
        )
        matrix.postScale(fitScale, fitScale)
        matrix.postTranslate(
            (imageView.width - imgW * fitScale) / 2f,
            (imageView.height - imgH * fitScale) / 2f,
        )
        imageView.imageMatrix = matrix
    }

    private fun clampMatrix() {
        if (imgW == 0 || imageView.width == 0) return
        val rect = RectF(0f, 0f, imgW.toFloat(), imgH.toFloat())
        matrix.mapRect(rect)
        var dx = 0f
        var dy = 0f
        if (rect.width() <= imageView.width) {
            dx = (imageView.width - rect.width()) / 2f - rect.left
        } else if (rect.left > 0f) {
            dx = -rect.left
        } else if (rect.right < imageView.width) {
            dx = imageView.width - rect.right
        }
        if (rect.height() <= imageView.height) {
            dy = (imageView.height - rect.height()) / 2f - rect.top
        } else if (rect.top > 0f) {
            dy = -rect.top
        } else if (rect.bottom < imageView.height) {
            dy = imageView.height - rect.bottom
        }
        if (dx != 0f || dy != 0f) {
            matrix.postTranslate(dx, dy)
        }
    }

    private fun showToast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val EXTRA_URIS = "com.wisso.wizefiles.extra.ImageViewer.URIS"
        private const val EXTRA_INDEX = "com.wisso.wizefiles.extra.ImageViewer.INDEX"
        private const val KEY_INDEX = "com.wisso.wizefiles.extra.ImageViewer.KEY_INDEX"
        private const val MAX_ZOOM = 6f

        fun createIntent(context: Context, uris: List<Uri>, index: Int): Intent =
            Intent(context, ImageViewerActivity::class.java)
                .putStringArrayListExtra(EXTRA_URIS, ArrayList(uris.map { it.toString() }))
                .putExtra(EXTRA_INDEX, index)
    }
}
