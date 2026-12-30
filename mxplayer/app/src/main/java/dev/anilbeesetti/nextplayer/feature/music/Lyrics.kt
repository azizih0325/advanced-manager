package dev.anilbeesetti.nextplayer.feature.music

import android.net.Uri
import dev.anilbeesetti.nextplayer.core.model.AudioTrack
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LyricLine(
    val startMs: Long,
    val text: String,
)

/**
 * Parses sidecar lyric files (LRC and SRT) that sit next to the audio file,
 * e.g. `song.mp3` + `song.lrc`.
 */
object LyricsParser {

    private val lrcTimestamp = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val srtTimestamp =
        Regex("""(\d+):(\d{2}):(\d{2})[,.](\d{1,3})\s*-->\s*(\d+):(\d{2}):(\d{2})[,.](\d{1,3})""")
    private val htmlTag = Regex("<[^>]+>")

    fun parse(text: String): List<LyricLine> {
        if (text.isBlank()) return emptyList()
        return if (text.contains("-->")) parseSrt(text) else parseLrc(text)
    }

    private fun parseLrc(text: String): List<LyricLine> {
        val lines = mutableListOf<LyricLine>()
        text.lineSequence().forEach { rawLine ->
            val matches = lrcTimestamp.findAll(rawLine).toList()
            if (matches.isEmpty()) return@forEach
            val lyric = rawLine.substring(matches.last().range.last + 1).trim()
            if (lyric.isEmpty()) return@forEach
            matches.forEach { match ->
                val minutes = match.groupValues[1].toLongOrNull() ?: return@forEach
                val seconds = match.groupValues[2].toLongOrNull() ?: return@forEach
                val fraction = match.groupValues[3]
                val millis = if (fraction.isEmpty()) {
                    0L
                } else {
                    fraction.padEnd(3, '0').take(3).toLongOrNull() ?: 0L
                }
                lines += LyricLine(
                    startMs = minutes * 60_000L + seconds * 1_000L + millis,
                    text = lyric,
                )
            }
        }
        return lines.sortedBy { it.startMs }
    }

    private fun parseSrt(text: String): List<LyricLine> {
        val lines = mutableListOf<LyricLine>()
        text.replace("\r\n", "\n").split("\n\n").forEach { block ->
            val blockLines = block.lines()
            val timeIndex = blockLines.indexOfFirst { it.contains("-->") }
            if (timeIndex < 0) return@forEach
            val match = srtTimestamp.find(blockLines[timeIndex]) ?: return@forEach
            val startMs = timestampToMs(groups = match.groupValues, offset = 1)
            val lyric = blockLines
                .drop(timeIndex + 1)
                .joinToString(separator = " ") { it.trim() }
                .replace(htmlTag, "")
                .trim()
            if (lyric.isNotEmpty()) {
                lines += LyricLine(startMs = startMs, text = lyric)
            }
        }
        return lines.sortedBy { it.startMs }
    }

    private fun timestampToMs(groups: List<String>, offset: Int): Long {
        fun part(index: Int): Long = groups.getOrNull(offset + index)?.toLongOrNull() ?: 0L
        val fraction = groups.getOrNull(offset + 3).orEmpty()
        val millis = if (fraction.isEmpty()) {
            0L
        } else {
            fraction.padEnd(3, '0').take(3).toLongOrNull() ?: 0L
        }
        return part(0) * 3_600_000L + part(1) * 60_000L + part(2) * 1_000L + millis
    }
}

suspend fun loadSidecarLyrics(track: AudioTrack): List<LyricLine> =
    withContext(Dispatchers.IO) {
        runCatching {
            val basePath = track.path.ifBlank { Uri.parse(track.uriString).path.orEmpty() }
            if (basePath.isBlank()) return@runCatching emptyList()
            val dotIndex = basePath.lastIndexOf('.')
            val slashIndex = basePath.lastIndexOf('/')
            val baseWithoutExtension = if (dotIndex > slashIndex) {
                basePath.substring(0, dotIndex)
            } else {
                basePath
            }
            for (extension in listOf("lrc", "srt")) {
                val file = File("$baseWithoutExtension.$extension")
                if (file.isFile) {
                    val parsed = LyricsParser.parse(file.readText(Charsets.UTF_8))
                    if (parsed.isNotEmpty()) return@runCatching parsed
                }
            }
            emptyList()
        }.getOrDefault(emptyList())
    }

fun List<LyricLine>.indexAt(positionMs: Long): Int {
    if (isEmpty()) return -1
    var low = 0
    var high = lastIndex
    var result = -1
    while (low <= high) {
        val mid = (low + high) / 2
        if (this[mid].startMs <= positionMs) {
            result = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return result
}
