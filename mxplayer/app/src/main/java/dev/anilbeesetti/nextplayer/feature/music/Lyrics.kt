package dev.anilbeesetti.nextplayer.feature.music

import android.content.Context
import android.net.Uri
import dev.anilbeesetti.nextplayer.core.model.AudioTrack
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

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


private val lyricsMemoryCache = mutableMapOf<String, List<LyricLine>>()

private fun sidecarBasePath(track: AudioTrack): String {
    val basePath = track.path.ifBlank { Uri.parse(track.uriString).path.orEmpty() }
    if (basePath.isBlank()) return ""
    val dotIndex = basePath.lastIndexOf('.')
    val slashIndex = basePath.lastIndexOf('/')
    return if (dotIndex > slashIndex) basePath.substring(0, dotIndex) else basePath
}

private fun lyricsFromText(text: String, durationMs: Long): List<LyricLine> {
    if (text.contains('[')) {
        val parsed = LyricsParser.parse(text)
        if (parsed.isNotEmpty()) return parsed
    }
    val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
    if (lines.isEmpty()) return emptyList()
    val stepMs = if (durationMs > 0) {
        (durationMs / lines.size).coerceAtLeast(1_000L)
    } else {
        4_000L
    }
    return lines.mapIndexed { index, line ->
        LyricLine(startMs = index * stepMs, text = line)
    }
}

private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, fromIndex: Int): Int {
    if (needle.isEmpty() || haystack.size < needle.size) return -1
    outer@ for (i in fromIndex.coerceAtLeast(0)..haystack.size - needle.size) {
        for (j in needle.indices) {
            if (haystack[i + j] != needle[j]) continue@outer
        }
        return i
    }
    return -1
}

private fun decodeUsltPayload(payload: ByteArray): String? {
    if (payload.size < 5) return null
    val encoding = payload[0].toInt() and 0xFF
    var cursor = 4 // skip encoding byte + 3 language bytes
    if (encoding == 1 || encoding == 2) {
        while (cursor + 1 < payload.size && !(payload[cursor] == 0.toByte() && payload[cursor + 1] == 0.toByte())) {
            cursor++
        }
        cursor += 2
    } else {
        while (cursor < payload.size && payload[cursor] != 0.toByte()) {
            cursor++
        }
        cursor += 1
    }
    if (cursor >= payload.size) return null
    val body = payload.copyOfRange(cursor, payload.size)
    val text = when (encoding) {
        0 -> body.toString(Charsets.ISO_8859_1)
        1 -> body.toString(Charsets.UTF_16)
        2 -> body.toString(Charsets.UTF_16BE)
        else -> body.toString(Charsets.UTF_8)
    }
    return text.trimEnd('\u0000').trim().ifBlank { null }
}

private fun extractUsltLyrics(bytes: ByteArray, durationMs: Long): List<LyricLine> {
    val marker = "USLT".toByteArray(Charsets.US_ASCII)
    var index = indexOfBytes(bytes, marker, 0)
    while (index >= 0 && index + 10 <= bytes.size) {
        val size = ((bytes[index + 4].toInt() and 0x7F) shl 21) or
            ((bytes[index + 5].toInt() and 0x7F) shl 14) or
            ((bytes[index + 6].toInt() and 0x7F) shl 7) or
            (bytes[index + 7].toInt() and 0x7F)
        val payloadStart = index + 10
        val payloadEnd = minOf(bytes.size, payloadStart + size)
        if (size > 0 && payloadEnd > payloadStart) {
            val text = decodeUsltPayload(bytes.copyOfRange(payloadStart, payloadEnd))
            if (!text.isNullOrBlank()) {
                val lines = lyricsFromText(text, durationMs)
                if (lines.isNotEmpty()) return lines
            }
        }
        index = indexOfBytes(bytes, marker, index + 4)
    }
    return emptyList()
}

private fun extractVorbisLyrics(bytes: ByteArray, durationMs: Long): List<LyricLine> {
    val headSize = minOf(bytes.size, 2 * 1024 * 1024)
    val head = bytes.copyOf(headSize).toString(Charsets.ISO_8859_1)
    val marker = "LYRICS="
    val startIndex = head.indexOf(marker, ignoreCase = true)
    if (startIndex < 0) return emptyList()
    var endIndex = head.indexOf('\u0000', startIndex + marker.length)
    if (endIndex < 0) endIndex = head.length
    val text = head.substring(startIndex + marker.length, endIndex).trim()
    if (text.isBlank()) return emptyList()
    val controlChars = text.count { it.code < 9 }
    if (controlChars > text.length / 20) return emptyList()
    return lyricsFromText(text, durationMs)
}

private fun extractEmbeddedLyrics(context: Context, track: AudioTrack): List<LyricLine> =
    runCatching {
        val uri = runCatching { Uri.parse(track.uriString) }.getOrNull() ?: return emptyList()
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArrayOutputStream()
            val chunk = ByteArray(64 * 1024)
            var total = 0
            while (total < 4 * 1024 * 1024) {
                val read = input.read(chunk)
                if (read <= 0) break
                buffer.write(chunk, 0, read)
                total += read
            }
            buffer.toByteArray()
        } ?: return emptyList()
        extractUsltLyrics(bytes, track.duration).ifEmpty {
            extractVorbisLyrics(bytes, track.duration)
        }
    }.getOrDefault(emptyList())

private data class OnlineLyricsResult(
    val lines: List<LyricLine>,
    val rawSyncedText: String?,
)

private fun fetchOnlineLyrics(track: AudioTrack): OnlineLyricsResult {
    val empty = OnlineLyricsResult(emptyList(), null)
    if (track.title.isBlank() || track.artist.isBlank()) return empty
    val durationSeconds = (track.duration / 1_000L).toInt()
    val query = StringBuilder()
        .append("track_name=").append(URLEncoder.encode(track.title, "UTF-8"))
        .append("&artist_name=").append(URLEncoder.encode(track.artist, "UTF-8"))
        .append("&album_name=").append(URLEncoder.encode(track.album, "UTF-8"))
        .apply { if (durationSeconds > 0) append("&duration=").append(durationSeconds) }
        .toString()
    val connection = runCatching {
        (URL("https://lrclib.net/api/get?$query").openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("User-Agent", "WizeFiles/1.0")
        }
    }.getOrNull() ?: return empty
    try {
        if (connection.responseCode != 200) return empty
        val body = connection.inputStream.bufferedReader().use { it.readText() }
        val json = JSONObject(body)
        val synced = json.optString("syncedLyrics", "")
        if (synced.isNotBlank()) {
            val parsed = LyricsParser.parse(synced)
            if (parsed.isNotEmpty()) return OnlineLyricsResult(parsed, synced)
        }
        val plain = json.optString("plainLyrics", "")
        if (plain.isNotBlank()) {
            val lines = lyricsFromText(plain, track.duration)
            if (lines.isNotEmpty()) return OnlineLyricsResult(lines, null)
        }
    } catch (e: Exception) {
        return empty
    } finally {
        connection.disconnect()
    }
    return empty
}

private fun writeLyricsSidecar(track: AudioTrack, lrcText: String) {
    runCatching {
        val basePath = sidecarBasePath(track)
        if (basePath.isNotBlank()) {
            File("$basePath.lrc").writeText(lrcText, Charsets.UTF_8)
        }
    }
}

/**
 * Loads lyrics for a track: in-memory cache, sidecar `.lrc`/`.srt`,
 * embedded ID3 USLT / Vorbis LYRICS tags, then (optionally) LRCLIB online.
 * Successful online synced lyrics are cached as a `.lrc` sidecar.
 */
suspend fun loadLyrics(
    context: Context,
    track: AudioTrack,
    onlineEnabled: Boolean,
): List<LyricLine> = withContext(Dispatchers.IO) {
    synchronized(lyricsMemoryCache) { lyricsMemoryCache[track.uriString] }
        ?.let { return@withContext it }
    val fromSidecar = loadSidecarLyrics(track)
    if (fromSidecar.isNotEmpty()) {
        synchronized(lyricsMemoryCache) { lyricsMemoryCache[track.uriString] = fromSidecar }
        return@withContext fromSidecar
    }
    val fromEmbedded = extractEmbeddedLyrics(context, track)
    if (fromEmbedded.isNotEmpty()) {
        synchronized(lyricsMemoryCache) { lyricsMemoryCache[track.uriString] = fromEmbedded }
        return@withContext fromEmbedded
    }
    if (onlineEnabled) {
        val online = fetchOnlineLyrics(track)
        if (online.lines.isNotEmpty()) {
            synchronized(lyricsMemoryCache) { lyricsMemoryCache[track.uriString] = online.lines }
            online.rawSyncedText?.let { raw -> writeLyricsSidecar(track, raw) }
            return@withContext online.lines
        }
    }
    emptyList()
}
