package dev.anilbeesetti.nextplayer.core.common

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Logger {

    @Volatile
    private var logFile: File? = null

    private val lock = Any()
    private val timeFormat = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    private const val maxLogBytes = 2_000_000L

    /** Also mirror logs to wize-debug.log in the app's external files dir for easy sharing. */
    fun init(context: Context) {
        if (logFile != null) return
        logFile = runCatching {
            val dir = context.applicationContext.getExternalFilesDir(null)
                ?: context.applicationContext.filesDir
            File(dir, "wize-debug.log")
        }.getOrNull()
    }

    private fun append(level: String, tag: String, message: String) {
        val file = logFile ?: return
        synchronized(lock) {
            runCatching {
                if (file.length() > maxLogBytes) file.delete()
                file.appendText("${timeFormat.format(Date())} $level/$tag: $message\n")
            }
        }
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
