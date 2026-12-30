// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.playback

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.random.Random

/**
 * Poweramp-style animated visualizer: glowing concentric rings over the artwork.
 * Rotates slowly and pulses while playback is running; freezes dimmed when paused.
 */
class RingsVisualizerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var playing = false
    private var rotation = 0f
    private var pulse = 0f
    private var rotationAnimator: ValueAnimator? = null
    private var pulseAnimator: ValueAnimator? = null

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val palette = intArrayOf(
        Color.parseColor("#4DD0E1"),
        Color.parseColor("#BA68C8"),
        Color.parseColor("#F06292"),
        Color.parseColor("#9575CD")
    )

    fun setPlaying(value: Boolean) {
        if (value == playing) return
        playing = value
        if (value) {
            ensureAnimators()
            rotationAnimator?.start()
            pulseAnimator?.start()
        } else {
            rotationAnimator?.pause()
            pulseAnimator?.pause()
        }
        invalidate()
    }

    private fun ensureAnimators() {
        if (rotationAnimator == null) {
            rotationAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 14_000L
                repeatMode = ValueAnimator.RESTART
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener { animator ->
                    rotation = animator.animatedValue as Float
                    invalidate()
                }
            }
            pulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1_100L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener { animator ->
                    pulse = animator.animatedValue as Float
                    invalidate()
                }
            }
        }
    }

    override fun onDetachedFromWindow() {
        rotationAnimator?.cancel()
        pulseAnimator?.cancel()
        rotationAnimator = null
        pulseAnimator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w / 2f
        val cy = h / 2f
        val base = minOf(w, h) * 0.36f
        val baseAlpha = if (playing) 215 else 115
        for (i in 0 until 4) {
            val grow = if (playing) pulse * 4f * (i + 1) else 0f
            val radius = base * (0.52f + 0.19f * i) + grow
            val start = rotation * 360f + i * 55f
            // Soft glow pass (wide, faint), then the crisp ring on top.
            paint.color = palette[i]
            paint.alpha = (baseAlpha / 3 - i * 8).coerceAtLeast(18)
            paint.strokeWidth = ((3.2f - i * 0.5f) * density * 2.6f).coerceAtLeast(2f * density)
            canvas.drawArc(
                cx - radius, cy - radius, cx + radius, cy + radius,
                start, 295f, false, paint
            )
            paint.alpha = (baseAlpha - i * 22).coerceAtLeast(50)
            paint.strokeWidth = ((3.2f - i * 0.5f) * density).coerceAtLeast(1.2f * density)
            canvas.drawArc(
                cx - radius, cy - radius, cx + radius, cy + radius,
                start, 295f, false, paint
            )
        }
    }
}

/**
 * Poweramp-style waveform seek bar: symmetric bars around the center line, with the
 * played section highlighted. Bar heights are a deterministic pseudo-waveform seeded
 * per track (purely visual; seeking is by fraction). Scrubbing reports fractions via
 * [onScrubListener] (finished=true on release) and previews the scrub position.
 */
class WaveformSeekBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var onScrubListener: ((fraction: Float, finished: Boolean) -> Unit)? = null

    var durationMs: Long = 0L
        set(value) {
            field = value.coerceAtLeast(0L)
            invalidate()
        }

    var positionMs: Long = 0L
        set(value) {
            field = value.coerceAtLeast(0L)
            if (scrubFraction == null) invalidate()
        }

    val isScrubbing: Boolean
        get() = scrubFraction != null

    private var scrubFraction: Float? = null
    private var seed: Long = 0L
    private var bars: FloatArray? = null

    private val density = resources.displayMetrics.density
    private val playedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CE93D8")
    }
    private val restPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x59FFFFFF
    }

    fun setSeed(newSeed: Long) {
        if (newSeed != seed) {
            seed = newSeed
            bars = null
            invalidate()
        }
    }

    private fun ensureBars(count: Int): FloatArray {
        bars?.let { if (it.size == count) return it }
        val random = Random(seed)
        val raw = FloatArray(count) { 0.35f + random.nextFloat() * 0.65f }
        val smoothed = FloatArray(count)
        for (i in 0 until count) {
            var sum = 0f
            var n = 0
            for (k in -2..2) {
                val j = i + k
                if (j in 0 until count) {
                    sum += raw[j]
                    n++
                }
            }
            smoothed[i] = if (n > 0) sum / n else raw[i]
        }
        bars = smoothed
        return smoothed
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val count = 72
        val heights = ensureBars(count)
        val fraction = scrubFraction
            ?: if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
        val slot = w / count
        val barWidth = (slot * 0.55f).coerceAtLeast(1f)
        val midY = h / 2f
        val maxHalf = h * 0.46f
        for (i in 0 until count) {
            val half = (maxHalf * (0.16f + 0.84f * heights[i])).coerceAtLeast(1.5f * density)
            val x = slot * i + (slot - barWidth) / 2f
            val paint = if ((i + 0.5f) / count <= fraction) playedPaint else restPaint
            canvas.drawRoundRect(
                x, midY - half, x + barWidth, midY + half,
                barWidth / 2f, barWidth / 2f, paint
            )
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || durationMs <= 0L || width <= 0) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val fraction = (event.x / width).coerceIn(0f, 1f)
                scrubFraction = fraction
                invalidate()
                onScrubListener?.invoke(fraction, false)
                return true
            }
            MotionEvent.ACTION_UP -> {
                val fraction = (event.x / width).coerceIn(0f, 1f)
                scrubFraction = null
                onScrubListener?.invoke(fraction, true)
                invalidate()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                scrubFraction = null
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
