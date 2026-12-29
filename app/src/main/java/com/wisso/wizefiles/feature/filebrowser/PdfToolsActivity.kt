// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.filebrowser

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.widget.EditText
import com.google.android.material.dialog.MaterialAlertDialogBuilder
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

    private enum class PdfMode { MERGE, COMPRESS, SPLIT, ROTATE, DELETE_PAGES, TO_IMAGES, WATERMARK }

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
            PdfMode.SPLIT -> splitPdf(uris.first())
            PdfMode.ROTATE -> rotatePdf(uris.first())
            PdfMode.DELETE_PAGES -> askPagesToDelete(uris.first())
            PdfMode.TO_IMAGES -> pdfToImages(uris.first())
            PdfMode.WATERMARK -> askWatermarkText(uris.first())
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
        root.addView(toolButton("جدا کردن صفحات PDF") {
            pendingMode = PdfMode.SPLIT
            pdfLauncher.launch(arrayOf("application/pdf"))
        })
        root.addView(toolButton("چرخش همهٔ صفحات ۹۰ درجه") {
            pendingMode = PdfMode.ROTATE
            pdfLauncher.launch(arrayOf("application/pdf"))
        })
        root.addView(toolButton("حذف صفحات انتخابی") {
            pendingMode = PdfMode.DELETE_PAGES
            pdfLauncher.launch(arrayOf("application/pdf"))
        })
        root.addView(toolButton("تبدیل صفحات به عکس") {
            pendingMode = PdfMode.TO_IMAGES
            pdfLauncher.launch(arrayOf("application/pdf"))
        })
        root.addView(toolButton("واترمارک و شماره صفحه") {
            pendingMode = PdfMode.WATERMARK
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
                        try {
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
                            val scaledBitmap = Bitmap.createScaledBitmap(bitmap, outWidth, outHeight, true)
                            outPage.canvas.drawBitmap(scaledBitmap, 0f, 0f, null)
                            if (scaledBitmap !== bitmap) scaledBitmap.recycle()
                            bitmap.recycle()
                            document.finishPage(outPage)
                        } finally {
                            page.close()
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

    private fun renderPageBitmap(page: PdfRenderer.Page, scale: Float): Bitmap {
        val w = (page.width * scale).toInt().coerceAtLeast(1)
        val h = (page.height * scale).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val matrix = Matrix().apply { setScale(scale, scale) }
        page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        return bitmap
    }

    private fun buildPdfFromPages(
        uri: Uri,
        prefix: String,
        rotate90: Boolean = false,
        skipPages: Set<Int> = emptySet(),
        scale: Float = 1.5f,
        overlay: ((Canvas, Bitmap, Int, Int) -> Unit)? = null
    ): File {
        var totalPages = 0
        val countPfd = contentResolver.openFileDescriptor(uri, "r")
            ?: throw IllegalStateException("فایل PDF خوانده نشد")
        countPfd.use { pdf ->
            val counter = PdfRenderer(pdf)
            counter.use { totalPages = it.pageCount }
        }
        val document = PdfDocument()
        var written = 0
        val pfd = contentResolver.openFileDescriptor(uri, "r")
            ?: throw IllegalStateException("فایل PDF خوانده نشد")
        pfd.use { pdf ->
            val renderer = PdfRenderer(pdf)
            renderer.use {
                for (index in 0 until renderer.pageCount) {
                    val pageNumber = index + 1
                    if (pageNumber in skipPages) continue
                    val page = renderer.openPage(index)
                    val source = try {
                        renderPageBitmap(page, scale)
                    } finally {
                        page.close()
                    }
                    val outBitmap = if (rotate90) {
                        val rotated = Bitmap.createBitmap(
                            source, 0, 0, source.width, source.height,
                            Matrix().apply { postRotate(90f) }, true
                        )
                        if (rotated !== source) source.recycle()
                        rotated
                    } else {
                        source
                    }
                    val info = PdfDocument.PageInfo.Builder(outBitmap.width, outBitmap.height, pageNumber).create()
                    val outPage = document.startPage(info)
                    outPage.canvas.drawBitmap(outBitmap, 0f, 0f, null)
                    overlay?.invoke(outPage.canvas, outBitmap, pageNumber, totalPages)
                    document.finishPage(outPage)
                    outBitmap.recycle()
                    written++
                }
            }
        }
        check(written > 0) { "هیچ صفحه‌ای برای ساخت خروجی باقی نماند" }
        val outFile = File(outputDir(), "$prefix-${System.currentTimeMillis()}.pdf")
        FileOutputStream(outFile).use { document.writeTo(it) }
        document.close()
        return outFile
    }

    private fun splitPdf(uri: Uri) {
        setStatus("در حال جدا کردن صفحات…")
        lifecycleScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val dir = File(outputDir(), "split-${System.currentTimeMillis()}").apply { mkdirs() }
                val pfd = contentResolver.openFileDescriptor(uri, "r")
                    ?: throw IllegalStateException("فایل PDF خوانده نشد")
                pfd.use { pdf ->
                    val renderer = PdfRenderer(pdf)
                    renderer.use {
                        for (index in 0 until renderer.pageCount) {
                            val page = renderer.openPage(index)
                            val bitmap = try {
                                renderPageBitmap(page, 1.5f)
                            } finally {
                                page.close()
                            }
                            val document = PdfDocument()
                            val info = PdfDocument.PageInfo.Builder(bitmap.width, bitmap.height, 1).create()
                            val outPage = document.startPage(info)
                            outPage.canvas.drawBitmap(bitmap, 0f, 0f, null)
                            document.finishPage(outPage)
                            FileOutputStream(File(dir, "page_${index + 1}.pdf")).use { document.writeTo(it) }
                            document.close()
                            bitmap.recycle()
                        }
                    }
                }
                dir
            }
            withContext(Dispatchers.Main) {
                result.fold(
                    onSuccess = { dir ->
                        setStatus("صفحات جدا شدند:\n${dir.absolutePath}")
                        Toast.makeText(this@PdfToolsActivity, "صفحات جدا شدند.", Toast.LENGTH_SHORT).show()
                    },
                    onFailure = { error ->
                        setStatus("خطا: ${error.message ?: error.javaClass.simpleName}")
                    }
                )
            }
        }
    }

    private fun rotatePdf(uri: Uri) {
        setStatus("در حال چرخاندن صفحات…")
        lifecycleScope.launch(Dispatchers.IO) {
            val result = runCatching { buildPdfFromPages(uri, "rotated", rotate90 = true) }
            withContext(Dispatchers.Main) {
                result.fold(
                    onSuccess = { file -> setStatus("PDF چرخانده شد:\n${file.absolutePath}") },
                    onFailure = { error -> setStatus("خطا: ${error.message ?: error.javaClass.simpleName}") }
                )
            }
        }
    }

    private fun askPagesToDelete(uri: Uri) {
        val input = EditText(this).apply {
            hint = "مثال: 2،4،6"
            setSingleLine(true)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("حذف صفحات")
            .setMessage("شمارهٔ صفحه‌هایی که حذف شوند را با کاما جدا کنید:")
            .setView(input)
            .setPositiveButton("حذف و ساخت PDF") { _, _ ->
                val pages = input.text?.toString().orEmpty()
                    .split(',', '،', ' ')
                    .mapNotNull { it.trim().toIntOrNull() }
                    .toSet()
                if (pages.isEmpty()) {
                    Toast.makeText(this, "شماره صفحه‌ای وارد نشد.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                setStatus("در حال ساخت PDF بدون صفحات انتخاب‌شده…")
                lifecycleScope.launch(Dispatchers.IO) {
                    val result = runCatching {
                        buildPdfFromPages(uri, "edited", skipPages = pages)
                    }
                    withContext(Dispatchers.Main) {
                        result.fold(
                            onSuccess = { file -> setStatus("PDF جدید ساخته شد:\n${file.absolutePath}") },
                            onFailure = { error -> setStatus("خطا: ${error.message ?: error.javaClass.simpleName}") }
                        )
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun pdfToImages(uri: Uri) {
        setStatus("در حال تبدیل صفحات به عکس…")
        lifecycleScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val dir = File(outputDir(), "pdf-images-${System.currentTimeMillis()}").apply { mkdirs() }
                var count = 0
                val pfd = contentResolver.openFileDescriptor(uri, "r")
                    ?: throw IllegalStateException("فایل PDF خوانده نشد")
                pfd.use { pdf ->
                    val renderer = PdfRenderer(pdf)
                    renderer.use {
                        for (index in 0 until renderer.pageCount) {
                            val page = renderer.openPage(index)
                            val bitmap = try {
                                renderPageBitmap(page, 2f)
                            } finally {
                                page.close()
                            }
                            FileOutputStream(File(dir, "page_${index + 1}.jpg")).use { out ->
                                bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
                            }
                            bitmap.recycle()
                            count++
                        }
                    }
                }
                check(count > 0) { "صفحه‌ای در PDF پیدا نشد" }
                dir
            }
            withContext(Dispatchers.Main) {
                result.fold(
                    onSuccess = { dir -> setStatus("عکس‌های صفحات در این پوشه ذخیره شدند:\n${dir.absolutePath}") },
                    onFailure = { error -> setStatus("خطا: ${error.message ?: error.javaClass.simpleName}") }
                )
            }
        }
    }

    private fun askWatermarkText(uri: Uri) {
        val input = EditText(this).apply {
            hint = "متن واترمارک"
            setText("مدیریت پیشرفته")
            setSingleLine(true)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("واترمارک و شماره صفحه")
            .setMessage("متن واترمارک روی همهٔ صفحات چاپ می‌شود و شمارهٔ صفحه هم اضافه می‌شود:")
            .setView(input)
            .setPositiveButton("ساخت PDF") { _, _ ->
                val text = input.text?.toString()?.trim().orEmpty()
                setStatus("در حال ساخت PDF واترمارک‌دار…")
                lifecycleScope.launch(Dispatchers.IO) {
                    val result = runCatching {
                        buildPdfFromPages(uri, "watermarked") { canvas, bitmap, pageIndex, totalPages ->
                            val cx = bitmap.width / 2f
                            val cy = bitmap.height / 2f
                            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = android.graphics.Color.argb(70, 255, 255, 255)
                                textSize = minOf(bitmap.width, bitmap.height) * 0.09f
                                textAlign = Paint.Align.CENTER
                                setShadowLayer(6f, 2f, 2f, android.graphics.Color.argb(120, 0, 0, 0))
                            }
                            canvas.save()
                            canvas.translate(cx, cy)
                            canvas.rotate(-30f)
                            canvas.drawText(text, 0f, 0f, textPaint)
                            canvas.restore()
                            val pagePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = android.graphics.Color.argb(170, 33, 33, 33)
                                textSize = minOf(bitmap.width, bitmap.height) * 0.035f
                                textAlign = Paint.Align.RIGHT
                            }
                            canvas.drawText(
                                "$pageIndex / $totalPages",
                                bitmap.width - 24f,
                                bitmap.height - 24f,
                                pagePaint
                            )
                        }
                    }
                    withContext(Dispatchers.Main) {
                        result.fold(
                            onSuccess = { file -> setStatus("PDF واترمارک‌دار ساخته شد:\n${file.absolutePath}") },
                            onFailure = { error -> setStatus("خطا: ${error.message ?: error.javaClass.simpleName}") }
                        )
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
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
