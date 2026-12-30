package dev.anilbeesetti.nextplayer.settings.screens.player

import androidx.compose.runtime.Stable
import androidx.lifecycle.viewModelScope
import dev.anilbeesetti.nextplayer.core.common.extensions.round
import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import dev.anilbeesetti.nextplayer.core.model.ControlButtonsPosition
import dev.anilbeesetti.nextplayer.core.model.PlayerPreferences
import dev.anilbeesetti.nextplayer.core.model.Resume
import dev.anilbeesetti.nextplayer.core.model.ScreenOrientation
import dev.anilbeesetti.nextplayer.core.ui.base.MviViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.core.annotation.InjectedParam
import org.koin.core.annotation.KoinViewModel

@KoinViewModel
class PlayerPreferencesViewModel(
    private val preferencesRepository: PreferencesRepository,
    @InjectedParam internal var output: Output,
) : MviViewModel<PlayerPreferencesUiState, PlayerPreferencesUiEvent>() {

    data class Output(val navigateUp: () -> Unit)

    private val stateInternal = MutableStateFlow(
        value = PlayerPreferencesUiState(
            preferences = preferencesRepository.playerPreferences.value,
        ),
    )
    override val state: StateFlow<PlayerPreferencesUiState> = stateInternal.asStateFlow()

    init {
        viewModelScope.launch {
            preferencesRepository.playerPreferences.collect { preferences ->
                stateInternal.update { it.copy(preferences = preferences) }
            }
        }
    }

    override fun onAction(action: PlayerPreferencesUiEvent) {
        when (action) {
            is PlayerPreferencesUiEvent.NavigateUp -> output.navigateUp()

            is PlayerPreferencesUiEvent.ShowDialog -> showDialog(action.value)

            is PlayerPreferencesUiEvent.UpdatePlaybackResume -> updatePlaybackResume(action.resume)

            is PlayerPreferencesUiEvent.ToggleAutoplay -> toggleAutoplay()

            is PlayerPreferencesUiEvent.ToggleTunneledPlayback -> toggleTunneledPlayback()

            is PlayerPreferencesUiEvent.ToggleAutoPip -> toggleAutoPip()

            is PlayerPreferencesUiEvent.ToggleAutoBackgroundPlay -> toggleAutoBackgroundPlay()
            is PlayerPreferencesUiEvent.ToggleVibrateOnTrackChange ->
                toggleVibrateOnTrackChange()

            is PlayerPreferencesUiEvent.ToggleShakeToSkip -> toggleShakeToSkip()

            is PlayerPreferencesUiEvent.UpdateShakeToSkipCooldown ->
                updateShakeToSkipCooldown(seconds = action.value)

            is PlayerPreferencesUiEvent.ToggleReplayGain -> toggleReplayGain()
            is PlayerPreferencesUiEvent.ToggleOnlineLyrics -> toggleOnlineLyrics()
            is PlayerPreferencesUiEvent.ToggleLoudnessScan -> toggleLoudnessScan()
            is PlayerPreferencesUiEvent.ToggleScrobble -> toggleScrobble()
            is PlayerPreferencesUiEvent.UpdateListenBrainzToken ->
                updateListenBrainzToken(token = action.token)
            is PlayerPreferencesUiEvent.UpdateOpensubtitlesApiKey ->
                updateOpensubtitlesApiKey(token = action.token)

            is PlayerPreferencesUiEvent.UpdateCrossfadeSeconds ->
                updateCrossfadeSeconds(seconds = action.value)

            is PlayerPreferencesUiEvent.ToggleRememberBrightnessLevel ->
                toggleRememberBrightnessLevel()

            is PlayerPreferencesUiEvent.ToggleRememberSelections -> toggleRememberSelections()

            is PlayerPreferencesUiEvent.UpdatePreferredPlayerOrientation ->
                updatePreferredPlayerOrientation(
                    action.value,
                )

            is PlayerPreferencesUiEvent.UpdatePreferredControlButtonsPosition ->
                updatePreferredControlButtonsPosition(
                    action.value,
                )

            is PlayerPreferencesUiEvent.UpdateDefaultPlaybackSpeed -> updateDefaultPlaybackSpeed(
                action.value,
            )

            is PlayerPreferencesUiEvent.UpdateControlAutoHideTimeout ->
                updateControlAutoHideTimeout(
                    action.value,
                )

            is PlayerPreferencesUiEvent.ToggleUseMaterialYouControls ->
                toggleUseMaterialYouControls()
        }
    }

    private fun showDialog(value: PlayerPreferenceDialog?) {
        stateInternal.update { it.copy(showDialog = value) }
    }

    private fun updatePlaybackResume(resume: Resume) {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(
                    resume = resume,
                )
            }
        }
    }

    private fun toggleAutoplay() {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences { it.copy(autoplay = !it.autoplay) }
        }
    }

    private fun toggleAutoPip() {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences { it.copy(autoPip = !it.autoPip) }
        }
    }

    private fun toggleTunneledPlayback() {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(enableTunneledPlayback = !it.enableTunneledPlayback)
            }
        }
    }

    private fun toggleAutoBackgroundPlay() {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(autoBackgroundPlay = !it.autoBackgroundPlay)
            }
        }
    }

    private fun toggleVibrateOnTrackChange() {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(vibrateOnTrackChange = !it.vibrateOnTrackChange)
            }
        }
    }

    private fun toggleShakeToSkip() {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(shakeToSkipEnabled = !it.shakeToSkipEnabled)
            }
        }
    }

    private fun updateShakeToSkipCooldown(seconds: Int) {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(shakeToSkipCooldownSeconds = seconds.coerceIn(1, 5))
            }
        }
    }

    private fun toggleReplayGain() {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(replayGainEnabled = !it.replayGainEnabled)
            }
        }
    }

    private fun toggleOnlineLyrics() {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(onlineLyricsEnabled = !it.onlineLyricsEnabled)
            }
        }
    }

    private fun toggleLoudnessScan() {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(loudnessScanEnabled = !it.loudnessScanEnabled)
            }
        }
    }

    private fun toggleScrobble() {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(scrobbleEnabled = !it.scrobbleEnabled)
            }
        }
    }

    private fun updateListenBrainzToken(token: String) {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(listenBrainzToken = token)
            }
        }
    }

    private fun updateOpensubtitlesApiKey(token: String) {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(opensubtitlesApiKey = token)
            }
        }
    }

    private fun updateCrossfadeSeconds(seconds: Int) {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(crossfadeSeconds = seconds.coerceIn(0, 12))
            }
        }
    }

    private fun toggleRememberBrightnessLevel() {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(rememberPlayerBrightness = !it.rememberPlayerBrightness)
            }
        }
    }

    private fun toggleRememberSelections() {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(rememberSelections = !it.rememberSelections)
            }
        }
    }

    private fun updatePreferredPlayerOrientation(value: ScreenOrientation) {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(playerScreenOrientation = value)
            }
        }
    }

    private fun updatePreferredControlButtonsPosition(value: ControlButtonsPosition) {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(controlButtonsPosition = value)
            }
        }
    }

    private fun updateDefaultPlaybackSpeed(value: Float) {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(defaultPlaybackSpeed = value.round(decimalPlaces = 1))
            }
        }
    }

    private fun updateControlAutoHideTimeout(value: Int) {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(controllerAutoHideTimeout = value)
            }
        }
    }

    private fun toggleUseMaterialYouControls() {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(useMaterialYouControls = !it.useMaterialYouControls)
            }
        }
    }
}

@Stable
data class PlayerPreferencesUiState(
    val showDialog: PlayerPreferenceDialog? = null,
    val preferences: PlayerPreferences = PlayerPreferences(),
)

sealed interface PlayerPreferenceDialog {
    data object ResumeDialog : PlayerPreferenceDialog
    data object PlayerScreenOrientationDialog : PlayerPreferenceDialog
    data object ControlButtonsDialog : PlayerPreferenceDialog
    data object ListenBrainzTokenDialog : PlayerPreferenceDialog
    data object OpenSubtitlesKeyDialog : PlayerPreferenceDialog
}

sealed interface PlayerPreferencesUiEvent {
    data object NavigateUp : PlayerPreferencesUiEvent

    data class ShowDialog(val value: PlayerPreferenceDialog?) : PlayerPreferencesUiEvent
    data class UpdatePlaybackResume(val resume: Resume) : PlayerPreferencesUiEvent
    data object ToggleAutoplay : PlayerPreferencesUiEvent
    data object ToggleTunneledPlayback : PlayerPreferencesUiEvent
    data object ToggleAutoPip : PlayerPreferencesUiEvent
    data object ToggleAutoBackgroundPlay : PlayerPreferencesUiEvent
    data object ToggleVibrateOnTrackChange : PlayerPreferencesUiEvent
    data object ToggleShakeToSkip : PlayerPreferencesUiEvent
    data class UpdateShakeToSkipCooldown(val value: Int) : PlayerPreferencesUiEvent
    data object ToggleReplayGain : PlayerPreferencesUiEvent
    data object ToggleOnlineLyrics : PlayerPreferencesUiEvent
    data object ToggleLoudnessScan : PlayerPreferencesUiEvent
    data object ToggleScrobble : PlayerPreferencesUiEvent
    data class UpdateListenBrainzToken(val token: String) : PlayerPreferencesUiEvent
    data class UpdateOpensubtitlesApiKey(val token: String) : PlayerPreferencesUiEvent
    data class UpdateCrossfadeSeconds(val value: Int) : PlayerPreferencesUiEvent
    data object ToggleRememberBrightnessLevel : PlayerPreferencesUiEvent
    data object ToggleRememberSelections : PlayerPreferencesUiEvent
    data class UpdatePreferredPlayerOrientation(val value: ScreenOrientation) :
        PlayerPreferencesUiEvent
    data class UpdatePreferredControlButtonsPosition(val value: ControlButtonsPosition) :
        PlayerPreferencesUiEvent
    data class UpdateDefaultPlaybackSpeed(val value: Float) : PlayerPreferencesUiEvent
    data class UpdateControlAutoHideTimeout(val value: Int) : PlayerPreferencesUiEvent
    data object ToggleUseMaterialYouControls : PlayerPreferencesUiEvent
}
