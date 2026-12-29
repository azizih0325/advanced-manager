// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.tools

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.lifecycleScope
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizerOptions
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

/**
 * On-device OCR (ML Kit): pick an image, extract its text (Persian/Arabic
 * script included), then copy, share or save it as a .txt file.
 */
class OcrActivity : AppCompatActivity() {

    private lateinit var statusView: TextView
    private lateinit var resultView: EditText

    private val pickLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) recognize(uri)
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
            text = "متن‌خوانی عکس (OCR)"
            textSize = 20f
        })
        root.addView(TextView(this).apply {
            text = "عکس را انتخاب کنید؛ متن داخل آن بدون ارسال به اینترنت خوانده می‌شود."
            textSize = 13f
            setPadding(0, (6 * density).toInt(), 0, 0)
        })
        root.addView(actionButton("انتخاب عکس") {
            pickLauncher.launch("image/*")
        })
        statusView = TextView(this).apply {
            textSize = 14f
            setPadding(0, padding, 0, 0)
        }
        root.addView(statusView)
        resultView = EditText(this).apply {
            hint = "متن استخراج‌شده این‌جا نمایش داده می‌شود…"
            minLines = 8
            gravity = android.view.Gravity.TOP
        }
        root.addView(resultView)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (10 * density).toInt(), 0, 0)
        }
        row.addView(actionButton("کپی متن", weight = 1f) { copyText() })
        row.addView(actionButton("ذخیره TXT", weight = 1f) { saveText() })
        row.addView(actionButton("اشتراک‌گذاری", weight = 1f) { shareText() })
        root.addView(row)
        setContentView(ScrollView(this).apply { addView(root) })
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun actionButton(label: String, weight: Float = 0f, onClick: () -> Unit): Button {
        val density = resources.displayMetrics.density
        return Button(this).apply {
            text = label
            textAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight)
                .apply {
                    if (weight == 0f) {
                        width = LinearLayout.LayoutParams.MATCH_PARENT
                        topMargin = (12 * density).toInt()
                    } else {
                        marginStart = (4 * density).toInt()
                        marginEnd = (4 * density).toInt()
                    }
                }
            setOnClickListener { onClick() }
        }
    }

    private fun recognize(uri: Uri) {
        statusView.text = "در حال خواندن عکس…"
        lifecycleScope.launch(Dispatchers.IO) {
            val bitmap = runCatching { decodeUpright(uri) }.getOrNull()
            withContext(Dispatchers.Main) {
                if (bitmap == null) {
                    statusView.text = "خطا: عکس خوانده نشد."
                    return@withContext
                }
                statusView.text = "در حال استخراج متن…"
                val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT)
                val image = InputImage.fromBitmap(bitmap, 0)
                recognizer.process(image)
                    .addOnSuccessListener { visionText ->
                        val text = visionText.text.trim()
                        bitmap.recycle()
                        if (text.isEmpty()) {
                            statusView.text = "متنی در عکس پیدا نشد."
                        } else {
                            resultView.setText(text)
                            statusView.text = "متن استخراج شد (${text.length} نویسه)."
                        }
                    }
                    .addOnFailureListener { error ->
                        bitmap.recycle()
                        statusView.text = "خطا در متن‌خوانی: ${error.message ?: "نامشخص"}"
                    }
                    .addOnCompleteListener { recognizer.close() }
            }
        }
    }

    private fun decodeUpright(uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        var w = bounds.outWidth
        var h = bounds.outHeight
        while (max(w, h) > 2000) {
            w /= 2
            h /= 2
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: return null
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
        if (degrees == 0f) return decoded
        val matrix = Matrix().apply { postRotate(degrees) }
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (rotated !== decoded) decoded.recycle()
        return rotated
    }

    private fun outputDir(): File {
        val downloads = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "AdvancedManager"
        )
        return if (downloads.mkdirs() || downloads.isDirectory) {
            downloads
        } else {
            File(filesDir, "ocr").apply { mkdirs() }
        }
    }

    private fun copyText() {
        val text = resultView.text?.toString().orEmpty()
        if (text.isBlank()) {
            Toast.makeText(this, "متنی برای کپی نیست.", Toast.LENGTH_SHORT).show()
            return
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("OCR", text))
        Toast.makeText(this, "متن کپی شد.", Toast.LENGTH_SHORT).show()
    }

    private fun saveText() {
        val text = resultView.text?.toString().orEmpty()
        if (text.isBlank()) {
            Toast.makeText(this, "متنی برای ذخیره نیست.", Toast.LENGTH_SHORT).show()
            return
        }
        lifecycleScope.launch(Dispatchers.IO) {
            val file = runCatching {
                val out = File(outputDir(), "ocr-${System.currentTimeMillis()}.txt")
                FileOutputStream(out).use { it.write(text.toByteArray(Charsets.UTF_8)) }
                out
            }.getOrNull()
            withContext(Dispatchers.Main) {
                if (file != null) {
                    statusView.text = "ذخیره شد:\n${file.absolutePath}"
                    Toast.makeText(this@OcrActivity, "فایل TXT ذخیره شد.", Toast.LENGTH_SHORT).show()
                } else {
                    statusView.text = "خطا در ذخیره فایل."
                }
            }
        }
    }

    private fun shareText() {
        val text = resultView.text?.toString().orEmpty()
        if (text.isBlank()) {
            Toast.makeText(this, "متنی برای اشتراک نیست.", Toast.LENGTH_SHORT).show()
            return
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(send, "اشتراک‌گذاری متن"))
    }
}
