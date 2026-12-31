// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.internalviewer

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.wisso.wizefiles.R
import com.wisso.wizefiles.core.app.BaseThemedActivity
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/**
 * Internal full-screen image viewer.
 *
 * Shows one image at a time from the sibling list handed over by
 * [InternalOpenIntents], with pinch-to-zoom, double-tap zoom toggle,
 * drag-to-pan while zoomed, horizontal swipe (or the previous/next
 * buttons) to move between images, and a share action.
 */
class ImageViewerActivity : BaseThemedActivity() {
    private lateinit var imageView: ImageView
    private lateinit var titleView: TextView
    private lateinit var counterView: TextView
    private lateinit var prevButton: ImageButton
    private lateinit var nextButton: ImageButton
    private lateinit var topBar: LinearLayout
    private lateinit var bottomBar: LinearLayout

    private var uris: List<Uri> = emptyList()
    private var index = 0
    private var currentBitmap: Bitmap? = null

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
        imageView.post { show(index) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(KEY_INDEX, index)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        currentBitmap?.recycle()
        currentBitmap = null
        super.onDestroy()
    }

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

        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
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
        val shareButton = ImageButton(this).apply {
            setImageResource(R.drawable.ic_share_control_normal_24dp)
            setBackgroundColor(Color.TRANSPARENT)
            setColorFilter(Color.WHITE)
            contentDescription = getString(R.string.share)
            setOnClickListener { shareCurrent() }
        }
        topBar.addView(backButton)
        topBar.addView(titleView)
        topBar.addView(shareButton)
        root.addView(topBar)

        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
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
        bottomBar.addView(prevButton)
        bottomBar.addView(counterView)
        bottomBar.addView(nextButton)
        root.addView(bottomBar)
        return root
    }

    private fun applyInsets(root: View) {
        val initialTop = topBar.paddingTop
        val initialBottom = bottomBar.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            topBar.updatePadding(top = initialTop + bars.top)
            bottomBar.updatePadding(bottom = initialBottom + bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun show(newIndex: Int) {
        if (uris.isEmpty()) return
        index = newIndex.coerceIn(0, uris.lastIndex)
        val uri = uris[index]
        val bitmap = decodeSampled(uri)
        val previous = currentBitmap
        currentBitmap = bitmap
        if (previous != null && previous !== bitmap) {
            previous.recycle()
        }
        val name = uri.lastPathSegment?.let(Uri::decode) ?: uri.toString()
        titleView.text = name
        if (bitmap == null) {
            imgW = 0
            imgH = 0
            imageView.setImageBitmap(null)
            Toast.makeText(this, R.string.error, Toast.LENGTH_SHORT).show()
        } else {
            imgW = bitmap.width
            imgH = bitmap.height
            imageView.setImageBitmap(bitmap)
            imageView.contentDescription = name
            resetToFit()
        }
        counterView.text = "${index + 1} / ${uris.size}"
        bottomBar.visibility = if (uris.size > 1) View.VISIBLE else View.GONE
        prevButton.alpha = if (index > 0) 1f else 0.35f
        nextButton.alpha = if (index < uris.lastIndex) 1f else 0.35f
        lastTapTime = 0L
        moved = false
    }

    private fun decodeSampled(uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val reqW = maxOf(imageView.width, 1)
        val reqH = maxOf(imageView.height, 1)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= reqW && bounds.outHeight / (sample * 2) >= reqH) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply {
            inJustDecodeBounds = false
            inSampleSize = sample
        }
        return contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    private fun shareCurrent() {
        val uri = uris.getOrNull(index) ?: return
        val type = contentResolver.getType(uri) ?: "image/*"
        val send = Intent(Intent.ACTION_SEND).apply {
            this.type = type
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, null))
    }

    private fun handleTouch(event: MotionEvent) {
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
                        }
                    } else if (!isZoomed() && abs(horizontalDrag) > dp(80)) {
                        // Swipe left goes to the next image, right to the previous.
                        if (horizontalDrag < 0) show(index + 1) else show(index - 1)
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
        return hypot(values[Matrix.MSCALE_X], values[Matrix.MSCALE_SKEW_Y])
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
