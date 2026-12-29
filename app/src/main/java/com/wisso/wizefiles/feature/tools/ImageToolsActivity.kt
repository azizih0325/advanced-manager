// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.tools

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.OpenableColumns
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.lifecycleScope
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

/**
 * Batch image converter: converts several images at once to JPEG/PNG/WebP
 * with a chosen maximum width and quality. Orientation is always baked in;
 * EXIF (including GPS location) can be stripped for privacy or preserved.
 */
class ImageToolsActivity : AppCompatActivity() {

    private val selectedUris = mutableListOf<Uri>()
    private lateinit var statusView: TextView
    private lateinit var formatSpinner: Spinner
    private lateinit var widthSpinner: Spinner
    private lateinit var qualityBar: SeekBar
    private lateinit var qualityLabel: TextView
    private lateinit var stripExifCheck: CheckBox
    private lateinit var convertButton: Button

    private val pickLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        selectedUris.clear()
        selectedUris.addAll(uris)
        convertButton.isEnabled = uris.isNotEmpty()
        statusView.text = if (uris.isEmpty()) {
            "عکسی انتخاب نشده است."
        } else {
            "${uris.size} عکس انتخاب شد. تنظیمات تبدیل را انتخاب و «تبدیل» را بزنید."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val density = resources.displayMetrics.density
        val padding = (16 * density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }
        root.addView(TextView(this).apply {
            text = "ابزار تصویر (تبدیل دسته‌ای)"
            textSize = 20f
        })
        root.addView(actionButton("انتخاب عکس‌ها") {
            pickLauncher.launch(arrayOf("image/*", "image/heic", "image/heif"))
        })
        root.addView(TextView(this).apply {
            text = "فرمت خروجی:"
            textSize = 14f
            setPadding(0, (14 * density).toInt(), 0, 0)
        })
        formatSpinner = Spinner(this).apply {
            adapter = ArrayAdapter.createFromResource(
                context, android.R.array.select_dialog_items, android.R.layout.simple_spinner_item
            ).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            setSelection(0)
        }
        // Replace the generic items with our format names.
        formatSpinner.adapter = ArrayAdapter<String>(
            this, android.R.layout.simple_spinner_item, listOf("JPEG", "PNG", "WebP")
        ).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        root.addView(formatSpinner)
        root.addView(TextView(this).apply {
            text = "حداکثر عرض خروجی:"
            textSize = 14f
            setPadding(0, (10 * density).toInt(), 0, 0)
        })
        widthSpinner = Spinner(this).apply {
            adapter = ArrayAdapter<String>(
                this@ImageToolsActivity,
                android.R.layout.simple_spinner_item,
                listOf("اندازهٔ اصلی", "عرض ۱۹۲۰", "عرض ۱۲۸۰", "عرض ۸۰۰", "عرض ۴۸۰")
            ).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        }
        root.addView(widthSpinner)
        qualityLabel = TextView(this).apply {
            text = "کیفیت: ۸۵"
            textSize = 14f
            setPadding(0, (10 * density).toInt(), 0, 0)
        }
        root.addView(qualityLabel)
        qualityBar = SeekBar(this).apply {
            min = 10
            max = 100
            progress = 85
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    qualityLabel.text = "کیفیت: $progress"
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        root.addView(qualityBar)
        stripExifCheck = CheckBox(this).apply {
            text = "حذف مشخصات اضافی عکس (EXIF و موقعیت GPS)"
            isChecked = true
        }
        root.addView(stripExifCheck)
        convertButton = actionButton("تبدیل عکس‌ها") { convertAll() }
            .apply { isEnabled = false }
        root.addView(convertButton)
        statusView = TextView(this).apply {
            textSize = 14f
            setPadding(0, padding, 0, 0)
        }
        root.addView(statusView)
        setContentView(ScrollView(this).apply { addView(root) })
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun actionButton(label: String, onClick: () -> Unit): Button {
        val density = resources.displayMetrics.density
        return Button(this).apply {
            text = label
            textAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (12 * density).toInt() }
            setOnClickListener { onClick() }
        }
    }

    private fun displayName(uri: Uri): String {
        return runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment ?: "image"
    }

    private fun outputDir(): File {
        val downloads = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "AdvancedManager/images"
        )
        return if (downloads.mkdirs() || downloads.isDirectory) {
            downloads
        } else {
            File(filesDir, "images").apply { mkdirs() }
        }
    }

    private fun convertAll() {
        if (selectedUris.isEmpty()) return
        val format = when (formatSpinner.selectedItemPosition) {
            1 -> Bitmap.CompressFormat.PNG
            2 -> Bitmap.CompressFormat.WEBP_LOSSY
            else -> Bitmap.CompressFormat.JPEG
        }
        val extension = when (format) {
            Bitmap.CompressFormat.PNG -> "png"
            Bitmap.CompressFormat.WEBP_LOSSY -> "webp"
            else -> "jpg"
        }
        val maxWidth = listOf(0, 1920, 1280, 800, 480).getOrElse(widthSpinner.selectedItemPosition) { 0 }
        val quality = qualityBar.progress.coerceIn(10, 100)
        val stripExif = stripExifCheck.isChecked
        val uris = selectedUris.toList()
        convertButton.isEnabled = false
        statusView.text = "در حال تبدیل ${uris.size} عکس…"
        lifecycleScope.launch(Dispatchers.IO) {
            var success = 0
            var failed = 0
            for ((index, uri) in uris.withIndex()) {
                val ok = runCatching {
                    convertOne(uri, format, extension, quality, maxWidth, stripExif, index)
                }.getOrDefault(false)
                if (ok) success++ else failed++
                val done = index + 1
                withContext(Dispatchers.Main) {
                    statusView.text = "تبدیل شد: $done از ${uris.size}"
                }
            }
            withContext(Dispatchers.Main) {
                convertButton.isEnabled = true
                statusView.text = "تبدیل تمام شد: $success موفق، $failed ناموفق.\nخروجی‌ها در پوشهٔ AdvancedManager/images ذخیره شدند."
                Toast.makeText(
                    this@ImageToolsActivity,
                    "تبدیل عکس‌ها تمام شد ($success موفق)",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun convertOne(
        uri: Uri,
        format: Bitmap.CompressFormat,
        extension: String,
        quality: Int,
        maxWidth: Int,
        stripExif: Boolean,
        index: Int
    ): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
        val sizeLimit = if (maxWidth > 0) maxWidth else 3000
        var sample = 1
        var w = bounds.outWidth
        var h = bounds.outHeight
        while (max(w, h) > sizeLimit) {
            w /= 2
            h /= 2
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        var bitmap = contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: return false
        try {
            bitmap = applyOrientation(uri, bitmap)
            if (maxWidth > 0 && bitmap.width > maxWidth) {
                val targetHeight = (bitmap.height * maxWidth.toFloat() / bitmap.width.toFloat())
                    .toInt().coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(bitmap, maxWidth, targetHeight, true)
                if (scaled !== bitmap) {
                    bitmap.recycle()
                    bitmap = scaled
                }
            }
            val baseName = displayName(uri).substringBeforeLast('.', "image_$index")
                .replace(Regex("[^A-Za-z0-9_\\-\\u0600-\\u06FF]"), "_")
            var outFile = File(outputDir(), "${baseName}_conv.$extension")
            var counter = 1
            while (outFile.exists()) {
                outFile = File(outputDir(), "${baseName}_conv_$counter.$extension")
                counter++
            }
            FileOutputStream(outFile).use { out ->
                if (!bitmap.compress(format, if (format == Bitmap.CompressFormat.PNG) 100 else quality, out)) {
                    return false
                }
            }
            if (!stripExif && format == Bitmap.CompressFormat.JPEG) {
                copyExifTags(uri, outFile)
            }
            return true
        } finally {
            bitmap.recycle()
        }
    }

    private fun applyOrientation(uri: Uri, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        val flipHorizontal = orientation == ExifInterface.ORIENTATION_FLIP_HORIZONTAL ||
            orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
            orientation == ExifInterface.ORIENTATION_TRANSVERSE
        val flipVertical = orientation == ExifInterface.ORIENTATION_FLIP_VERTICAL ||
            orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
            orientation == ExifInterface.ORIENTATION_TRANSVERSE
        if (degrees == 0f && !flipHorizontal && !flipVertical) return bitmap
        val matrix = Matrix().apply {
            if (flipHorizontal) postScale(-1f, 1f)
            if (flipVertical) postScale(1f, -1f)
            if (degrees != 0f) postRotate(degrees)
        }
        val transformed = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (transformed !== bitmap) bitmap.recycle()
        return transformed
    }

    private fun copyExifTags(sourceUri: Uri, outFile: File) {
        runCatching {
            val source = contentResolver.openInputStream(sourceUri)?.use { ExifInterface(it) }
                ?: return
            val target = ExifInterface(outFile.absolutePath)
            val tags = listOf(
                ExifInterface.TAG_DATETIME, ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL,
                ExifInterface.TAG_SOFTWARE, ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_F_NUMBER,
                ExifInterface.TAG_ISO_SPEED_RATINGS, ExifInterface.TAG_FOCAL_LENGTH,
                ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_FLASH,
                ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
                ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
                ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
                ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP
            )
            tags.forEach { tag ->
                source.getAttribute(tag)?.let { value -> target.setAttribute(tag, value) }
            }
            target.saveAttributes()
        }
    }
}
