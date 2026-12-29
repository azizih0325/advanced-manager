// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import com.wisso.wizefiles.util.getColorByAttr
import kotlin.math.min

/** Large donut showing how much of the storage is used. */
class StorageUsageRingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val usedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val rect = RectF()
    private var fraction = 0f
    private var centerTop = ""
    private var centerBottom = ""

    fun setUsage(usedFraction: Float, topText: String, bottomText: String) {
        fraction = usedFraction.coerceIn(0f, 1f)
        centerTop = topText
        centerBottom = bottomText
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val stroke = size * 0.12f
        val inset = stroke / 2f + size * 0.04f
        rect.set(
            (width - size) / 2f + inset,
            (height - size) / 2f + inset,
            (width + size) / 2f - inset,
            (height + size) / 2f - inset
        )
        trackPaint.strokeWidth = stroke
        trackPaint.color = context.getColorByAttr(
            com.google.android.material.R.attr.colorSurfaceVariant
        )
        canvas.drawArc(rect, 0f, 360f, false, trackPaint)

        usedPaint.strokeWidth = stroke
        usedPaint.color = context.getColorByAttr(
            com.google.android.material.R.attr.colorPrimary
        )
        if (fraction > 0f) {
            canvas.drawArc(rect, -90f, fraction * 360f, false, usedPaint)
        }

        val cx = width / 2f
        val cy = height / 2f
        textPaint.color = context.getColorByAttr(
            com.google.android.material.R.attr.colorOnSurface
        )
        textPaint.typeface = Typeface.DEFAULT_BOLD
        textPaint.textSize = size * 0.18f
        canvas.drawText(centerTop, cx, cy + size * 0.02f, textPaint)
        textPaint.typeface = Typeface.DEFAULT
        textPaint.textSize = size * 0.055f
        canvas.drawText(centerBottom, cx, cy + size * 0.16f, textPaint)
    }
}
