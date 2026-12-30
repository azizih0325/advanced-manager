package dev.anilbeesetti.nextplayer

import androidx.core.net.toUri
import androidx.lifecycle.viewModelScope
import dev.anilbeesetti.nextplayer.core.common.Utils
import dev.anilbeesetti.nextplayer.core.data.repository.AudioPlaylistRepository
import dev.anilbeesetti.nextplayer.core.data.repository.AudioRepository
import dev.anilbeesetti.nextplayer.core.data.repository.MusicPlaybackManager
import dev.anilbeesetti.nextplayer.core.data.repository.MusicPlaybackState
import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import dev.anilbeesetti.nextplayer.core.data.repository.VaultRepository
import dev.anilbeesetti.nextplayer.core.media.services.MediaOperationsService
import dev.anilbeesetti.nextplayer.core.model.ApplicationPreferences
import dev.anilbeesetti.nextplayer.core.model.AudioFxState
import dev.anilbeesetti.nextplayer.core.model.AudioPlaylistSummary
import dev.anilbeesetti.nextplayer.core.model.AudioTrack
import dev.anilbeesetti.nextplayer.core.model.MediaViewMode
import dev.anilbeesetti.nextplayer.core.model.SleepTimerMode
import dev.anilbeesetti.nextplayer.core.model.Video
import dev.anilbeesetti.nextplayer.core.ui.base.MviViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class MainViewModel(
    private val preferencesRepository: PreferencesRepository,
    private val musicPlaybackManager: MusicPlaybackManager,
    private val audioPlaylistRepository: AudioPlaylistRepository,
    private val audioRepository: AudioRepository,
    private val vaultRepository: VaultRepository,
    private val mediaOperationsService: MediaOperationsService,
) : MviViewModel<MainActivityUiState, Nothing>() {

    private val stateInternal =
        MutableStateFlow<MainActivityUiState>(value = MainActivityUiState.Loading)
    override val state: StateFlow<MainActivityUiState> = stateInternal.asStateFlow()

    val musicPlaybackState: StateFlow<MusicPlaybackState> = musicPlaybackManager.state

    val favoriteAudioUris: StateFlow<Set<String>> = audioPlaylistRepository.observeFavoriteUris()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptySet(),
        )

    init {
        viewModelScope.launch {
            var appliedLaunchDefault = false
            preferencesRepository.applicationPreferences.collect { preferences ->
                if (!appliedLaunchDefault) {
                    appliedLaunchDefault = true
                    if (preferences.makeVideosDefaultOnLaunch &&
                        preferences.mediaViewMode != MediaViewMode.VIDEOS
                    ) {
                        preferencesRepository.updateApplicationPreferences {
                            it.copy(mediaViewMode = MediaViewMode.VIDEOS)
                        }
                    }
                }
                stateInternal.update { MainActivityUiState.Success(preferences = preferences) }
            }
        }
    }

    fun toggleMusicPlayPause() = musicPlaybackManager.togglePlayPause()

    fun skipToNextMusic() = musicPlaybackManager.skipToNext()

    fun skipToPreviousMusic() = musicPlaybackManager.skipToPrevious()

    fun seekMusicTo(positionMs: Long) = musicPlaybackManager.seekTo(positionMs)

    fun toggleMusicShuffle() = musicPlaybackManager.toggleShuffle()

    fun cycleMusicRepeatMode() = musicPlaybackManager.cycleRepeatMode()

    fun setMusicSleepTimer(mode: SleepTimerMode) = musicPlaybackManager.setSleepTimer(mode)

    fun jumpToMusicQueueIndex(index: Int) = musicPlaybackManager.jumpToQueueIndex(index)

    fun removeFromMusicQueue(index: Int) = musicPlaybackManager.removeFromQueue(index)

    fun moveMusicQueueItem(fromIndex: Int, toIndex: Int) = musicPlaybackManager.moveQueueItem(
        fromIndex = fromIndex,
        toIndex = toIndex,
    )

    fun toggleMusicFavorite(uri: String) {
        viewModelScope.launch {
            audioPlaylistRepository.toggleFavorite(uri = uri)
        }
    }

    fun stopMusic() = musicPlaybackManager.stop()

    val musicPlaylists: StateFlow<List<AudioPlaylistSummary>> =
        audioPlaylistRepository.observePlaylists()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = emptyList(),
            )

    val musicAudioFxState: StateFlow<AudioFxState> = musicPlaybackManager.audioFxState

    fun updateMusicAudioFx(audioFxState: AudioFxState) {
        musicPlaybackManager.updateAudioFx(audioFxState)
    }

    fun setMusicVolumeBoost(enabled: Boolean) {
        musicPlaybackManager.setVolumeBoostEnabled(enabled)
    }

    fun playMusicTracks(tracks: List<AudioTrack>) {
        musicPlaybackManager.playTracks(tracks = tracks)
    }

    fun addMusicTrackToPlaylist(playlistId: Long, uri: String) {
        viewModelScope.launch {
            audioPlaylistRepository.addTracksToPlaylist(
                playlistId = playlistId,
                uris = listOf(uri),
            )
        }
    }

    fun createMusicPlaylist(name: String, uri: String) {
        viewModelScope.launch {
            runCatching {
                audioPlaylistRepository.createPlaylist(
                    name = name,
                    uris = listOf(uri),
                )
            }
        }
    }

    fun deleteMusicTrack(track: AudioTrack) {
        musicPlaybackManager.stop()
        viewModelScope.launch {
            mediaOperationsService.deleteMedia(
                uris = listOf(track.uriString.toUri()),
                permanently = false,
            )
        }
    }

    fun hideMusicTrack(track: AudioTrack) {
        musicPlaybackManager.stop()
        viewModelScope.launch {
            runCatching {
                vaultRepository.hideVideos(listOf(track.toVaultVideo()))
            }
        }
    }

    suspend fun musicCollectionTracks(track: AudioTrack, byAlbum: Boolean): List<AudioTrack> {
        val allTracks = audioRepository.fetchAudioTracks()
        return if (byAlbum) {
            allTracks.filter { track.album.isNotBlank() && it.album == track.album }
        } else {
            allTracks.filter { track.artist.isNotBlank() && it.artist == track.artist }
        }
    }

    private fun AudioTrack.toVaultVideo(): Video = Video(
        id = id,
        path = path,
        parentPath = parentPath,
        duration = duration,
        uriString = uriString,
        nameWithExtension = displayName,
        width = 0,
        height = 0,
        size = size,
        dateModified = dateModified,
        dateAdded = dateAdded,
        formattedDuration = Utils.formatDurationMillis(millis = duration),
        formattedFileSize = Utils.formatFileSize(size = size),
    )

    // Application preferences are observed only; this view model has no input actions.
    override fun onAction(action: Nothing) = Unit
}

sealed interface MainActivityUiState {
    object Loading : MainActivityUiState
    data class Success(val preferences: ApplicationPreferences) : MainActivityUiState
}
