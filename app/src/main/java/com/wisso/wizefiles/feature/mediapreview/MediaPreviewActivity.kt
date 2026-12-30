// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.mediapreview

import com.wisso.wizefiles.core.files.mime.isImage
import android.content.pm.ActivityInfo
import android.content.ContentValues
import android.app.PictureInPictureParams
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.provider.MediaStore
import android.os.Build
import android.os.SystemClock
import android.util.Rational
import android.view.MotionEvent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Menu
import android.view.MenuItem
import android.view.WindowManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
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
import com.wisso.wizefiles.feature.audioplayer.AudioPlaybackController
import com.wisso.wizefiles.feature.audioplayer.AudioPlayerIntents
import com.wisso.wizefiles.feature.playback.AudioFxDialog
import com.wisso.wizefiles.feature.playback.AudioFxEngine
import com.wisso.wizefiles.feature.playback.FallbackMediaPlayer
import com.wisso.wizefiles.provider.archive.isArchivePath
import com.wisso.wizefiles.storage.path.RawAppPath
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
    private var activePlayerView: View? = null
    private var pinchStartSpan = 0f
    private var pinchStartScale = 1f
    private var pinchStartMidX = 0f
    private var pinchStartMidY = 0f
    private var pinchStartTranslationX = 0f
    private var pinchStartTranslationY = 0f
    private var activeVideoIndex: Int? = null
    private var isFullscreen = false
    private val externalSubtitles = mutableMapOf<Int, android.net.Uri>()
    private val embeddedSubtitleLanguages = mutableMapOf<Int, String>()
    private var autoPlayNextVideo = true
    private val audioFxEngineDelegate = lazy { AudioFxEngine(applicationContext) }
    private val audioFxEngine: AudioFxEngine
        get() = audioFxEngineDelegate.value
    private var gestureMode = 0
    private var gestureDownX = 0f
    private var gestureDownY = 0f
    private var gestureStartVolume = 0
    private var gestureMaxVolume = 1
    private var gestureStartBrightness = 0.5f
    private var lastTapUpTimeMs = 0L
    private var lastTapPositionX = 0f
    private var longPressActive = false
    private var longPressSpeedBefore: Float? = null
    private val longPressRunnable = Runnable {
        val activePlayer = player ?: return@Runnable
        if (gestureMode != 0) return@Runnable
        longPressSpeedBefore = activePlayer.playbackParameters.speed
        activePlayer.setPlaybackSpeed(2f)
        longPressActive = true
        showGestureOverlay("2×")
    }
    private val hideGestureOverlayRunnable = Runnable { hideGestureOverlay() }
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
        if (!isInPictureInPictureMode) releasePlayer()
        super.onStop()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (
            currentTarget() == InternalOpenPolicy.Target.VIDEO_PREVIEW &&
            player?.isPlaying == true
        ) {
            enterPictureInPicture()
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode)
        binding.toolbar.isVisible = !isInPictureInPictureMode && !isFullscreen
        if (!isInPictureInPictureMode) invalidateOptionsMenu()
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
        menu.findItem(R.id.action_media_audio_tracks)?.isVisible = isVideo
        menu.findItem(R.id.action_media_screenshot)?.isVisible = isVideo
        menu.findItem(R.id.action_media_auto_next)?.apply {
            isVisible = isVideo
            isChecked = autoPlayNextVideo
        }
        menu.findItem(R.id.action_media_audio_fx)?.isVisible = isVideo
        menu.findItem(R.id.action_media_play_audio)?.isVisible = isVideo
        menu.findItem(R.id.action_media_pip)?.isVisible = isVideo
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
            R.id.action_media_audio_tracks -> {
                showAudioTrackDialog()
                true
            }
            R.id.action_media_screenshot -> {
                captureVideoScreenshot()
                true
            }
            R.id.action_media_auto_next -> {
                autoPlayNextVideo = !autoPlayNextVideo
                item.isChecked = autoPlayNextVideo
                true
            }
            R.id.action_media_audio_fx -> {
                AudioFxDialog.show(this) {
                    player?.let { audioFxEngine.applyFromPrefs(it) }
                }
                true
            }
            R.id.action_media_pip -> {
                enterPictureInPicture()
                true
            }
            R.id.action_media_play_audio -> {
                playCurrentAsAudio()
                true
            }
            R.id.action_media_open_url -> {
                showOpenUrlDialog()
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
        if (audioFxEngineDelegate.isInitialized()) audioFxEngineDelegate.value.release()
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
        if (path != null) {
            return InternalOpenPolicy.targetFor(
                currentItem.mimeType,
                path.isArchivePath,
                currentItem.userFacingName
            )
        }
        // Stream items (Open URL) have no local path; they open as video
        // (or image, when the URL clearly points to one) directly.
        return if (streamUriOrNull(currentItem) != null) {
            if (currentItem.mimeType.type == "image") {
                InternalOpenPolicy.Target.IMAGE_PREVIEW
            } else {
                InternalOpenPolicy.Target.VIDEO_PREVIEW
            }
        } else {
            InternalOpenPolicy.Target.EXTERNAL_APP
        }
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
        val legacyPath = legacyPathOrNull(currentItem)
        val mediaUri = legacyPath?.fileProviderUri ?: streamUriOrNull(currentItem) ?: run {
            page.showError(R.string.media_preview_unavailable)
            return
        }
        val preparingIndex = currentIndex
        val playbackState = stateModel.pageStates.playbackFor(preparingIndex)
        // Fresh opens resume from the persisted per-file position; in-session
        // state (page switches, rotation/process restore) still wins over it.
        val resumePositionMs = if (playbackState.positionMs > 0L) {
            0L
        } else {
            MediaPreviewResumeStore.savedPosition(this, currentItem)
        }
        val startPositionMs = if (playbackState.positionMs > 0L) {
            playbackState.positionMs
        } else {
            resumePositionMs
        }
        var resumeCandidateMs = resumePositionMs
        player = FallbackMediaPlayer.create(
            context = this,
            audioAttributes = AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build()
        ).also { fallbackPlayer ->
            activeVideoIndex = preparingIndex
            activePlayerView = page.playerView
            page.playerView.scaleX = 1f
            page.playerView.scaleY = 1f
            page.playerView.translationX = 0f
            page.playerView.translationY = 0f
            pinchStartSpan = 0f
            page.playerView.setFullscreenButtonClickListener(::setFullscreen)
            page.playerView.player = fallbackPlayer
            installGestureControls(page.playerView)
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
                        pauseMusicPlaybackForVideo()
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (player === fallbackPlayer && currentIndex == preparingIndex) {
                        page.setLoading(playbackState == Player.STATE_BUFFERING)
                        if (playbackState == Player.STATE_READY) {
                            audioFxEngine.applyFromPrefs(fallbackPlayer)
                            if (resumeCandidateMs > 0L) {
                                val durationMs = fallbackPlayer.duration
                                val nearEnd = durationMs > 0L &&
                                    resumeCandidateMs >= durationMs - RESUME_END_MARGIN_MS
                                fallbackPlayer.seekTo(
                                    if (nearEnd) 0L else resumeCandidateMs
                                )
                                resumeCandidateMs = 0L
                            }
                        }
                        if (playbackState == Player.STATE_ENDED && autoPlayNextVideo) {
                            advanceToNextVideo()
                        }
                    }
                }
            })
            val mediaItemBuilder = ExoMediaItem.Builder()
                .setUri(mediaUri)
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
            fallbackPlayer.seekTo(startPositionMs)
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
        // Persist the per-file resume position across sessions: rewound to
        // the start or fully watched means the next open starts fresh.
        items.getOrNull(index)?.let { item ->
            val positionMs = activePlayer.currentPosition
            if (
                activePlayer.playbackState == Player.STATE_ENDED ||
                positionMs <= RESUME_MIN_MS
            ) {
                MediaPreviewResumeStore.clear(this, item)
            } else {
                MediaPreviewResumeStore.save(this, item, positionMs)
            }
        }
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

    /** Opening/playing a video pauses the music session so sounds never mix. */
    private fun pauseMusicPlaybackForVideo() {
        val controller = AudioPlaybackController(applicationContext)
        controller.connect(
            onReady = {
                controller.pause()
                controller.release()
            },
            onError = { controller.release() }
        )
    }

    private fun showAudioTrackDialog() {
        val currentPlayer = player ?: return
        val audioTracks = mutableListOf<Pair<String, String?>>()
        runCatching {
            currentPlayer.currentTracks.groups
                .filter { it.type == C.TRACK_TYPE_AUDIO }
                .forEach { group ->
                    for (trackIndex in 0 until group.length) {
                        val format = group.mediaTrackGroup.getFormat(trackIndex)
                        val label = listOfNotNull(
                            format.label?.takeIf { it.isNotBlank() },
                            format.language?.takeIf { it.isNotBlank() }
                        ).joinToString(" \u2022 ")
                            .ifBlank { format.id.orEmpty() }
                            .ifBlank { "Track ${audioTracks.size + 1}" }
                        audioTracks += label to format.language
                    }
                }
        }.onFailure { audioTracks.clear() }
        if (audioTracks.isEmpty()) {
            showToast(getString(R.string.media_preview_no_audio_found))
            return
        }
        val labels = mutableListOf(getString(R.string.media_preview_audio_default))
        labels += audioTracks.map { it.first }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.media_preview_audio_tracks)
            .setItems(labels.toTypedArray()) { dialog, which ->
                val language = if (which == 0) null else audioTracks.getOrNull(which - 1)?.second
                runCatching {
                    currentPlayer.trackSelectionParameters =
                        currentPlayer.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                            .setPreferredAudioLanguage(language)
                            .build()
                }
                dialog.dismiss()
            }
            .show()
    }

    private fun captureVideoScreenshot() {
        val view = activePlayerView
        val activePlayer = player
        if (view == null || activePlayer == null || view.width <= 0 || view.height <= 0) {
            showToast(getString(R.string.media_preview_screenshot_failed))
            return
        }
        runCatching {
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            view.draw(canvas)
            val name = "screenshot_" + System.currentTimeMillis() + ".jpg"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AdvancedManager")
            }
            val uri = contentResolver.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                values
            ) ?: error("no uri")
            contentResolver.openOutputStream(uri)?.use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)) {
                    error("compress failed")
                }
            } ?: error("no stream")
            bitmap.recycle()
            showToast(getString(R.string.media_preview_screenshot_saved))
        }.onFailure {
            showToast(getString(R.string.media_preview_screenshot_failed))
        }
    }

    private fun spanOf(event: MotionEvent): Float {
        val dx = event.getX(0) - event.getX(1)
        val dy = event.getY(0) - event.getY(1)
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    private fun midXOf(event: MotionEvent): Float = (event.getX(0) + event.getX(1)) / 2f

    private fun midYOf(event: MotionEvent): Float = (event.getY(0) + event.getY(1)) / 2f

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

    private fun installGestureControls(playerView: View) {
        playerView.setOnTouchListener { view, event ->
            onPlayerGestureTouched(view, event)
        }
    }

    private fun onPlayerGestureTouched(view: View, event: MotionEvent): Boolean {
        val activePlayer = player ?: return false
        val density = resources.displayMetrics.density
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                gestureDownX = event.x
                gestureDownY = event.y
                gestureMode = 0
                pinchStartSpan = 0f
                view.removeCallbacks(longPressRunnable)
                view.postDelayed(longPressRunnable, LONG_PRESS_DELAY_MS)
                return false
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) {
                    view.removeCallbacks(longPressRunnable)
                    pinchStartSpan = spanOf(event)
                    pinchStartScale = view.scaleX
                    pinchStartMidX = midXOf(event)
                    pinchStartMidY = midYOf(event)
                    pinchStartTranslationX = view.translationX
                    pinchStartTranslationY = view.translationY
                    gestureMode = 0
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (event.pointerCount <= 2) pinchStartSpan = 0f
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2 && pinchStartSpan > 0f) {
                    val scale = (pinchStartScale * spanOf(event) / pinchStartSpan)
                        .coerceIn(1f, 3f)
                    view.scaleX = scale
                    view.scaleY = scale
                    if (scale <= 1.01f) {
                        view.translationX = 0f
                        view.translationY = 0f
                    } else {
                        val maxX = view.width * (scale - 1f) / 2f
                        val maxY = view.height * (scale - 1f) / 2f
                        view.translationX = (pinchStartTranslationX +
                            (midXOf(event) - pinchStartMidX)).coerceIn(-maxX, maxX)
                        view.translationY = (pinchStartTranslationY +
                            (midYOf(event) - pinchStartMidY)).coerceIn(-maxY, maxY)
                    }
                    return true
                }
                val dx = event.x - gestureDownX
                val dy = event.y - gestureDownY
                val threshold = 24 * density
                if (
                    gestureMode == 0 &&
                    kotlin.math.abs(dy) > threshold &&
                    kotlin.math.abs(dy) > kotlin.math.abs(dx) &&
                    !longPressActive
                ) {
                    view.removeCallbacks(longPressRunnable)
                    gestureMode = if (event.x < view.width / 2f) {
                        GESTURE_MODE_BRIGHTNESS
                    } else {
                        GESTURE_MODE_VOLUME
                    }
                    if (gestureMode == GESTURE_MODE_VOLUME) {
                        getSystemService(AudioManager::class.java)?.let { audioManager ->
                            gestureStartVolume =
                                audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                            gestureMaxVolume =
                                audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        }
                    } else {
                        gestureStartBrightness =
                            window.attributes.screenBrightness.takeIf { it >= 0f } ?: 0.5f
                    }
                }
                if (gestureMode == GESTURE_MODE_VOLUME) {
                    val audioManager = getSystemService(AudioManager::class.java) ?: return false
                    val maxVolume = gestureMaxVolume.coerceAtLeast(1)
                    val delta = (-dy / view.height.coerceAtLeast(1) * maxVolume).toInt()
                    val newVolume = (gestureStartVolume + delta).coerceIn(0, maxVolume)
                    audioManager.setStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        newVolume,
                        0
                    )
                    showGestureOverlay(
                        getString(
                            R.string.media_preview_gesture_volume_value,
                            newVolume * 100 / maxVolume
                        )
                    )
                    return true
                }
                if (gestureMode == GESTURE_MODE_BRIGHTNESS) {
                    val delta = -dy / view.height.coerceAtLeast(1)
                    val newBrightness =
                        (gestureStartBrightness + delta).coerceIn(0.05f, 1f)
                    val attributes = window.attributes
                    attributes.screenBrightness = newBrightness
                    window.attributes = attributes
                    showGestureOverlay(
                        getString(
                            R.string.media_preview_gesture_brightness_value,
                            (newBrightness * 100).toInt()
                        )
                    )
                    return true
                }
                return false
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                view.removeCallbacks(longPressRunnable)
                if (longPressActive) {
                    longPressSpeedBefore?.let(activePlayer::setPlaybackSpeed)
                    longPressActive = false
                    longPressSpeedBefore = null
                    scheduleHideGestureOverlay(view)
                    return true
                }
                val activeMode = gestureMode
                gestureMode = 0
                if (activeMode != 0) {
                    scheduleHideGestureOverlay(view)
                    return true
                }
                val now = SystemClock.uptimeMillis()
                val isDoubleTap = now - lastTapUpTimeMs < DOUBLE_TAP_TIMEOUT_MS &&
                    kotlin.math.abs(event.x - lastTapPositionX) < 80 * density
                lastTapUpTimeMs = now
                lastTapPositionX = event.x
                if (isDoubleTap) {
                    val forward = event.x >= view.width / 2f
                    val targetPosition = activePlayer.currentPosition +
                        if (forward) DOUBLE_TAP_SEEK_MS else -DOUBLE_TAP_SEEK_MS
                    activePlayer.seekTo(
                        targetPosition.coerceIn(
                            0L,
                            activePlayer.duration.coerceAtLeast(0L)
                        )
                    )
                    showGestureOverlay(if (forward) "+10s" else "-10s")
                    scheduleHideGestureOverlay(view)
                    lastTapUpTimeMs = 0L
                    return true
                }
                return false
            }
        }
        return false
    }

    private fun showGestureOverlay(text: String) {
        val page = pagerAdapter.pageAt(currentIndex) ?: return
        var overlay = page.playerView.findViewWithTag<TextView>(GESTURE_OVERLAY_TAG)
        if (overlay == null) {
            overlay = TextView(this).apply {
                tag = GESTURE_OVERLAY_TAG
                textSize = 18f
                gravity = Gravity.CENTER
                setTextColor(android.graphics.Color.WHITE)
                setPadding(gestureDp(20), gestureDp(10), gestureDp(20), gestureDp(10))
                background = GradientDrawable().apply {
                    cornerRadius = gestureDp(24).toFloat()
                    setColor(0x99000000.toInt())
                }
            }
            page.playerView.addView(
                overlay,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
            )
        }
        overlay.text = text
        overlay.visibility = View.VISIBLE
        overlay.bringToFront()
    }

    private fun hideGestureOverlay() {
        val page = pagerAdapter.pageAt(currentIndex) ?: return
        page.playerView.findViewWithTag<TextView>(GESTURE_OVERLAY_TAG)
            ?.visibility = View.GONE
    }

    private fun scheduleHideGestureOverlay(view: View) {
        view.removeCallbacks(hideGestureOverlayRunnable)
        view.postDelayed(hideGestureOverlayRunnable, GESTURE_OVERLAY_HIDE_DELAY_MS)
    }

    private fun gestureDp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    /** Asks for a stream URL and opens it in this preview (Open URL). */
    private fun showOpenUrlDialog() {
        val input = EditText(this).apply {
            hint = getString(R.string.media_preview_open_url_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.media_preview_open_url)
            .setView(input)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val intent = MediaPreviewIntents.createForUrl(this, input.text.toString())
                if (intent != null) {
                    startActivity(intent)
                } else {
                    showToast(R.string.media_preview_open_url_invalid)
                }
            }
            .show()
    }

    /** VLC-style "Play as audio": hands the current video to the audio player and stops video here. */
    private fun playCurrentAsAudio() {
        val intent = AudioPlayerIntents.createPlayAsAudio(this, currentItem)
        if (intent == null) {
            showToast(R.string.audio_player_unavailable)
            return
        }
        releasePlayer()
        startActivity(intent)
    }

    private fun enterPictureInPicture() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val activePlayer = player ?: run {
            showToast(R.string.media_preview_pip_unavailable)
            return
        }
        val ratio = runCatching {
            val videoSize = activePlayer.videoSize
            if (videoSize.width > 0 && videoSize.height > 0) {
                val value = (videoSize.width.toFloat() / videoSize.height.toFloat())
                    .coerceIn(0.42f, 2.39f)
                Rational((value * 100).toInt().coerceAtLeast(1), 100)
            } else {
                Rational(16, 9)
            }
        }.getOrDefault(Rational(16, 9))
        runCatching {
            enterPictureInPictureMode(
                PictureInPictureParams.Builder().setAspectRatio(ratio).build()
            )
        }.onFailure {
            showToast(R.string.media_preview_pip_unavailable)
        }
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

    /** Direct stream URI for URL items (Open URL / network shares). */
    private fun streamUriOrNull(item: MediaPreviewItem): Uri? {
        val raw = (item.path as? RawAppPath)?.rawPath ?: return null
        val scheme = raw.substringBefore("://", "").lowercase()
        if (scheme !in STREAM_SCHEMES) return null
        return runCatching { Uri.parse(raw) }.getOrNull()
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
        private val STREAM_SCHEMES = setOf("http", "https", "rtsp", "rtmp", "smb", "ftp", "ftps", "sftp")
        private const val RESUME_MIN_MS = 5_000L
        private const val RESUME_END_MARGIN_MS = 15_000L
        private const val GESTURE_OVERLAY_TAG = "media_gesture_overlay"
        private const val GESTURE_MODE_VOLUME = 1
        private const val GESTURE_MODE_BRIGHTNESS = 2
        private const val LONG_PRESS_DELAY_MS = 550L
        private const val DOUBLE_TAP_TIMEOUT_MS = 300L
        private const val DOUBLE_TAP_SEEK_MS = 10_000L
        private const val GESTURE_OVERLAY_HIDE_DELAY_MS = 700L
    }
}
