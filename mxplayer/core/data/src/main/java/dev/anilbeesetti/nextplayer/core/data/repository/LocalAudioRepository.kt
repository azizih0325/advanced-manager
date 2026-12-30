package dev.anilbeesetti.nextplayer.core.data.repository

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import androidx.core.net.toUri
import dev.anilbeesetti.nextplayer.core.data.mappers.toAudioTrack
import dev.anilbeesetti.nextplayer.core.media.services.AudioService
import dev.anilbeesetti.nextplayer.core.model.AudioTrack
import dev.anilbeesetti.nextplayer.core.model.AudioTrackDetails
import io.github.anilbeesetti.nextlib.mediainfo.MediaInfoBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Factory

@Factory
class LocalAudioRepository(private val audioService: AudioService, private val context: Context) :
    AudioRepository {

    override fun observeAudioTracks(): Flow<List<AudioTrack>> =
        audioService.observeAudioTracks().map { tracks ->
            tracks.map { it.toAudioTrack() }
        }

    override suspend fun fetchAudioTracks(): List<AudioTrack> =
        audioService.fetchAudioTracks().map { it.toAudioTrack() }

    override suspend fun getAudioTrackByUri(uri: String): AudioTrack? =
        audioService.findAudioTrack(uri = uri.toUri())?.toAudioTrack()

    override suspend fun getAudioTrackDetails(track: AudioTrack): AudioTrackDetails =
        withContext(Dispatchers.IO) {
            val mediaInfo = runCatching {
                MediaInfoBuilder().from(
                    context = context,
                    uri = track.uriString.toUri(),
                ).build()
            }.getOrNull()
            try {
                val primaryStream = mediaInfo?.audioStreams?.firstOrNull()
                AudioTrackDetails(
                    track = track,
                    format = mediaInfo?.format,
                    codecName = primaryStream?.codecName,
                    bitrate = primaryStream?.bitRate ?: 0L,
                    sampleRate = primaryStream?.sampleRate ?: 0,
                    channels = primaryStream?.channels ?: 0,
                    channelLayout = primaryStream?.channelLayout,
                    genre = queryGenre(track = track),
                )
            } finally {
                mediaInfo?.release()
            }
        }

    override suspend fun updateAudioTrackMetadata(
        track: AudioTrack,
        title: String,
        artist: String,
        album: String,
        composer: String,
        year: Int,
        trackNumber: Int,
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            if (track.id <= 0L) return@runCatching false
            val uri = ContentUris.withAppendedId(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                track.id,
            )
            val encodedTrack = if (track.discNumber > 0) {
                track.discNumber * 1000 + trackNumber
            } else {
                trackNumber
            }
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.TITLE, title)
                put(MediaStore.Audio.Media.ARTIST, artist)
                put(MediaStore.Audio.Media.ALBUM, album)
                put("composer", composer)
                put("year", year)
                put("track", encodedTrack)
            }
            context.contentResolver.update(uri, values, null, null) > 0
        }.getOrDefault(false)
    }

    private fun queryGenre(track: AudioTrack): String? = runCatching {
        if (track.id <= 0L) return@runCatching null
        @Suppress("DEPRECATION")
        val genreUri = MediaStore.Audio.Genres.getContentUriForAudioId(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            track.id,
        )
        context.contentResolver.query(
            genreUri,
            arrayOf(MediaStore.Audio.Genres.NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
}
