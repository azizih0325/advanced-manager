// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.playback

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Vertical equalizer slider drawn like the reference FX page: dark track,
 * grey fill below the thumb and a small dark square thumb with a grip line.
 * Values are integers (millibels for EQ bands), snapped to [step].
 */
internal class VerticalFxSliderView(context: Context) : View(context) {
    var minValue: Int = -1500
    var maxValue: Int = 1500
    var step: Int = 100

    var value: Int = 0
        set(newValue) {
            field = newValue.coerceIn(minValue, maxValue)
            invalidate()
        }

    var onValueChanged: ((Int) -> Unit)? = null
    var onValueSettled: ((Int) -> Unit)? = null

    private val trackColor = 0xFF141B23.toInt()
    private val fillColor = 0xFF8A97A5.toInt()
    private val thumbColor = 0xFF0E1319.toInt()
    private val thumbStrokeColor = 0xFF46586C.toInt()
    private val gripColor = 0xFF5A6B7C.toInt()

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = trackColor }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = thumbColor }
    private val thumbStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
        color = thumbStrokeColor
    }
    private val gripPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = gripColor
        strokeWidth = dp(2f)
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    override fun onDraw(canvas: Canvas) {
        val centerX = width / 2f
        val top = dp(8f)
        val bottom = height - dp(8f)
        val trackWidth = dp(7f)
        val trackRect = RectF(
            centerX - trackWidth / 2f,
            top,
            centerX + trackWidth / 2f,
            bottom
        )
        canvas.drawRoundRect(trackRect, trackWidth / 2f, trackWidth / 2f, trackPaint)
        val fraction = if (maxValue > minValue) {
            (value - minValue).toFloat() / (maxValue - minValue)
        } else {
            0f
        }
        val thumbY = bottom - fraction * (bottom - top)
        val fillRect = RectF(
            centerX - trackWidth / 2f,
            thumbY,
            centerX + trackWidth / 2f,
            bottom
        )
        canvas.drawRoundRect(fillRect, trackWidth / 2f, trackWidth / 2f, fillPaint)
        val thumbWidth = dp(30f)
        val thumbHeight = dp(22f)
        val thumbRect = RectF(
            centerX - thumbWidth / 2f,
            thumbY - thumbHeight / 2f,
            centerX + thumbWidth / 2f,
            thumbY + thumbHeight / 2f
        )
        canvas.drawRoundRect(thumbRect, dp(4f), dp(4f), thumbPaint)
        canvas.drawRoundRect(thumbRect, dp(4f), dp(4f), thumbStrokePaint)
        canvas.drawLine(centerX - dp(8f), thumbY, centerX + dp(8f), thumbY, gripPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                updateFromY(event.y)
            }

            MotionEvent.ACTION_MOVE -> updateFromY(event.y)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                onValueSettled?.invoke(value)
                performClick()
            }

            else -> return super.onTouchEvent(event)
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun updateFromY(y: Float) {
        val top = dp(8f)
        val bottom = height - dp(8f)
        if (bottom <= top) return
        val fraction = ((bottom - y) / (bottom - top)).coerceIn(0f, 1f)
        val raw = minValue + fraction * (maxValue - minValue)
        val snapped = if (step > 0) {
            (raw / step).roundToInt() * step
        } else {
            raw.roundToInt()
        }
        val newValue = snapped.coerceIn(minValue, maxValue)
        if (newValue != value) {
            value = newValue
            onValueChanged?.invoke(newValue)
        }
    }
}

/**
 * Rotary knob drawn like the reference FX page: dotted indicator ring over
 * a 270-degree arc, shaded body, center slot and a rim indicator dot.
 * Drag vertically to change the normalized [value] (0..1).
 */
internal class FxKnobView(context: Context) : View(context) {
    var value: Float = 0f
        set(newValue) {
            val clamped = newValue.coerceIn(0f, 1f)
            if (clamped != field) {
                field = clamped
                invalidate()
            }
        }

    var onValueChanged: ((Float) -> Unit)? = null
    var onValueSettled: ((Float) -> Unit)? = null

    private val dotColor = 0xFF7A8898.toInt()
    private val bodyTopColor = 0xFF46536A.toInt()
    private val bodyBottomColor = 0xFF141A21.toInt()
    private val rimColor = 0xFF0B0F14.toInt()
    private val slotColor = 0xFF0D1116.toInt()
    private val indicatorColor = 0xFFD7E3EF.toInt()

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dotColor }
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
        color = rimColor
    }
    private val slotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = slotColor }
    private val indicatorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = indicatorColor }

    private var lastTouchY = 0f

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        val radius = minOf(width, height) / 2f
        val centerY = height / 2f
        bodyPaint.shader = LinearGradient(
            0f,
            centerY - radius,
            0f,
            centerY + radius,
            bodyTopColor,
            bodyBottomColor,
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        val centerX = width / 2f
        val centerY = height / 2f
        val outerRadius = minOf(width, height) / 2f
        val dotRingRadius = outerRadius - dp(3f)
        for (index in 0..10) {
            val angle = canvasAngle(index / 10f)
            canvas.drawCircle(
                centerX + cos(angle) * dotRingRadius,
                centerY + sin(angle) * dotRingRadius,
                dp(2.2f),
                dotPaint
            )
        }
        val bodyRadius = outerRadius - dp(14f)
        if (bodyRadius <= 0f) return
        canvas.drawCircle(centerX, centerY, bodyRadius, bodyPaint)
        canvas.drawCircle(centerX, centerY, bodyRadius - dp(1f), rimPaint)
        canvas.save()
        canvas.rotate(
            Math.toDegrees(canvasAngle(value).toDouble()).toFloat(),
            centerX,
            centerY
        )
        val slotHalfLength = bodyRadius * 0.55f
        val slotHalfHeight = bodyRadius * 0.17f
        val slotRect = RectF(
            centerX - slotHalfLength,
            centerY - slotHalfHeight,
            centerX + slotHalfLength,
            centerY + slotHalfHeight
        )
        canvas.drawRoundRect(slotRect, slotHalfHeight, slotHalfHeight, slotPaint)
        canvas.restore()
        val angle = canvasAngle(value)
        val indicatorDistance = bodyRadius - dp(8f)
        canvas.drawCircle(
            centerX + cos(angle) * indicatorDistance,
            centerY + sin(angle) * indicatorDistance,
            dp(3.2f),
            indicatorPaint
        )
    }

    /** Canvas angle (y down): 0 -> lower-left, 0.5 -> top, 1 -> lower-right. */
    private fun canvasAngle(fraction: Float): Float {
        val degrees = 135f + fraction.coerceIn(0f, 1f) * 270f
        return Math.toRadians(degrees.toDouble()).toFloat()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                lastTouchY = event.y
            }

            MotionEvent.ACTION_MOVE -> {
                val dy = lastTouchY - event.y
                lastTouchY = event.y
                if (dy != 0f) {
                    val delta = dy / (height.coerceAtLeast(1) * 0.9f)
                    val newValue = (value + delta).coerceIn(0f, 1f)
                    if (newValue != value) {
                        value = newValue
                        onValueChanged?.invoke(newValue)
                    }
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                onValueSettled?.invoke(value)
                performClick()
            }

            else -> return super.onTouchEvent(event)
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}

/**
 * Decorative equalizer-bars strip drawn behind the drawer title, matching
 * the reference side-menu header.
 */
internal class EqBarsDecorView(context: Context) : View(context) {
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF }

    private val heights = floatArrayOf(
        0.55f, 0.80f, 0.65f, 0.95f, 0.70f, 0.88f, 0.60f, 0.92f, 0.75f,
        0.85f, 0.62f, 0.97f, 0.72f, 0.83f, 0.58f, 0.90f, 0.68f, 0.79f
    )

    override fun onDraw(canvas: Canvas) {
        if (width == 0 || height == 0) return
        val barWidth = width / (heights.size * 2f - 1f)
        heights.forEachIndexed { index, fraction ->
            val left = index * barWidth * 2f
            val barHeight = height * fraction
            canvas.drawRoundRect(
                left,
                height - barHeight,
                left + barWidth,
                height.toFloat(),
                barWidth / 2f,
                barWidth / 2f,
                barPaint
            )
        }
    }
}

/**
 * Colorful waveform strip used behind the Sound Effect page title,
 * matching the reference header artwork.
 */
internal class WaveformDecorView(context: Context) : View(context) {
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val heights = floatArrayOf(
        0.16f, 0.26f, 0.42f, 0.60f, 0.80f, 0.98f, 0.74f, 0.94f, 0.68f,
        0.86f, 0.60f, 0.74f, 0.50f, 0.62f, 0.40f, 0.29f, 0.21f, 0.15f
    )

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        barPaint.shader = LinearGradient(
            0f,
            0f,
            width.toFloat(),
            0f,
            intArrayOf(0xFFF43F5E.toInt(), 0xFFFB923C.toInt(), 0xFFFACC15.toInt()),
            null,
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        if (width == 0 || height == 0) return
        val barWidth = width / (heights.size * 2f - 1f)
        val centerY = height / 2f
        heights.forEachIndexed { index, fraction ->
            val left = index * barWidth * 2f
            val half = height * fraction / 2f
            canvas.drawRoundRect(
                left,
                centerY - half,
                left + barWidth,
                centerY + half,
                barWidth / 2f,
                barWidth / 2f,
                barPaint
            )
        }
    }
}
