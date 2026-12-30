package dev.anilbeesetti.nextplayer.feature.player.service

import android.content.Context
import android.net.Uri
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class OnlineSubtitle(
    val fileId: Long,
    val language: String,
    val release: String,
    val downloads: Int,
)

/**
 * Minimal OpenSubtitles REST v1 client used to search and download
 * subtitles online. Requires a user-provided API key.
 */
object OnlineSubtitlesApi {

    suspend fun search(apiKey: String, query: String): List<OnlineSubtitle> =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank() || query.isBlank()) return@withContext emptyList()
            runCatching {
                val encodedQuery = URLEncoder.encode(query, "UTF-8")
                val connection = (
                    URL(
                        "https://api.opensubtitles.org/api/v1/subtitles" +
                            "?query=$encodedQuery&languages=fa,en",
                    ).openConnection() as HttpURLConnection
                    ).apply {
                    setRequestProperty("Api-Key", apiKey)
                    setRequestProperty("User-Agent", "WizeFiles/1.0")
                    connectTimeout = 10_000
                    readTimeout = 10_000
                }
                try {
                    if (connection.responseCode != 200) return@runCatching emptyList()
                    val body = connection.inputStream.bufferedReader().use { it.readText() }
                    val data = JSONObject(body).optJSONArray("data")
                        ?: return@runCatching emptyList()
                    val results = mutableListOf<OnlineSubtitle>()
                    for (index in 0 until data.length()) {
                        val attributes = data.optJSONObject(index)?.optJSONObject("attributes")
                            ?: continue
                        val files = attributes.optJSONArray("files") ?: continue
                        if (files.length() == 0) continue
                        val fileId = files.optJSONObject(0)?.optLong("file_id") ?: 0L
                        if (fileId == 0L) continue
                        results += OnlineSubtitle(
                            fileId = fileId,
                            language = attributes.optString("language"),
                            release = attributes.optString("release").ifBlank {
                                attributes.optString("file_name")
                            },
                            downloads = attributes.optInt("download_count"),
                        )
                    }
                    results
                } finally {
                    connection.disconnect()
                }
            }.getOrDefault(emptyList())
        }

    suspend fun download(
        context: Context,
        apiKey: String,
        fileId: Long,
        displayName: String,
    ): Uri? = withContext(Dispatchers.IO) {
        runCatching {
            if (apiKey.isBlank()) return@runCatching null
            val requestBody = JSONObject().put("file_id", fileId).toString()
            val connection = (
                URL("https://api.opensubtitles.org/api/v1/download")
                    .openConnection() as HttpURLConnection
                ).apply {
                requestMethod = "POST"
                setRequestProperty("Api-Key", apiKey)
                setRequestProperty("Content-Type", "application/json")
                doOutput = true
                connectTimeout = 10_000
                readTimeout = 15_000
            }
            val link = try {
                connection.outputStream.use { output ->
                    output.write(requestBody.toByteArray(Charsets.UTF_8))
                }
                if (connection.responseCode != 200) return@runCatching null
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                JSONObject(body).optString("link").takeIf { it.isNotBlank() }
            } finally {
                connection.disconnect()
            }
            val subtitleUrl = link ?: return@runCatching null
            val downloadConnection = (
                URL(subtitleUrl).openConnection() as HttpURLConnection
                ).apply {
                connectTimeout = 10_000
                readTimeout = 20_000
            }
            try {
                if (downloadConnection.responseCode != 200) return@runCatching null
                val extension = displayName.substringAfterLast('.', "srt").lowercase()
                    .takeIf { it in listOf("srt", "vtt", "ass", "ssa", "sub") } ?: "srt"
                val directory = File(context.cacheDir, "online_subtitles").apply { mkdirs() }
                val file = File(directory, "subtitle_$fileId.$extension")
                downloadConnection.inputStream.use { input ->
                    file.outputStream().use { output -> input.copyTo(output) }
                }
                Uri.fromFile(file)
            } finally {
                downloadConnection.disconnect()
            }
        }.getOrNull()
    }
}
