// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.storagecleaner

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import java.text.DateFormat
import java.util.Date

/** Simple line chart for [StorageUsageHistory] points: used bytes over time. */
class StorageUsageChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    /** (timestampMs, usedBytes, totalBytes) oldest first. */
    var points: List<Triple<Long, Long, Long>> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    var emptyHint: String = "دادهٔ کافی نیست"
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = Color.parseColor("#2E7D32")
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#332E7D32")
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#2E7D32")
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#757575")
        textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, 10f, resources.displayMetrics
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val data = points
        if (data.size < 2) {
            textPaint.textAlign = Paint.Align.CENTER
            canvas.drawText(emptyHint, w / 2f, h / 2f, textPaint)
            return
        }
        val padLeft = 8f * density
        val padRight = 8f * density
        val padTop = 26f * density
        val padBottom = 22f * density
        val plotW = w - padLeft - padRight
        val plotH = h - padTop - padBottom
        val maxUsed = (data.maxOf { it.second } * 1.05).coerceAtLeast(1.0)
        fun x(index: Int): Float = padLeft + plotW * index / (data.size - 1).coerceAtLeast(1)
        fun y(used: Long): Float = padTop + plotH - (used.toFloat() / maxUsed.toFloat()) * plotH

        val line = Path()
        val fill = Path()
        data.forEachIndexed { index, point ->
            val px = x(index)
            val py = y(point.second)
            if (index == 0) {
                line.moveTo(px, py)
                fill.moveTo(px, h - padBottom)
                fill.lineTo(px, py)
            } else {
                line.lineTo(px, py)
                fill.lineTo(px, py)
            }
        }
        fill.lineTo(x(data.size - 1), h - padBottom)
        fill.close()
        canvas.drawPath(fill, fillPaint)
        canvas.drawPath(line, linePaint)

        val first = data.first()
        val lastPoint = data.last()
        canvas.drawCircle(x(0), y(first.second), 3f * density, dotPaint)
        canvas.drawCircle(x(data.size - 1), y(lastPoint.second), 3f * density, dotPaint)

        val dateFormat = DateFormat.getDateInstance(DateFormat.SHORT)
        textPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(dateFormat.format(Date(first.first)), padLeft, h - 6f * density, textPaint)
        textPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(
            dateFormat.format(Date(lastPoint.first)),
            w - padRight,
            h - 6f * density,
            textPaint
        )
        val percent = if (lastPoint.third > 0L) {
            (lastPoint.second * 100.0 / lastPoint.third).toInt()
        } else {
            0
        }
        textPaint.textAlign = Paint.Align.RIGHT
        textPaint.isFakeBoldText = true
        canvas.drawText("$percent%", w - padRight, 16f * density, textPaint)
        textPaint.isFakeBoldText = false
    }
}
