// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.mediapreview

import com.wisso.wizefiles.core.files.mime.isImage
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.WindowManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.viewModels
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.wisso.wizefiles.R
import com.wisso.wizefiles.core.app.BaseThemedActivity
import com.wisso.wizefiles.core.files.model.loadFileItem
import com.wisso.wizefiles.core.files.provider.legacy.fileProviderUri
import com.wisso.wizefiles.databinding.ActivityMediaPreviewBinding
import com.wisso.wizefiles.feature.details.FilePropertiesDialogFragment
import com.wisso.wizefiles.feature.filebrowser.EXTRA_EXTERNAL_DISPLAY_NAME
import com.wisso.wizefiles.feature.internalviewer.InternalOpenPolicy
import com.wisso.wizefiles.feature.playback.FallbackMediaPlayer
import com.wisso.wizefiles.provider.archive.isArchivePath
import com.wisso.wizefiles.storage.path.toLegacyPathOrNull
import com.wisso.wizefiles.util.createSendStreamIntent
import com.wisso.wizefiles.util.createViewIntent
import com.wisso.wizefiles.util.extraPath
import com.wisso.wizefiles.util.showToast
import com.wisso.wizefiles.util.startActivitySafe
import com.wisso.wizefiles.util.withChooser
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@UnstableApi
class MediaPreviewActivity : BaseThemedActivity() {
    private lateinit var binding: ActivityMediaPreviewBinding
    private lateinit var items: MutableList<MediaPreviewItem>
    private lateinit var pagerAdapter: MediaPreviewPagerAdapter
    private val stateModel: MediaPreviewStateViewModel by viewModels()
    private var sessionId: String? = null
    private var currentIndex = 0
    private var player: FallbackMediaPlayer? = null
    private var activeVideoIndex: Int? = null
    private var isFullscreen = false
    private val externalSubtitles = mutableMapOf<Int, android.net.Uri>()
    private val embeddedSubtitleLanguages = mutableMapOf<Int, String>()
    private var autoPlayNextVideo = true
    private var pendingEditBitmap: android.graphics.Bitmap? = null
    private var pendingEditBytes: ByteArray? = null
    private val pendingEditLabels = mutableListOf<String>()
    private var pendingPreviewView: ImageView? = null
    private var pendingPanelView: LinearLayout? = null
    private var pendingEditsTextView: TextView? = null
    private var pendingToggleButton: Button? = null

    private val currentItem: MediaPreviewItem
        get() = items[currentIndex]

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val launch = resolveLaunch() ?: run {
            finish()
            return
        }
        sessionId = launch.first
        items = launch.second.items.toMutableList()
        currentIndex = savedInstanceState?.getInt(STATE_INDEX)
            ?.coerceIn(items.indices)
            ?: launch.second.initialIndex.coerceIn(items.indices)
        if (savedInstanceState != null) {
            stateModel.pageStates.setRotation(
                currentIndex,
                savedInstanceState.getFloat(STATE_ROTATION)
            )
            stateModel.pageStates.setPlayback(
                currentIndex,
                MediaPreviewPlaybackState(
                    positionMs = savedInstanceState.getLong(STATE_PLAYBACK_POSITION),
                    playWhenReady = savedInstanceState.getBoolean(STATE_PLAY_WHEN_READY, true),
                    speed = savedInstanceState.getFloat(STATE_PLAYBACK_SPEED, 1f)
                )
            )
        }
        isFullscreen = savedInstanceState?.getBoolean(STATE_FULLSCREEN) ?: false

        binding = ActivityMediaPreviewBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBarInsets()
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (isFullscreen) {
                        setFullscreen(false)
                    } else {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        )

        pagerAdapter = MediaPreviewPagerAdapter(
            items = items,
            rotationFor = stateModel.pageStates::rotationFor,
            onOpenExternally = ::openExternally,
            onPageBound = { position ->
                if (position == currentIndex) {
                    updatePagerInputForCurrentPage()
                    if (
                        lifecycle.currentState.isAtLeast(
                            androidx.lifecycle.Lifecycle.State.STARTED
                        )
                    ) {
                        preparePlayer()
                    }
                }
            },
            onZoomStateChanged = { position, isAtBaseZoom ->
                if (position == currentIndex) {
                    binding.mediaPager.isUserInputEnabled = isAtBaseZoom
                }
            }
        )
        binding.mediaPager.adapter = pagerAdapter
        binding.mediaPager.setCurrentItem(currentIndex, false)
        binding.mediaPager.registerOnPageChangeCallback(
            object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    if (position == currentIndex) return
                    releasePlayer()
                    currentIndex = position
                    updateCurrentPage()
                }
            }
        )
        setupPhotoEditorBar()
        updateCurrentPage()
        if (isFullscreen) setFullscreen(true)
    }

    override fun onStart() {
        super.onStart()
        if (
            ::items.isInitialized &&
            currentTarget() == InternalOpenPolicy.Target.VIDEO_PREVIEW
        ) {
            preparePlayer()
        }
    }

    override fun onStop() {
        releasePlayer()
        super.onStop()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_media_preview, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        val target = currentTarget()
        menu.findItem(R.id.action_media_rotate)?.isVisible =
            target == InternalOpenPolicy.Target.IMAGE_PREVIEW
        val isVideo = target == InternalOpenPolicy.Target.VIDEO_PREVIEW
        menu.findItem(R.id.action_media_speed)?.isVisible = isVideo
        menu.findItem(R.id.action_media_subtitles)?.isVisible = isVideo
        menu.findItem(R.id.action_media_auto_next)?.apply {
            isVisible = isVideo
            isChecked = autoPlayNextVideo
        }
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        when (item.itemId) {
            android.R.id.home -> {
                onBackPressedDispatcher.onBackPressed()
                true
            }
            R.id.action_media_rotate -> {
                val rotation = stateModel.pageStates.rotateClockwise(currentIndex)
                pagerAdapter.setRotation(currentIndex, rotation)
                true
            }
            R.id.action_media_share -> {
                shareCurrent()
                true
            }
            R.id.action_media_speed -> {
                showPlaybackSpeedDialog()
                true
            }
            R.id.action_media_subtitles -> {
                showSubtitleDialog()
                true
            }
            R.id.action_media_auto_next -> {
                autoPlayNextVideo = !autoPlayNextVideo
                item.isChecked = autoPlayNextVideo
                true
            }
            R.id.action_media_properties -> {
                showProperties()
                true
            }
            R.id.action_media_open_with -> {
                openExternally(currentItem)
                true
            }
            else -> super.onOptionsItemSelected(item)
        }

    override fun onSaveInstanceState(outState: Bundle) {
        if (::items.isInitialized) {
            snapshotActivePlayer()
            val playbackState = stateModel.pageStates.playbackFor(currentIndex)
            outState.putInt(STATE_INDEX, currentIndex)
            outState.putFloat(STATE_ROTATION, stateModel.pageStates.rotationFor(currentIndex))
            outState.putLong(STATE_PLAYBACK_POSITION, playbackState.positionMs)
            outState.putBoolean(STATE_PLAY_WHEN_READY, playbackState.playWhenReady)
            outState.putFloat(STATE_PLAYBACK_SPEED, playbackState.speed)
            outState.putBoolean(STATE_FULLSCREEN, isFullscreen)
        }
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        releasePlayer()
        if (::binding.isInitialized) {
            binding.mediaPager.adapter = null
        }
        if (::pagerAdapter.isInitialized) {
            pagerAdapter.recycleAll()
        }
        clearPendingPhotoEdits()
        if (isFinishing) MediaPreviewSessionStore.remove(sessionId)
        super.onDestroy()
    }

    /** The photo tools only apply to images, so the bar is hidden for videos and other media. */
    private fun updatePhotoEditorBarVisibility() {
        binding.photoEditorBar.isVisible = !isFullscreen && currentItem.mimeType.isImage
    }

    private fun setupPhotoEditorBar() {
        updatePhotoEditorBarVisibility()
        binding.btnPhotoRotate.setOnClickListener {
            val next = (stateModel.pageStates.rotationFor(currentIndex) + 90f) % 360f
            stateModel.pageStates.setRotation(currentIndex, next)
            pagerAdapter.notifyItemChanged(currentIndex)
            showToast("چرخش ${next.toInt()}°")
        }
        binding.btnPhotoFlip.setOnClickListener {
            val choices = arrayOf("برعکس افقی", "برعکس عمودی")
            MaterialAlertDialogBuilder(this)
                .setTitle("برعکس کردن تصویر")
                .setItems(choices) { _, which ->
                    applyAndSavePhotoEdit(choices[which]) { bmp ->
                        com.wisso.wizefiles.feature.filebrowser.PhotoEditorHelper.flip(
                            bmp,
                            horizontal = which == 0,
                            vertical = which == 1
                        )
                    }
                }
                .setNegativeButton(R.string.close, null)
                .show()
        }
        binding.btnPhotoFilter.setOnClickListener {
            val filters = arrayOf("اصلی", "سیاه‌وسفید", "سپیا", "گرم", "سرد", "قدیمی", "زنده")
            val presets = com.wisso.wizefiles.feature.filebrowser.PhotoFilterPreset.values()
            MaterialAlertDialogBuilder(this)
                .setTitle("فیلتر عکس")
                .setItems(filters) { _, which ->
                    val preset = presets[which]
                    applyAndSavePhotoEdit("فیلتر ${filters[which]}") { bmp ->
                        com.wisso.wizefiles.feature.filebrowser.PhotoEditorHelper.applyAdjustments(
                            bmp,
                            com.wisso.wizefiles.feature.filebrowser.PhotoAdjustments(filter = preset)
                        )
                    }
                }
                .setNegativeButton(R.string.close, null)
                .show()
        }
        binding.btnPhotoEditSave.setOnClickListener {
            openPhotoEditorActionsDialog()
        }
    }

    private fun openPhotoEditorActionsDialog() {
        val actions = arrayOf(
            "چرخش ۹۰° و ذخیره کپی",
            "تنظیم دستی حجم عکس (کیلوبایت)",
            "افزایش روشنایی (+25)",
            "افزایش کنتراست (1.25x)",
            "تغییر اندازه به ۵۰٪",
            "واترمارک «مدیریت پیشرفته»",
            "فیلتر سیاه‌وسفید و ذخیره",
            "فیلتر سپیا و ذخیره",
            "فیلتر زنده و ذخیره"
        )
        MaterialAlertDialogBuilder(this)
            .setTitle("ویرایشگر حرفه‌ای عکس")
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> applyAndSavePhotoEdit("چرخش ۹۰°") {
                        com.wisso.wizefiles.feature.filebrowser.PhotoEditorHelper.rotate(it, 90f)
                    }
                    1 -> showTargetSizeCompressionDialog()
                    2 -> applyAndSavePhotoEdit("افزایش روشنایی") {
                        com.wisso.wizefiles.feature.filebrowser.PhotoEditorHelper.applyAdjustments(
                            it,
                            com.wisso.wizefiles.feature.filebrowser.PhotoAdjustments(brightness = 25f)
                        )
                    }
                    3 -> applyAndSavePhotoEdit("افزایش کنتراست") {
                        com.wisso.wizefiles.feature.filebrowser.PhotoEditorHelper.applyAdjustments(
                            it,
                            com.wisso.wizefiles.feature.filebrowser.PhotoAdjustments(contrast = 1.25f)
                        )
                    }
                    4 -> applyAndSavePhotoEdit("تغییر اندازه ۵۰٪") {
                        com.wisso.wizefiles.feature.filebrowser.PhotoEditorHelper.resizeByPercent(it, 50)
                    }
                    5 -> applyAndSavePhotoEdit("واترمارک") {
                        com.wisso.wizefiles.feature.filebrowser.PhotoEditorHelper.addWatermark(it, "مدیریت پیشرفته")
                    }
                    6 -> applyAndSavePhotoEdit("فیلتر سیاه‌وسفید") {
                        com.wisso.wizefiles.feature.filebrowser.PhotoEditorHelper.applyAdjustments(
                            it,
                            com.wisso.wizefiles.feature.filebrowser.PhotoAdjustments(
                                filter = com.wisso.wizefiles.feature.filebrowser.PhotoFilterPreset.GRAYSCALE
                            )
                        )
                    }
                    7 -> applyAndSavePhotoEdit("فیلتر سپیا") {
                        com.wisso.wizefiles.feature.filebrowser.PhotoEditorHelper.applyAdjustments(
                            it,
                            com.wisso.wizefiles.feature.filebrowser.PhotoAdjustments(
                                filter = com.wisso.wizefiles.feature.filebrowser.PhotoFilterPreset.SEPIA
                            )
                        )
                    }
                    8 -> applyAndSavePhotoEdit("فیلتر زنده") {
                        com.wisso.wizefiles.feature.filebrowser.PhotoEditorHelper.applyAdjustments(
                            it,
                            com.wisso.wizefiles.feature.filebrowser.PhotoAdjustments(
                                filter = com.wisso.wizefiles.feature.filebrowser.PhotoFilterPreset.VIVID
                            )
                        )
                    }
                }
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun showTargetSizeCompressionDialog() {
        val rawPath = currentItem.path.toLegacyPathOrNull()?.toString()
        if (rawPath.isNullOrBlank()) {
            showToast("این تصویر قابل فشرده‌سازی نیست")
            return
        }
        val sourceFile = java.io.File(rawPath)
        if (!sourceFile.exists() || !sourceFile.canRead()) {
            showToast("فایل تصویر یافت نشد")
            return
        }
        val input = android.widget.EditText(this).apply {
            hint = "مثال: 200 (حجم هدف به کیلوبایت)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setPadding(48, 32, 48, 32)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("تنظیم دستی حجم عکس (KB)")
            .setMessage("حداکثر حجم دلخواه را به کیلوبایت وارد کنید (حداقل ۱۰ کیلوبایت):")
            .setView(input)
            .setPositiveButton("پیش‌نمایش فشرده‌سازی") { _, _ ->
                val kb = input.text?.toString()?.trim()?.toLongOrNull()
                if (kb == null || kb < 10L) {
                    showToast("لطفاً عددی بزرگ‌تر یا مساوی ۱۰ وارد کنید")
                    return@setPositiveButton
                }
                lifecycleScope.launch {
                    val pending = withContext(Dispatchers.IO) {
                        try {
                            val bmp = android.graphics.BitmapFactory.decodeFile(sourceFile.absolutePath)
                                ?: return@withContext null
                            val bytes = com.wisso.wizefiles.feature.filebrowser.PhotoEditorHelper
                                .compressToTargetSize(bmp, kb * 1024L)
                            bmp.recycle()
                            val preview = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                ?: return@withContext null
                            preview to bytes
                        } catch (_: Exception) {
                            null
                        }
                    }
                    if (pending != null) {
                        val previous = pendingEditBitmap
                        pendingEditBitmap = pending.first
                        pendingEditBytes = pending.second
                        if (previous != null && previous !== pending.first) previous.recycle()
                        pendingEditLabels.add("فشرده‌سازی تا ${kb}KB")
                        showPendingEditorUi()
                        showToast("پیش‌نمایش فشرده‌سازی آماده است — برای ذخیره «ذخیره عکس» را بزنید")
                    } else {
                        showToast("خطا در فشرده‌سازی تصویر")
                    }
                }
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun applyAndSavePhotoEdit(
        label: String,
        transform: (android.graphics.Bitmap) -> android.graphics.Bitmap
    ) {
        val rawPath = currentItem.path.toLegacyPathOrNull()?.toString()
        if (rawPath.isNullOrBlank()) {
            showToast("این تصویر قابل ویرایش نیست")
            return
        }
        val sourceFile = java.io.File(rawPath)
        if (!sourceFile.exists() || !sourceFile.canRead()) {
            showToast("فایل تصویر یافت نشد")
            return
        }
        // Preview-first editing: the change is applied to the on-screen
        // bitmap only. Nothing is written to disk until the user presses
        // "Save photo" in the pending-edits panel.
        lifecycleScope.launch {
            val edited = withContext(Dispatchers.IO) {
                try {
                    val source = pendingEditBitmap
                        ?: android.graphics.BitmapFactory.decodeFile(sourceFile.absolutePath)
                        ?: return@withContext null
                    transform(source)
                } catch (_: Exception) {
                    null
                }
            }
            if (edited == null) {
                showToast("خطا در اعمال ویرایش")
                return@launch
            }
            val previous = pendingEditBitmap
            pendingEditBitmap = edited
            pendingEditBytes = null
            if (previous != null && previous !== edited) previous.recycle()
            pendingEditLabels.add(label)
            showPendingEditorUi()
            showToast("$label اعمال شد — هنوز ذخیره نشده است")
        }
    }

    private fun showPendingEditorUi() {
        val root = findViewById<ViewGroup>(android.R.id.content) ?: return
        if (pendingPreviewView == null) {
            val density = resources.displayMetrics.density
            val padding = (12 * density).toInt()
            val preview = ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setBackgroundColor(android.graphics.Color.BLACK)
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            root.addView(preview)
            pendingPreviewView = preview

            val panel = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(0xE6212121.toInt())
                setPadding(padding, padding / 2, padding, padding)
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM
                )
            }
            val summary = TextView(this).apply {
                setTextColor(android.graphics.Color.WHITE)
                textSize = 13f
            }
            panel.addView(summary)
            pendingEditsTextView = summary
            val buttonRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            fun panelButton(label: String, action: () -> Unit): Button =
                Button(this@MediaPreviewActivity).apply {
                    text = label
                    isAllCaps = false
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                    )
                    setOnClickListener { action() }
                }
            buttonRow.addView(panelButton("ذخیره عکس") { savePendingPhotoEdit() })
            buttonRow.addView(panelButton("دور انداختن") { discardPendingPhotoEdits() })
            val toggleButton = panelButton("پنهان‌کردن پیش‌نمایش") { togglePendingPreview() }
            pendingToggleButton = toggleButton
            buttonRow.addView(toggleButton)
            panel.addView(buttonRow)
            root.addView(panel)
            pendingPanelView = panel
        }
        pendingEditBitmap?.let { pendingPreviewView?.setImageBitmap(it) }
        pendingPreviewView?.visibility = View.VISIBLE
        pendingPanelView?.visibility = View.VISIBLE
        pendingToggleButton?.text = "پنهان‌کردن پیش‌نمایش"
        updatePendingEditsSummary()
    }

    private fun hidePendingEditorUi() {
        pendingPreviewView?.visibility = View.GONE
        pendingPanelView?.visibility = View.GONE
    }

    private fun togglePendingPreview() {
        val preview = pendingPreviewView ?: return
        if (preview.visibility == View.VISIBLE) {
            preview.visibility = View.GONE
            pendingToggleButton?.text = "نمایش پیش‌نمایش"
        } else {
            pendingEditBitmap?.let { preview.setImageBitmap(it) }
            preview.visibility = View.VISIBLE
            pendingToggleButton?.text = "پنهان‌کردن پیش‌نمایش"
        }
    }

    private fun updatePendingEditsSummary() {
        val summaryView = pendingEditsTextView ?: return
        summaryView.text = if (pendingEditLabels.isEmpty()) {
            "تغییری اعمال نشده است."
        } else {
            buildString {
                append("تغییرات اعمال‌شده (هنوز ذخیره نشده‌اند):")
                pendingEditLabels.forEachIndexed { index, label ->
                    append("\n${index + 1}. $label")
                }
            }
        }
    }

    private fun savePendingPhotoEdit() {
        val bitmap = pendingEditBitmap ?: run {
            showToast("تغییری برای ذخیره نیست")
            return
        }
        val rawPath = currentItem.path.toLegacyPathOrNull()?.toString()
        if (rawPath.isNullOrBlank()) {
            showToast("این تصویر قابل ذخیره نیست")
            return
        }
        val sourceFile = java.io.File(rawPath)
        showToast("در حال ذخیره عکس…")
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) {
                try {
                    val bytes = pendingEditBytes ?: java.io.ByteArrayOutputStream().also { stream ->
                        bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, stream)
                    }.toByteArray()
                    com.wisso.wizefiles.feature.filebrowser.PhotoEditorHelper.saveSafely(
                        sourceFile,
                        bytes
                    )
                } catch (_: Exception) {
                    null
                }
            }
            if (saved != null) {
                showToast("ذخیره شد: ${saved.name}")
                discardPendingPhotoEdits()
            } else {
                showToast("خطا در ذخیره تصویر")
            }
        }
    }

    private fun discardPendingPhotoEdits() {
        clearPendingPhotoEdits()
        hidePendingEditorUi()
        showToast("تغییرات دور انداخته شد")
    }

    private fun clearPendingPhotoEdits() {
        pendingEditBitmap?.recycle()
        pendingEditBitmap = null
        pendingEditBytes = null
        pendingEditLabels.clear()
    }

    private fun resolveLaunch(): Pair<String?, MediaPreviewSession>? {
        val requestedSessionId = intent.getStringExtra(MediaPreviewIntents.EXTRA_SESSION_ID)
        val session = MediaPreviewSessionStore.get(requestedSessionId)
        if (session != null && session.items.isNotEmpty()) return requestedSessionId to session
        val fallback = MediaPreviewIntents.fallbackItem(
            intent.extraPath,
            intent.type,
            intent.getStringExtra(EXTRA_EXTERNAL_DISPLAY_NAME)
        ) ?: return null
        return null to MediaPreviewSession(listOf(fallback), 0)
    }

    private fun updateCurrentPage() {
        clearPendingPhotoEdits()
        hidePendingEditorUi()
        updatePhotoEditorBarVisibility()
        supportActionBar?.title = currentItem.userFacingName
        supportActionBar?.subtitle = if (items.size > 1) {
            getString(R.string.media_preview_position, currentIndex + 1, items.size)
        } else {
            null
        }
        pagerAdapter.setRotation(
            currentIndex,
            stateModel.pageStates.rotationFor(currentIndex)
        )
        updatePagerInputForCurrentPage()
        invalidateOptionsMenu()
        if (
            currentTarget() == InternalOpenPolicy.Target.VIDEO_PREVIEW &&
            lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
        ) {
            preparePlayer()
        }
    }

    private fun currentTarget(): InternalOpenPolicy.Target {
        val path = legacyPathOrNull(currentItem)
            ?: return InternalOpenPolicy.Target.EXTERNAL_APP
        return InternalOpenPolicy.targetFor(
            currentItem.mimeType,
            path.isArchivePath,
            currentItem.userFacingName
        )
    }

    private fun preparePlayer() {
        if (
            currentTarget() != InternalOpenPolicy.Target.VIDEO_PREVIEW ||
            !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
        ) {
            return
        }
        val page = pagerAdapter.pageAt(currentIndex) ?: return
        if (player != null && activeVideoIndex == currentIndex) {
            page.playerView.player = player
            return
        }
        releasePlayer()
        val legacyPath = legacyPathOrNull(currentItem) ?: run {
            page.showError(R.string.media_preview_unavailable)
            return
        }
        val preparingIndex = currentIndex
        val playbackState = stateModel.pageStates.playbackFor(preparingIndex)
        player = FallbackMediaPlayer.create(
            context = this,
            audioAttributes = AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build()
        ).also { fallbackPlayer ->
            activeVideoIndex = preparingIndex
            page.playerView.setFullscreenButtonClickListener(::setFullscreen)
            page.playerView.player = fallbackPlayer
            fallbackPlayer.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    if (player === fallbackPlayer && currentIndex == preparingIndex) {
                        if (isFullscreen) setFullscreen(false)
                        releasePlayer()
                        page.showError(R.string.media_preview_video_failed)
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (player !== fallbackPlayer) return
                    if (isPlaying) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (player === fallbackPlayer && currentIndex == preparingIndex) {
                        page.setLoading(playbackState == Player.STATE_BUFFERING)
                        if (playbackState == Player.STATE_ENDED && autoPlayNextVideo) {
                            advanceToNextVideo()
                        }
                    }
                }
            })
            val mediaItemBuilder = ExoMediaItem.Builder()
                .setUri(legacyPath.fileProviderUri)
                .setMimeType(currentItem.mimeType.value)
            externalSubtitles[preparingIndex]?.let { subtitleUri ->
                val subtitleExtension = subtitleUri.lastPathSegment
                    ?.substringAfterLast('.', "")
                    .orEmpty()
                    .lowercase()
                val subtitleMime = when (subtitleExtension) {
                    "vtt" -> MimeTypes.TEXT_VTT
                    "ass", "ssa" -> "text/x-ssa"
                    else -> MimeTypes.APPLICATION_SUBRIP
                }
                mediaItemBuilder.setSubtitleConfigurations(
                    listOf(
                        ExoMediaItem.SubtitleConfiguration.Builder(subtitleUri)
                            .setMimeType(subtitleMime)
                            .build()
                    )
                )
            }
            fallbackPlayer.setMediaItem(mediaItemBuilder.build())
            embeddedSubtitleLanguages[preparingIndex]?.let { language ->
                runCatching {
                    fallbackPlayer.trackSelectionParameters =
                        fallbackPlayer.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                            .setPreferredTextLanguage(language)
                            .build()
                }
            }
            fallbackPlayer.seekTo(playbackState.positionMs)
            fallbackPlayer.setPlaybackSpeed(playbackState.speed)
            fallbackPlayer.playWhenReady = playbackState.playWhenReady
            fallbackPlayer.prepare()
        }
    }

    private fun snapshotActivePlayer() {
        val activePlayer = player ?: return
        val index = activeVideoIndex ?: return
        stateModel.pageStates.setPlayback(
            index,
            MediaPreviewPlaybackState(
                positionMs = activePlayer.currentPosition,
                playWhenReady = activePlayer.playWhenReady,
                speed = activePlayer.playbackParameters.speed
            )
        )
    }

    private fun releasePlayer() {
        val activePlayer = player ?: return
        snapshotActivePlayer()
        activeVideoIndex?.let { pagerAdapter.pageAt(it)?.playerView?.player = null }
        activePlayer.release()
        player = null
        activeVideoIndex = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun advanceToNextVideo() {
        val nextIndex = (currentIndex + 1 until items.size).firstOrNull { index ->
            val item = items[index]
            val path = legacyPathOrNull(item) ?: return@firstOrNull false
            InternalOpenPolicy.targetFor(
                item.mimeType,
                path.isArchivePath,
                item.userFacingName
            ) == InternalOpenPolicy.Target.VIDEO_PREVIEW
        } ?: return
        binding.mediaPager.setCurrentItem(nextIndex, true)
    }

    private fun findExternalSubtitles(
        legacyPath: java.nio.file.Path
    ): List<Pair<android.net.Uri, String>> {
        val fileName = legacyPath.fileName?.toString().orEmpty()
        val baseName = fileName.substringBeforeLast('.', fileName)
        if (baseName.isBlank()) return emptyList()
        val extensions = listOf("srt", "vtt", "ass", "ssa", "SRT", "VTT", "ASS", "SSA")
        return extensions.mapNotNull { extension ->
            val candidate = runCatching {
                legacyPath.resolveSibling("$baseName.$extension")
            }.getOrNull() ?: return@mapNotNull null
            if (runCatching { java.nio.file.Files.exists(candidate) }.getOrDefault(false)) {
                candidate.fileProviderUri to candidate.fileName.toString()
            } else {
                null
            }
        }
    }

    private fun showSubtitleDialog() {
        val legacyPath = legacyPathOrNull(currentItem) ?: return
        val external = findExternalSubtitles(legacyPath)
        val embeddedLanguages = runCatching {
            val currentPlayer = player ?: return@runCatching emptyList<String>()
            currentPlayer.currentTracks.groups
                .filter { it.type == C.TRACK_TYPE_TEXT }
                .flatMap { group ->
                    (0 until group.length).mapNotNull { trackIndex ->
                        runCatching { group.mediaTrackGroup.getFormat(trackIndex).language }
                            .getOrNull()
                    }
                }
                .distinct()
        }.getOrDefault(emptyList())
        if (external.isEmpty() && embeddedLanguages.isEmpty()) {
            showToast(getString(R.string.media_preview_no_subtitle_found))
            return
        }
        val labels = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()
        labels += getString(R.string.media_preview_subtitle_none)
        actions += {
            externalSubtitles.remove(currentIndex)
            embeddedSubtitleLanguages.remove(currentIndex)
            releasePlayer()
            preparePlayer()
        }
        external.forEach { (uri, label) ->
            labels += label
            actions += {
                externalSubtitles[currentIndex] = uri
                embeddedSubtitleLanguages.remove(currentIndex)
                releasePlayer()
                preparePlayer()
            }
        }
        embeddedLanguages.forEach { language ->
            labels += language
            actions += {
                embeddedSubtitleLanguages[currentIndex] = language
                externalSubtitles.remove(currentIndex)
                releasePlayer()
                preparePlayer()
            }
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.media_preview_subtitles)
            .setItems(labels.toTypedArray()) { dialog, which ->
                actions.getOrNull(which)?.invoke()
                dialog.dismiss()
            }
            .show()
    }

    private fun showPlaybackSpeedDialog() {
        val speeds = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        val labels = speeds.map {
            getString(R.string.media_preview_speed_value, it.toString().removeSuffix(".0"))
        }.toTypedArray()
        val playbackState = stateModel.pageStates.playbackFor(currentIndex)
        val currentSpeed = player?.playbackParameters?.speed ?: playbackState.speed
        val checked = speeds.indices.minByOrNull { abs(speeds[it] - currentSpeed) } ?: 2
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.media_preview_speed)
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                val speed = speeds[which]
                stateModel.pageStates.setPlayback(
                    currentIndex,
                    stateModel.pageStates.playbackFor(currentIndex).copy(speed = speed)
                )
                player?.setPlaybackSpeed(speed)
                dialog.dismiss()
            }
            .show()
    }

    private fun updatePagerInputForCurrentPage() {
        binding.mediaPager.isUserInputEnabled =
            currentTarget() != InternalOpenPolicy.Target.IMAGE_PREVIEW ||
                pagerAdapter.pageAt(currentIndex)?.isAtBaseZoom() != false
    }

    private fun setFullscreen(fullscreen: Boolean) {
        isFullscreen = fullscreen
        updatePhotoEditorBarVisibility()
        binding.toolbar.isVisible = !fullscreen
        WindowCompat.setDecorFitsSystemWindows(window, !fullscreen)
        val controller = WindowCompat.getInsetsController(window, binding.root)
        if (fullscreen) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        ViewCompat.requestApplyInsets(binding.root)
    }

    private fun shareCurrent() {
        val legacyPath = legacyPathOrNull(currentItem) ?: run {
            showToast(R.string.media_preview_unavailable)
            return
        }
        startActivitySafe(
            legacyPath.fileProviderUri
                .createSendStreamIntent(currentItem.mimeType)
                .withChooser(getString(R.string.media_preview_share))
        )
    }

    private fun openExternally(item: MediaPreviewItem) {
        val legacyPath = legacyPathOrNull(item) ?: run {
            showToast(R.string.media_preview_unavailable)
            return
        }
        startActivitySafe(
            legacyPath.fileProviderUri
                .createViewIntent(item.mimeType)
                .withChooser(getString(R.string.media_preview_open_with))
        )
    }

    private fun showProperties() {
        val cached = currentItem.fileItem
        if (cached != null) {
            FilePropertiesDialogFragment.show(cached, this)
            return
        }
        val requestedIndex = currentIndex
        val requestedItem = currentItem
        pagerAdapter.pageAt(requestedIndex)?.setLoading(true)
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                try {
                    requestedItem.path.loadFileItem()
                } catch (exception: CancellationException) {
                    throw exception
                } catch (_: IOException) {
                    null
                } catch (_: RuntimeException) {
                    null
                }
            }
            pagerAdapter.pageAt(requestedIndex)?.setLoading(false)
            if (loaded == null) {
                if (currentIndex == requestedIndex) {
                    showToast(R.string.media_preview_properties_failed)
                }
            } else {
                items[requestedIndex] = requestedItem.copy(fileItem = loaded)
                if (
                    currentIndex == requestedIndex &&
                    !isFinishing &&
                    lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
                ) {
                    FilePropertiesDialogFragment.show(loaded, this@MediaPreviewActivity)
                }
            }
        }
    }

    private fun legacyPathOrNull(item: MediaPreviewItem) =
        try {
            item.path.toLegacyPathOrNull()
        } catch (_: RuntimeException) {
            null
        }

    private fun applySystemBarInsets() {
        val root = binding.root
        val initialLeft = root.paddingLeft
        val initialTop = root.paddingTop
        val initialRight = root.paddingRight
        val initialBottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.updatePadding(
                left = initialLeft + bars.left,
                top = initialTop + bars.top,
                right = initialRight + bars.right,
                bottom = initialBottom + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    companion object {
        private const val STATE_INDEX = "media_preview.index"
        private const val STATE_ROTATION = "media_preview.rotation"
        private const val STATE_PLAYBACK_POSITION = "media_preview.playback_position"
        private const val STATE_PLAY_WHEN_READY = "media_preview.play_when_ready"
        private const val STATE_PLAYBACK_SPEED = "media_preview.playback_speed"
        private const val STATE_FULLSCREEN = "media_preview.fullscreen"
    }
}
