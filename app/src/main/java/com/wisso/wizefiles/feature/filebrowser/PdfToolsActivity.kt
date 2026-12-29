// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.filebrowser

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Offline PDF tools: images to PDF, PDF merge and PDF compression.
 * All rendering happens on the IO dispatcher; the UI only collects picks
 * and reports progress so large documents never freeze the screen.
 */
class PdfToolsActivity : AppCompatActivity() {

    private enum class PdfMode { MERGE, COMPRESS }

    private var pendingMode: PdfMode = PdfMode.MERGE
    private lateinit var statusView: TextView

    private val imagesLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            convertImages(uris)
        }
    }

    private val pdfLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isEmpty()) return@registerForActivityResult
        when (pendingMode) {
            PdfMode.MERGE -> mergePdfs(uris)
            PdfMode.COMPRESS -> compressPdf(uris.first())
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
        val title = TextView(this).apply {
            text = "ابزار PDF"
            textSize = 20f
        }
        root.addView(title)
        root.addView(toolButton("تصاویر به PDF") {
            imagesLauncher.launch(arrayOf("image/*"))
        })
        root.addView(toolButton("ادغام چند PDF") {
            pendingMode = PdfMode.MERGE
            pdfLauncher.launch(arrayOf("application/pdf"))
        })
        root.addView(toolButton("فشرده‌سازی PDF") {
            pendingMode = PdfMode.COMPRESS
            pdfLauncher.launch(arrayOf("application/pdf"))
        })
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

    private fun toolButton(label: String, onClick: () -> Unit): Button {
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

    private fun setStatus(text: String) {
        statusView.text = text
    }

    private fun outputDir(): File {
        val downloads = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "AdvancedManager"
        )
        val dir = if (downloads.mkdirs() || downloads.isDirectory) {
            downloads
        } else {
            File(filesDir, "pdfs").apply { mkdirs() }
        }
        return dir
    }

    private fun convertImages(uris: List<Uri>) {
        setStatus("در حال ساخت PDF از ${uris.size} تصویر…")
        lifecycleScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val document = PdfDocument()
                var pages = 0
                for (uri in uris) {
                    val bitmap = contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it)
                    } ?: continue
                    try {
                        val scaled = scaleBitmap(bitmap, maxDimension = 1754)
                        val pageInfo = PdfDocument.PageInfo.Builder(
                            scaled.width.coerceAtLeast(1),
                            scaled.height.coerceAtLeast(1),
                            pages + 1
                        ).create()
                        val page = document.startPage(pageInfo)
                        page.canvas.drawBitmap(scaled, 0f, 0f, null)
                        document.finishPage(page)
                        pages++
                        if (scaled !== bitmap) scaled.recycle()
                    } finally {
                        bitmap.recycle()
                    }
                }
                check(pages > 0) { "هیچ تصویری خوانده نشد" }
                val outFile = File(outputDir(), "images-${System.currentTimeMillis()}.pdf")
                FileOutputStream(outFile).use { document.writeTo(it) }
                document.close()
                outFile
            }
            withContext(Dispatchers.Main) {
                result.fold(
                    onSuccess = { file ->
                        setStatus("PDF ساخته شد:\n${file.absolutePath}")
                        Toast.makeText(this@PdfToolsActivity, "PDF ساخته شد", Toast.LENGTH_SHORT).show()
                    },
                    onFailure = { error ->
                        setStatus("خطا: ${error.message ?: error.javaClass.simpleName}")
                    }
                )
            }
        }
    }

    private fun mergePdfs(uris: List<Uri>) {
        setStatus("در حال ادغام ${uris.size} فایل PDF…")
        lifecycleScope.launch(Dispatchers.IO) {
            val result = runCatching { renderPdfs(uris, scale = 1f, compress = false) }
            withContext(Dispatchers.Main) {
                result.fold(
                    onSuccess = { file ->
                        setStatus("PDF ادغام‌شده:\n${file.absolutePath}")
                        Toast.makeText(this@PdfToolsActivity, "ادغام انجام شد", Toast.LENGTH_SHORT).show()
                    },
                    onFailure = { error ->
                        setStatus("خطا: ${error.message ?: error.javaClass.simpleName}")
                    }
                )
            }
        }
    }

    private fun compressPdf(uri: Uri) {
        setStatus("در حال فشرده‌سازی PDF…")
        lifecycleScope.launch(Dispatchers.IO) {
            val result = runCatching { renderPdfs(listOf(uri), scale = 0.6f, compress = true) }
            withContext(Dispatchers.Main) {
                result.fold(
                    onSuccess = { file ->
                        setStatus("PDF فشرده‌شده:\n${file.absolutePath}")
                        Toast.makeText(this@PdfToolsActivity, "فشرده‌سازی انجام شد", Toast.LENGTH_SHORT).show()
                    },
                    onFailure = { error ->
                        setStatus("خطا: ${error.message ?: error.javaClass.simpleName}")
                    }
                )
            }
        }
    }

    /** Renders every page of the given PDFs into one new PDF; [compress] shrinks page rasters. */
    private fun renderPdfs(uris: List<Uri>, scale: Float, compress: Boolean): File {
        val document = PdfDocument()
        var pageNumber = 0
        for (uri in uris) {
            val pfd = contentResolver.openFileDescriptor(uri, "r")
                ?: throw IllegalStateException("فایل PDF خوانده نشد")
            pfd.use {
                val renderer = PdfRenderer(it)
                renderer.use {
                    for (index in 0 until renderer.pageCount) {
                        val page = renderer.openPage(index)
                        page.use {
                            pageNumber++
                            val outWidth = (page.width * scale).toInt().coerceAtLeast(1)
                            val outHeight = (page.height * scale).toInt().coerceAtLeast(1)
                            val pageInfo = PdfDocument.PageInfo.Builder(outWidth, outHeight, pageNumber).create()
                            val outPage = document.startPage(pageInfo)
                            val bitmap = Bitmap.createBitmap(
                                page.width.coerceAtLeast(1),
                                page.height.coerceAtLeast(1),
                                Bitmap.Config.ARGB_8888
                            )
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            outPage.canvas.drawBitmap(
                                Bitmap.createScaledBitmap(bitmap, outWidth, outHeight, true),
                                0f, 0f, null
                            )
                            bitmap.recycle()
                            document.finishPage(outPage)
                        }
                    }
                }
            }
        }
        check(pageNumber > 0) { "هیچ صفحه‌ای در فایل‌ها پیدا نشد" }
        val prefix = if (compress) "compressed" else "merged"
        val outFile = File(outputDir(), "$prefix-${System.currentTimeMillis()}.pdf")
        FileOutputStream(outFile).use { document.writeTo(it) }
        document.close()
        return outFile
    }

    private fun scaleBitmap(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxDimension || longest <= 0) return bitmap
        val factor = maxDimension.toFloat() / longest.toFloat()
        val width = (bitmap.width * factor).toInt().coerceAtLeast(1)
        val height = (bitmap.height * factor).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, width, height, true)
    }
}
