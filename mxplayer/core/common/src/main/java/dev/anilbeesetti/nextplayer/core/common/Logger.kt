package dev.anilbeesetti.nextplayer.core.common

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

object Logger {

    @Volatile
    private var logFile: File? = null

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var downloadsUri: Uri? = null

    private val lock = Any()
    private val timeFormat = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    private const val maxLogBytes = 2_000_000L
    private const val downloadsFileName = "wize-debug.log"
    private const val exportsEveryAppends = 25
    private const val EXPORT_INTERVAL_MS = 1_000L

    private var appendsSinceExport = 0

    @Volatile
    private var lastExportAtMs = 0L

    private val exportExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "wize-log-export").apply { isDaemon = true }
    }

    /** Also mirror logs to wize-debug.log in the app's external files dir for easy sharing. */
    fun init(context: Context) {
        if (logFile != null) return
        synchronized(lock) {
            if (logFile != null) return
            appContext = context.applicationContext
            logFile = runCatching {
                val dir = context.applicationContext.getExternalFilesDir(null)
                    ?: context.applicationContext.filesDir
                File(dir, downloadsFileName)
            }.getOrNull()
        }
        exportToDownloads()
    }

    private fun append(level: String, tag: String, message: String) {
        val file = logFile ?: return
        val shouldExport: Boolean
        synchronized(lock) {
            runCatching {
                if (file.length() > maxLogBytes) file.delete()
                file.appendText("${timeFormat.format(Date())} $level/$tag: $message\n")
            }
            appendsSinceExport++
            val nowMs = System.currentTimeMillis()
            shouldExport = level == "E" ||
                appendsSinceExport >= exportsEveryAppends ||
                nowMs - lastExportAtMs >= EXPORT_INTERVAL_MS
            if (shouldExport) {
                appendsSinceExport = 0
                lastExportAtMs = nowMs
            }
        }
        if (shouldExport) exportToDownloads()
    }

    /**
     * Copies the current log file to `Downloads/wize-debug.log` in shared storage
     * (via MediaStore, no storage permission needed) so the exact failure cause
     * is always available to the user after a crash or a failed playback.
     */
    private fun exportToDownloads() {
        val context = appContext ?: return
        val source = logFile ?: return
        exportExecutor.execute {
            runCatching {
                val uri = downloadsUri ?: findOrCreateDownloadsUri(context)
                    ?.also { downloadsUri = it }
                    ?: return@runCatching
                context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    source.inputStream().use { input -> input.copyTo(out) }
                }
            }
        }
    }

    private fun findOrCreateDownloadsUri(context: Context): Uri? {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        runCatching {
            resolver.query(
                collection,
                arrayOf(MediaStore.Downloads._ID),
                "${MediaStore.Downloads.DISPLAY_NAME} = ?",
                arrayOf(downloadsFileName),
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    return ContentUris.withAppendedId(collection, cursor.getLong(0))
                }
            }
        }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, downloadsFileName)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(
                MediaStore.Downloads.RELATIVE_PATH,
                "${Environment.DIRECTORY_DOWNLOADS}/",
            )
        }
        return resolver.insert(collection, values)
    }

    fun logDebug(tag: String, message: String) {
        Log.d(
            "Logger - $tag",
            message,
        )
        append("D", tag, message)
    }

    fun logInfo(tag: String, message: String) {
        Log.i(
            "Logger - $tag",
            message,
        )
        append("I", tag, message)
    }

    fun logError(tag: String, message: String) {
        Log.e(
            "Logger - $tag",
            message,
        )
        append("E", tag, message)
    }
}
