// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.tools

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.OpenableColumns
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.wisso.wizefiles.core.files.mime.MimeType
import com.wisso.wizefiles.feature.audioplayer.SetRingtoneActivity
import com.wisso.wizefiles.storage.path.LocalAppPath
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

/**
 * Video & audio toolbox:
 * - trim a video (remux, no quality loss)
 * - extract the audio track of a video to M4A
 * - remove the audio track (mute) from a video
 * - build an animated GIF from a clip segment
 * - trim an audio file (MP3 frame-slicing or AAC remux) and offer it as a ringtone
 */
class VideoToolsActivity : AppCompatActivity() {

    private enum class Mode { TRIM_VIDEO, EXTRACT_AUDIO, MUTE_VIDEO, MAKE_GIF, TRIM_AUDIO }

    private var pendingMode: Mode = Mode.TRIM_VIDEO
    private lateinit var statusView: TextView

    private val videoLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> if (uri != null) onVideoPicked(uri) }

    private val audioLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> if (uri != null) onAudioPicked(uri) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val density = resources.displayMetrics.density
        val padding = (16 * density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }
        root.addView(TextView(this).apply {
            text = "ابزار ویدیو و صدا"
            textSize = 20f
        })
        root.addView(TextView(this).apply {
            text = "برش و استخراج بدون افت کیفیت انجام می‌شود؛ خروجی در پوشهٔ AdvancedManager ذخیره می‌شود."
            textSize = 13f
            setPadding(0, (6 * density).toInt(), 0, 0)
        })
        root.addView(modeButton("برش ویدیو") {
            pendingMode = Mode.TRIM_VIDEO
            videoLauncher.launch("video/*")
        })
        root.addView(modeButton("استخراج صدا از ویدیو") {
            pendingMode = Mode.EXTRACT_AUDIO
            videoLauncher.launch("video/*")
        })
        root.addView(modeButton("حذف صدا از ویدیو (بی‌صدا)") {
            pendingMode = Mode.MUTE_VIDEO
            videoLauncher.launch("video/*")
        })
        root.addView(modeButton("ساخت GIF از ویدیو") {
            pendingMode = Mode.MAKE_GIF
            videoLauncher.launch("video/*")
        })
        root.addView(modeButton("برش آهنگ (ساخت زنگ‌خور)") {
            pendingMode = Mode.TRIM_AUDIO
            audioLauncher.launch("audio/*")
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

    private fun modeButton(label: String, onClick: () -> Unit): Button {
        val density = resources.displayMetrics.density
        return Button(this).apply {
            text = label
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (12 * density).toInt() }
            setOnClickListener { onClick() }
        }
    }

    // ------------------------------------------------------------------ picks

    private fun onVideoPicked(uri: Uri) {
        when (pendingMode) {
            Mode.EXTRACT_AUDIO -> runRemux(uri, Mode.EXTRACT_AUDIO, 0.0, 0.0)
            Mode.MUTE_VIDEO -> runRemux(uri, Mode.MUTE_VIDEO, 0.0, 0.0)
            else -> probeDuration(uri) { duration ->
                if (pendingMode == Mode.MAKE_GIF) {
                    showRangeDialog(
                        title = "ساخت GIF",
                        startLabel = "شروع (ثانیه)",
                        endLabel = "مدت (ثانیه، حداکثر ۳۰)",
                        defaultStart = 0.0,
                        defaultEnd = min(10.0, duration),
                        onConfirm = { start, len -> runGif(uri, start, len) }
                    )
                } else {
                    showRangeDialog(
                        title = "برش ویدیو",
                        startLabel = "شروع (ثانیه)",
                        endLabel = "پایان (ثانیه)",
                        defaultStart = 0.0,
                        defaultEnd = duration,
                        onConfirm = { start, end -> runRemux(uri, Mode.TRIM_VIDEO, start, end) }
                    )
                }
            }
        }
    }

    private fun onAudioPicked(uri: Uri) {
        probeDuration(uri) { duration ->
            showRangeDialog(
                title = "برش آهنگ",
                startLabel = "شروع (ثانیه)",
                endLabel = "پایان (ثانیه)",
                defaultStart = 0.0,
                defaultEnd = duration,
                onConfirm = { start, end -> runAudioTrim(uri, start, end) }
            )
        }
    }

    private fun probeDuration(uri: Uri, callback: (Double) -> Unit) {
        statusView.text = "در حال خواندن مشخصات فایل…"
        lifecycleScope.launch(Dispatchers.IO) {
            val duration = probeDurationSeconds(uri)
            withContext(Dispatchers.Main) { callback(duration) }
        }
    }

    private fun probeDurationSeconds(uri: Uri): Double {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(this, uri)
            val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toDoubleOrNull() ?: 0.0
            ms / 1000.0
        } catch (_: Exception) {
            0.0
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun showRangeDialog(
        title: String,
        startLabel: String,
        endLabel: String,
        defaultStart: Double,
        defaultEnd: Double,
        onConfirm: (Double, Double) -> Unit
    ) {
        val density = resources.displayMetrics.density
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                (20 * density).toInt(), (8 * density).toInt(),
                (20 * density).toInt(), 0
            )
        }
        fun numberField(label: String, value: Double): EditText = EditText(this).apply {
            hint = label
            setText(if (value == value.toInt().toDouble()) value.toInt().toString() else "%.1f".format(value))
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or
                android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            setSingleLine(true)
        }
        val startField = numberField(startLabel, defaultStart)
        val endField = numberField(endLabel, defaultEnd)
        layout.addView(TextView(this).apply { text = startLabel; textSize = 13f })
        layout.addView(startField)
        layout.addView(TextView(this).apply {
            text = endLabel
            textSize = 13f
            setPadding(0, (10 * density).toInt(), 0, 0)
        })
        layout.addView(endField)
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(layout)
            .setPositiveButton("اجرا") { _, _ ->
                val start = startField.text?.toString()?.toDoubleOrNull() ?: 0.0
                val end = endField.text?.toString()?.toDoubleOrNull() ?: 0.0
                if (end <= start) {
                    Toast.makeText(this, "بازهٔ انتخاب‌شده معتبر نیست.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                onConfirm(start.coerceAtLeast(0.0), end)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ------------------------------------------------------------- remux core

    private fun outputDir(sub: String): File {
        val downloads = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "AdvancedManager/$sub"
        )
        return if (downloads.mkdirs() || downloads.isDirectory) {
            downloads
        } else {
            File(filesDir, sub).apply { mkdirs() }
        }
    }

    private fun baseName(uri: Uri, fallback: String): String {
        val name = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment ?: fallback
        return name.substringBeforeLast('.', fallback)
            .replace(Regex("[^A-Za-z0-9_\\-\\u0600-\\u06FF]"), "_")
    }

    private fun runRemux(uri: Uri, mode: Mode, startSec: Double, endSec: Double) {
        statusView.text = "در حال پردازش…"
        lifecycleScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val wantVideo = mode == Mode.TRIM_VIDEO || mode == Mode.MUTE_VIDEO
                val wantAudio = mode == Mode.TRIM_VIDEO || mode == Mode.EXTRACT_AUDIO
                val sub = if (mode == Mode.EXTRACT_AUDIO) "audio" else "videos"
                val ext = when (mode) {
                    Mode.EXTRACT_AUDIO -> "m4a"
                    else -> "mp4"
                }
                val out = File(outputDir(sub), "${baseName(uri, "video")}_out_${System.currentTimeMillis()}.$ext")
                remux(
                    uri, out, wantVideo, wantAudio,
                    startUs = (startSec * 1_000_000).toLong(),
                    endUs = if (endSec <= 0.0) 0L else (endSec * 1_000_000).toLong()
                )
                out
            }
            withContext(Dispatchers.Main) {
                result.fold(
                    onSuccess = { file ->
                        statusView.text = "تمام شد:\n${file.absolutePath}"
                        Toast.makeText(this@VideoToolsActivity, "فایل ساخته شد.", Toast.LENGTH_SHORT).show()
                    },
                    onFailure = { error ->
                        statusView.text = "خطا: ${error.message ?: error.javaClass.simpleName}"
                    }
                )
            }
        }
    }

    private fun remux(input: Uri, output: File, wantVideo: Boolean, wantAudio: Boolean, startUs: Long, endUs: Long) {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        val afd = contentResolver.openAssetFileDescriptor(input, "r")
            ?: throw IllegalStateException("بازکردن فایل ورودی ناموفق بود")
        try {
            extractor.setDataSource(afd)
            val selected = mutableListOf<Int>()
            var audioMime: String? = null
            var videoMime: String? = null
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
                when {
                    mime.startsWith("video/") -> {
                        videoMime = mime
                        if (wantVideo) selected.add(i)
                    }
                    mime.startsWith("audio/") -> {
                        audioMime = mime
                        if (wantAudio) selected.add(i)
                    }
                }
            }
            check(selected.isNotEmpty()) { "ترک مناسب در فایل پیدا نشد" }
            val muxerFormat = when {
                audioMime == "audio/ogg" && videoMime == null -> MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG
                videoMime?.contains("webm") == true -> MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
                else -> MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            }
            muxer = MediaMuxer(output.absolutePath, muxerFormat)
            val trackMap = HashMap<Int, Int>()
            selected.forEach { index ->
                extractor.selectTrack(index)
                trackMap[index] = muxer!!.addTrack(extractor.getTrackFormat(index))
            }
            if (startUs > 0) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }
            muxer!!.start()
            val buffer = ByteBuffer.allocate(8 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            while (true) {
                val trackIndex = extractor.sampleTrackIndex
                if (trackIndex < 0) break
                val outTrack = trackMap[trackIndex]
                val pts = extractor.sampleTime
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                if (outTrack != null && pts >= startUs && (endUs <= 0L || pts < endUs)) {
                    info.set(0, size, max(0L, pts - startUs), extractor.sampleFlags)
                    muxer!!.writeSampleData(outTrack, buffer, info)
                }
                extractor.advance()
            }
            runCatching { muxer!!.stop() }
            if (output.length() == 0L) throw IllegalStateException("خروجی خالی است؛ بازهٔ انتخاب‌شده را بررسی کنید")
        } catch (error: Exception) {
            output.delete()
            throw error
        } finally {
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
            runCatching { afd.close() }
        }
    }

    // --------------------------------------------------------------- audio trim

    private fun runAudioTrim(uri: Uri, startSec: Double, endSec: Double) {
        statusView.text = "در حال برش آهنگ…"
        lifecycleScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val name = baseName(uri, "audio")
                val isMp3 = contentResolver.getType(uri) == "audio/mpeg" ||
                    displayNameLower(uri).endsWith(".mp3")
                if (isMp3) {
                    val out = File(outputDir("ringtones"), "${name}_trim_${System.currentTimeMillis()}.mp3")
                    trimMp3(uri, out, startSec, endSec)
                    out
                } else {
                    val out = File(outputDir("ringtones"), "${name}_trim_${System.currentTimeMillis()}.m4a")
                    remux(uri, out, wantVideo = false, wantAudio = true, (startSec * 1e6).toLong(), (endSec * 1e6).toLong())
                    out
                }
            }
            withContext(Dispatchers.Main) {
                result.fold(
                    onSuccess = { file -> offerRingtone(file) },
                    onFailure = { error ->
                        statusView.text = "خطا: ${error.message ?: error.javaClass.simpleName}"
                    }
                )
            }
        }
    }

    private fun displayNameLower(uri: Uri): String {
        return runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()?.lowercase() ?: uri.lastPathSegment?.lowercase().orEmpty()
    }

    private fun offerRingtone(file: File) {
        statusView.text = "برش آماده شد:\n${file.absolutePath}"
        MaterialAlertDialogBuilder(this)
            .setTitle("تنظیم به‌عنوان زنگ‌خور؟")
            .setMessage("قطعهٔ بریده‌شده به‌عنوان آهنگ زنگ تنظیم شود؟")
            .setPositiveButton("بله، تنظیم کن") { _, _ ->
                val mime = when (file.extension.lowercase()) {
                    "mp3" -> "audio/mpeg"
                    "ogg" -> "audio/ogg"
                    else -> "audio/mp4"
                }
                startActivity(
                    SetRingtoneActivity.createIntent(
                        this, LocalAppPath(file), MimeType(mime), file.name
                    )
                )
            }
            .setNegativeButton("بعداً", null)
            .show()
    }

    /**
     * Cuts an MP3 by selecting whole MPEG frames whose time range overlaps
     * [startSec, endSec). No decoding happens, so the result is lossless.
     */
    private fun trimMp3(uri: Uri, output: File, startSec: Double, endSec: Double) {
        val temp = File(cacheDir, "mp3trim_${System.currentTimeMillis()}.mp3")
        try {
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(temp).use { out -> input.copyTo(out) }
            } ?: throw IllegalStateException("فایل صوتی خوانده نشد")
            val brMpeg1 = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
            val brMpeg2 = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)
            val srMpeg1 = intArrayOf(44100, 48000, 32000)
            val srMpeg2 = intArrayOf(22050, 24000, 16000)
            val srMpeg25 = intArrayOf(11025, 12000, 8000)
            val raf = RandomAccessFile(temp, "r")
            val total = raf.length()
            var pos = 0L
            raf.seek(0)
            val head = ByteArray(10)
            if (total >= 10) {
                raf.readFully(head)
                if (head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte()) {
                    var size = ((head[6].toInt() and 0x7F) shl 21) or
                        ((head[7].toInt() and 0x7F) shl 14) or
                        ((head[8].toInt() and 0x7F) shl 7) or
                        (head[9].toInt() and 0x7F)
                    pos = 10L + size
                    if (head[5].toInt() and 0x10 != 0) pos += 10
                }
                raf.seek(pos)
            }
            BufferedOutputStream(FileOutputStream(output)).use { out ->
                var currentTime = 0.0
                var written = 0
                val header = ByteArray(4)
                while (pos + 4 <= total) {
                    raf.seek(pos)
                    raf.readFully(header)
                    if (header[0] == 'T'.code.toByte() && header[1] == 'A'.code.toByte() &&
                        header[2] == 'G'.code.toByte()
                    ) {
                        break // ID3v1 trailer
                    }
                    val b0 = header[0].toInt() and 0xFF
                    val b1 = header[1].toInt() and 0xFF
                    val b2 = header[2].toInt() and 0xFF
                    if (b0 != 0xFF || (b1 and 0xE0) != 0xE0) {
                        pos++
                        continue
                    }
                    val versionBits = (b1 shr 3) and 0x3
                    val layerBits = (b1 shr 1) and 0x3
                    if (layerBits != 1 || versionBits == 1) {
                        pos++
                        continue
                    }
                    val bitrateIdx = (b2 shr 4) and 0xF
                    val sampleIdx = (b2 shr 2) and 0x3
                    val padding = (b2 shr 1) and 0x1
                    if (bitrateIdx == 0 || bitrateIdx == 15 || sampleIdx == 3) {
                        pos++
                        continue
                    }
                    val bitrate = if (versionBits == 3) brMpeg1[bitrateIdx] else brMpeg2[bitrateIdx]
                    val sampleRate = when (versionBits) {
                        3 -> srMpeg1[sampleIdx]
                        2 -> srMpeg2[sampleIdx]
                        else -> srMpeg25[sampleIdx]
                    }
                    val frameLen = if (versionBits == 3) {
                        144 * bitrate * 1000 / sampleRate + padding
                    } else {
                        72 * bitrate * 1000 / sampleRate + padding
                    }
                    if (frameLen <= 4) {
                        pos++
                        continue
                    }
                    val frameDuration = (if (versionBits == 3) 1152.0 else 576.0) / sampleRate
                    if (currentTime >= startSec && currentTime < endSec) {
                        val toRead = minOf(frameLen.toLong(), total - pos).toInt()
                        val frame = ByteArray(toRead)
                        raf.seek(pos)
                        raf.readFully(frame)
                        out.write(frame)
                        out.flush()
                        written++
                    }
                    currentTime += frameDuration
                    pos += frameLen
                }
                check(written > 0) { "بازهٔ انتخاب‌شده معتبر نیست" }
            }
            raf.close()
        } finally {
            temp.delete()
        }
    }

    // -------------------------------------------------------------------- GIF

    private fun runGif(uri: Uri, startSec: Double, lengthSec: Double) {
        statusView.text = "در حال ساخت GIF…"
        lifecycleScope.launch(Dispatchers.IO) {
            val result = runCatching { buildGif(uri, startSec, lengthSec.coerceAtMost(30.0)) }
            withContext(Dispatchers.Main) {
                result.fold(
                    onSuccess = { file ->
                        statusView.text = "GIF ساخته شد:\n${file.absolutePath}"
                        Toast.makeText(this@VideoToolsActivity, "GIF ساخته شد.", Toast.LENGTH_SHORT).show()
                    },
                    onFailure = { error ->
                        statusView.text = "خطا: ${error.message ?: error.javaClass.simpleName}"
                    }
                )
            }
        }
    }

    private fun buildGif(uri: Uri, startSec: Double, lengthSec: Double): File {
        val retriever = MediaMetadataRetriever()
        val framesPixels = mutableListOf<IntArray>()
        var frameWidth = 0
        var frameHeight = 0
        try {
            retriever.setDataSource(this, uri)
            val totalMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val startMs = (startSec * 1000).toLong().coerceIn(0L, max(0L, totalMs))
            val effectiveMs = min(
                (lengthSec * 1000).toLong().coerceAtLeast(1L),
                max(1L, totalMs - startMs)
            )
            val stepMs = max(100L, effectiveMs / 150L)
            var timeMs = startMs
            while (timeMs < startMs + effectiveMs && framesPixels.size < 160) {
                val frame = retriever.getFrameAtTime(
                    timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                )
                if (frame != null) {
                    val bmp = if (frame.width > 480) {
                        val nh = (frame.height * 480f / frame.width).toInt().coerceAtLeast(1)
                        Bitmap.createScaledBitmap(frame, 480, nh, true)
                    } else {
                        frame
                    }
                    if (frameWidth == 0) {
                        frameWidth = bmp.width
                        frameHeight = bmp.height
                    } else if (bmp.width != frameWidth || bmp.height != frameHeight) {
                        val resized = Bitmap.createScaledBitmap(bmp, frameWidth, frameHeight, true)
                        if (resized !== bmp) bmp.recycle()
                        val pixels = IntArray(frameWidth * frameHeight)
                        resized.getPixels(pixels, 0, frameWidth, 0, 0, frameWidth, frameHeight)
                        resized.recycle()
                        framesPixels.add(pixels)
                        timeMs += stepMs
                        continue
                    }
                    val pixels = IntArray(frameWidth * frameHeight)
                    bmp.getPixels(pixels, 0, frameWidth, 0, 0, frameWidth, frameHeight)
                    if (bmp !== frame) bmp.recycle()
                    frame.recycle()
                    framesPixels.add(pixels)
                }
                timeMs += stepMs
            }
        } finally {
            runCatching { retriever.release() }
        }
        check(framesPixels.isNotEmpty()) { "قابی از ویدیو خوانده نشد" }
        val (palette, indexFrames) = quantizeFrames(framesPixels)
        val out = File(outputDir("gifs"), "anim_${System.currentTimeMillis()}.gif")
        val delayCs = 10
        GifEncoder(frameWidth, frameHeight, palette).writeTo(out, indexFrames, delayCs)
        return out
    }

    /** Popularity palette (top-256 colours of a 15-bit histogram) + nearest-colour mapping cached per 15-bit key. */
    private fun quantizeFrames(frames: List<IntArray>): Pair<IntArray, List<ByteArray>> {
        val counts = IntArray(32768)
        frames.forEach { pixels ->
            pixels.forEach { px ->
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                val key = ((r shr 3) shl 10) or ((g shr 3) shl 5) or (b shr 3)
                counts[key]++
            }
        }
        val topKeys = (0 until 32768).filter { counts[it] > 0 }
            .sortedByDescending { counts[it] }
            .take(256)
        val palette = IntArray(256)
        topKeys.forEachIndexed { index, key ->
            val r5 = (key shr 10) and 0x1F
            val g5 = (key shr 5) and 0x1F
            val b5 = key and 0x1F
            val r = (r5 shl 3) or (r5 shr 2)
            val g = (g5 shl 3) or (g5 shr 2)
            val b = (b5 shl 3) or (b5 shr 2)
            palette[index] = (r shl 16) or (g shl 8) or b
        }
        val mapping = IntArray(32768) { -1 }
        fun nearestIndex(key: Int): Int {
            val cached = mapping[key]
            if (cached >= 0) return cached
            val r5 = (key shr 10) and 0x1F
            val g5 = (key shr 5) and 0x1F
            val b5 = key and 0x1F
            val r = (r5 shl 3) or (r5 shr 2)
            val g = (g5 shl 3) or (g5 shr 2)
            val b = (b5 shl 3) or (b5 shr 2)
            var best = 0
            var bestDist = Int.MAX_VALUE
            for (i in palette.indices) {
                val pr = (palette[i] shr 16) and 0xFF
                val pg = (palette[i] shr 8) and 0xFF
                val pb = palette[i] and 0xFF
                val dr = r - pr
                val dg = g - pg
                val db = b - pb
                val dist = dr * dr + dg * dg + db * db
                if (dist < bestDist) {
                    bestDist = dist
                    best = i
                }
            }
            mapping[key] = best
            return best
        }
        val indexed = frames.map { pixels ->
            ByteArray(pixels.size) { pos ->
                val px = pixels[pos]
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                val key = ((r shr 3) shl 10) or ((g shr 3) shl 5) or (b shr 3)
                nearestIndex(key).toByte()
            }
        }
        return palette to indexed
    }

    /** Minimal GIF89a writer with LZW compression and an infinite loop extension. */
    private class GifEncoder(
        private val width: Int,
        private val height: Int,
        private val paletteRgb: IntArray
    ) {
        fun writeTo(outFile: File, frames: List<ByteArray>, delayCentiseconds: Int) {
            BufferedOutputStream(FileOutputStream(outFile)).use { out ->
                out.write("GIF89a".toByteArray(Charsets.US_ASCII))
                writeShort(out, width)
                writeShort(out, height)
                out.write(0xF7) // global colour table, 256 entries
                out.write(0)
                out.write(0)
                paletteRgb.forEach { rgb ->
                    out.write((rgb shr 16) and 0xFF)
                    out.write((rgb shr 8) and 0xFF)
                    out.write(rgb and 0xFF)
                }
                // NETSCAPE2.0 looping extension
                out.write(byteArrayOf(0x21, 0xFF.toByte(), 11))
                out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
                out.write(byteArrayOf(3, 1, 0, 0, 0))
                frames.forEach { frame ->
                    // Graphic Control Extension
                    out.write(byteArrayOf(0x21, 0xF9.toByte(), 4, 0))
                    writeShort(out, delayCentiseconds)
                    out.write(0)
                    out.write(0)
                    // Image Descriptor
                    out.write(0x2C)
                    writeShort(out, 0)
                    writeShort(out, 0)
                    writeShort(out, width)
                    writeShort(out, height)
                    out.write(0)
                    // LZW data
                    val minCodeSize = 8
                    out.write(minCodeSize)
                    val compressed = lzwCompress(frame, minCodeSize)
                    var offset = 0
                    while (offset < compressed.size) {
                        val chunk = min(255, compressed.size - offset)
                        out.write(chunk)
                        out.write(compressed, offset, chunk)
                        offset += chunk
                    }
                    out.write(0)
                }
                out.write(0x3B)
            }
        }

        private fun writeShort(out: java.io.OutputStream, value: Int) {
            out.write(value and 0xFF)
            out.write((value shr 8) and 0xFF)
        }

        private fun lzwCompress(indices: ByteArray, minCodeSize: Int): ByteArray {
            val result = ByteArrayOutputStream()
            var accumulator = 0
            var bitsInAccumulator = 0
            var codeSize = minCodeSize + 1
            val clearCode = 1 shl minCodeSize
            val endCode = clearCode + 1
            fun emit(code: Int) {
                accumulator = accumulator or (code shl bitsInAccumulator)
                bitsInAccumulator += codeSize
                while (bitsInAccumulator >= 8) {
                    result.write(accumulator and 0xFF)
                    accumulator = accumulator ushr 8
                    bitsInAccumulator -= 8
                }
            }
            val dictionary = HashMap<Int, Int>()
            var nextCode = endCode + 1
            fun resetDictionary() {
                dictionary.clear()
                nextCode = endCode + 1
                codeSize = minCodeSize + 1
            }
            resetDictionary()
            emit(clearCode)
            if (indices.isEmpty()) {
                emit(endCode)
            } else {
                var prefix = indices[0].toInt() and 0xFF
                for (i in 1 until indices.size) {
                    val pixel = indices[i].toInt() and 0xFF
                    val key = (prefix shl 8) or pixel
                    val existing = dictionary[key]
                    if (existing != null) {
                        prefix = existing
                    } else {
                        emit(prefix)
                        if (nextCode < 4096) {
                            dictionary[key] = nextCode++
                            if (nextCode > (1 shl codeSize) - 1 && codeSize < 12) {
                                codeSize++
                            }
                        } else {
                            emit(clearCode)
                            resetDictionary()
                        }
                        prefix = pixel
                    }
                }
                emit(prefix)
                emit(endCode)
            }
            if (bitsInAccumulator > 0) {
                result.write(accumulator and 0xFF)
            }
            return result.toByteArray()
        }
    }
}
