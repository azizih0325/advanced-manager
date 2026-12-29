// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.filebrowser

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

enum class PhotoFilterPreset {
    ORIGINAL,
    GRAYSCALE,
    SEPIA,
    WARM,
    COOL,
    VINTAGE,
    VIVID
}

data class PhotoAdjustments(
    val brightness: Float = 0f,     // -100..100
    val contrast: Float = 1f,       // 0.5..2.0
    val saturation: Float = 1f,     // 0.0..2.0
    val warmth: Float = 0f,         // -50..50
    val filter: PhotoFilterPreset = PhotoFilterPreset.ORIGINAL
)

object PhotoEditorHelper {

    fun rotate(bitmap: Bitmap, degrees: Float): Bitmap {
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    fun flip(bitmap: Bitmap, horizontal: Boolean, vertical: Boolean): Bitmap {
        val matrix = Matrix().apply {
            postScale(if (horizontal) -1f else 1f, if (vertical) -1f else 1f)
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    fun crop(bitmap: Bitmap, left: Int, top: Int, width: Int, height: Int): Bitmap {
        val safeLeft = left.coerceIn(0, (bitmap.width - 1).coerceAtLeast(0))
        val safeTop = top.coerceIn(0, (bitmap.height - 1).coerceAtLeast(0))
        val safeWidth = width.coerceIn(1, (bitmap.width - safeLeft).coerceAtLeast(1))
        val safeHeight = height.coerceIn(1, (bitmap.height - safeTop).coerceAtLeast(1))
        return Bitmap.createBitmap(bitmap, safeLeft, safeTop, safeWidth, safeHeight)
    }

    fun resize(bitmap: Bitmap, targetWidth: Int, targetHeight: Int): Bitmap {
        return Bitmap.createScaledBitmap(
            bitmap,
            targetWidth.coerceAtLeast(1),
            targetHeight.coerceAtLeast(1),
            true
        )
    }

    fun resizeByPercent(bitmap: Bitmap, percent: Int): Bitmap {
        val scale = (percent.coerceIn(10, 200)) / 100f
        return resize(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt())
    }

    fun applyAdjustments(source: Bitmap, adj: PhotoAdjustments): Bitmap {
        val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        val combined = ColorMatrix()

        // Saturation
        val satMatrix = ColorMatrix().apply { setSaturation(adj.saturation.coerceIn(0f, 2f)) }
        combined.postConcat(satMatrix)

        // Contrast & Brightness
        val c = adj.contrast.coerceIn(0.5f, 2.0f)
        val b = adj.brightness.coerceIn(-100f, 100f) * 2.55f
        val translate = (-0.5f * c + 0.5f) * 255f + b
        val cbMatrix = ColorMatrix(
            floatArrayOf(
                c, 0f, 0f, 0f, translate,
                0f, c, 0f, 0f, translate,
                0f, 0f, c, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        combined.postConcat(cbMatrix)

        // Warmth
        if (adj.warmth != 0f) {
            val w = adj.warmth.coerceIn(-50f, 50f)
            val warmMatrix = ColorMatrix(
                floatArrayOf(
                    1f, 0f, 0f, 0f, w,
                    0f, 1f, 0f, 0f, 0f,
                    0f, 0f, 1f, 0f, -w,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            combined.postConcat(warmMatrix)
        }

        // Preset filter
        when (adj.filter) {
            PhotoFilterPreset.ORIGINAL -> Unit
            PhotoFilterPreset.GRAYSCALE -> {
                combined.postConcat(ColorMatrix().apply { setSaturation(0f) })
            }
            PhotoFilterPreset.SEPIA -> {
                combined.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            0.393f, 0.769f, 0.189f, 0f, 0f,
                            0.349f, 0.686f, 0.168f, 0f, 0f,
                            0.272f, 0.534f, 0.131f, 0f, 0f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
            PhotoFilterPreset.WARM -> {
                combined.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            1.12f, 0f, 0f, 0f, 10f,
                            0f, 1.02f, 0f, 0f, 0f,
                            0f, 0f, 0.88f, 0f, -10f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
            PhotoFilterPreset.COOL -> {
                combined.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            0.90f, 0f, 0f, 0f, -10f,
                            0f, 1.00f, 0f, 0f, 0f,
                            0f, 0f, 1.15f, 0f, 12f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
            PhotoFilterPreset.VINTAGE -> {
                combined.postConcat(ColorMatrix().apply { setSaturation(0.65f) })
                combined.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            1.05f, 0f, 0f, 0f, 12f,
                            0f, 0.98f, 0f, 0f, 6f,
                            0f, 0f, 0.85f, 0f, -8f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
            PhotoFilterPreset.VIVID -> {
                combined.postConcat(ColorMatrix().apply { setSaturation(1.45f) })
            }
        }

        paint.colorFilter = ColorMatrixColorFilter(combined)
        canvas.drawBitmap(source, 0f, 0f, paint)
        return result
    }

    fun addWatermark(source: Bitmap, text: String, alpha: Int = 180): Bitmap {
        val result = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(result)
        val textSize = (minOf(source.width, source.height) * 0.045f).coerceAtLeast(18f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(alpha.coerceIn(30, 255), 255, 255, 255)
            this.textSize = textSize
            setShadowLayer(4f, 2f, 2f, Color.argb(140, 0, 0, 0))
        }
        val bounds = Rect()
        paint.getTextBounds(text, 0, text.length, bounds)
        val x = (source.width - bounds.width() - textSize).coerceAtLeast(12f)
        val y = (source.height - textSize).coerceAtLeast(bounds.height() + 12f)
        canvas.drawText(text, x, y, paint)
        return result
    }

    /**
     * Compresses bitmap to stay at or below [maxBytes] using binary search on quality,
     * with progressive resolution downscaling if quality alone is not enough.
     */
    fun compressToTargetSize(
        source: Bitmap,
        maxBytes: Long,
        format: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG
    ): ByteArray {
        val target = maxBytes.coerceAtLeast(10 * 1024L)
        var current = source
        val out = ByteArrayOutputStream()

        repeat(6) {
            var low = 10
            var high = 100
            var best: ByteArray? = null
            while (low <= high) {
                val mid = (low + high) / 2
                out.reset()
                current.compress(format, mid, out)
                val bytes = out.toByteArray()
                if (bytes.size <= target) {
                    best = bytes
                    low = mid + 1
                } else {
                    high = mid - 1
                }
            }
            if (best != null) return best
            // Downscale by 80% and try again
            val nextW = (current.width * 0.8f).toInt().coerceAtLeast(120)
            val nextH = (current.height * 0.8f).toInt().coerceAtLeast(120)
            current = Bitmap.createScaledBitmap(current, nextW, nextH, true)
        }
        out.reset()
        current.compress(format, 10, out)
        return out.toByteArray()
    }

    fun saveSafely(
        originalFile: File,
        bytes: ByteArray,
        extension: String = "jpg"
    ): File {
        val base = originalFile.nameWithoutExtension
        var outFile = File(originalFile.parentFile, "${base}_edited.$extension")
        var counter = 1
        while (outFile.exists()) {
            outFile = File(originalFile.parentFile, "${base}_edited_$counter.$extension")
            counter++
        }
        FileOutputStream(outFile).use { it.write(bytes) }
        return outFile
    }
}
