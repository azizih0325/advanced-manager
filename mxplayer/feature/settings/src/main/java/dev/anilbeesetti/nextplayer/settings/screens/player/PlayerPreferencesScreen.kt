package dev.anilbeesetti.nextplayer.settings.screens.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.anilbeesetti.nextplayer.core.common.extensions.isPipFeatureSupported
import dev.anilbeesetti.nextplayer.core.model.ControlButtonsPosition
import dev.anilbeesetti.nextplayer.core.model.PlayerPreferences
import dev.anilbeesetti.nextplayer.core.model.Resume
import dev.anilbeesetti.nextplayer.core.model.ScreenOrientation
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.components.ClickablePreferenceItem
import dev.anilbeesetti.nextplayer.core.ui.components.ListSectionTitle
import dev.anilbeesetti.nextplayer.core.ui.components.NextTopAppBar
import dev.anilbeesetti.nextplayer.core.ui.components.PreferenceSlider
import dev.anilbeesetti.nextplayer.core.ui.components.PreferenceSwitch
import dev.anilbeesetti.nextplayer.core.ui.components.RadioTextButton
import dev.anilbeesetti.nextplayer.core.ui.components.rememberTvListFocusRequester
import dev.anilbeesetti.nextplayer.core.ui.components.tvFocusDown
import dev.anilbeesetti.nextplayer.core.ui.components.tvListFocus
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.core.ui.preview.DayNightPreview
import dev.anilbeesetti.nextplayer.core.ui.theme.NextPlayerTheme
import dev.anilbeesetti.nextplayer.settings.composables.OptionsDialog
import dev.anilbeesetti.nextplayer.settings.extensions.name
import dev.anilbeesetti.nextplayer.settings.screens.player.PlayerPreferencesUiEvent.UpdatePreferredControlButtonsPosition

@Composable
fun PlayerPreferencesScreen(viewModel: PlayerPreferencesViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    PlayerPreferencesScreenContent(
        state = state,
        onAction = viewModel::onAction,
    )
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
private fun PlayerPreferencesScreenContent(
    state: PlayerPreferencesUiState,
    onAction: (PlayerPreferencesUiEvent) -> Unit,
) {
    val listFocusRequester = rememberTvListFocusRequester()
    Scaffold(
        topBar = {
            NextTopAppBar(
                title = stringResource(id = R.string.player_name),
                navigationIcon = {
                    FilledTonalIconButton(
                        onClick = {
                            onAction(PlayerPreferencesUiEvent.NavigateUp)
                        },
                        modifier = Modifier.tvFocusDown(target = listFocusRequester),
                    ) {
                        Icon(
                            imageVector = NextIcons.ArrowBack,
                            contentDescription = stringResource(id = R.string.navigate_up),
                        )
                    }
                },
            )
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(state = rememberScrollState())
                .tvListFocus(focusRequester = listFocusRequester)
                .padding(paddingValues = innerPadding)
                .padding(horizontal = 16.dp),
        ) {
            ListSectionTitle(text = stringResource(id = R.string.interface_name))
            Column(
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                PreferenceSwitch(
                    title = stringResource(id = R.string.material_you_controls),
                    description = stringResource(id = R.string.material_you_controls_description),
                    icon = NextIcons.Appearance,
                    isChecked = state.preferences.useMaterialYouControls,
                    onClick = { onAction(PlayerPreferencesUiEvent.ToggleUseMaterialYouControls) },
                    isFirstItem = true,
                )
                PreferenceSlider(
                    title = stringResource(R.string.controller_timeout),
                    description = if (state.preferences.controllerAutoHideTimeout == 0) {
                        stringResource(R.string.off)
                    } else {
                        stringResource(
                            R.string.seconds,
                            state.preferences.controllerAutoHideTimeout,
                        )
                    },
                    icon = NextIcons.Timer,
                    value = state.preferences.controllerAutoHideTimeout.toFloat(),
                    valueRange = 0.0f..600.0f,
                    onValueChange = {
                        onAction(PlayerPreferencesUiEvent.UpdateControlAutoHideTimeout(it.toInt()))
                    },
                    onReset = {
                        onAction(
                            PlayerPreferencesUiEvent.UpdateControlAutoHideTimeout(
                                PlayerPreferences.DEFAULT_CONTROLLER_AUTO_HIDE_TIMEOUT,
                            ),
                        )
                    },
                    isLastItem = true,
                    trailingContent = {
                        FilledIconButton(onClick = {
                            onAction(
                                PlayerPreferencesUiEvent.UpdateControlAutoHideTimeout(
                                    PlayerPreferences.DEFAULT_CONTROLLER_AUTO_HIDE_TIMEOUT,
                                ),
                            )
                        }) {
                            Icon(
                                imageVector = NextIcons.History,
                                contentDescription = stringResource(
                                    id = R.string.reset_controller_timeout,
                                ),
                            )
                        }
                    },
                )
            }

            ListSectionTitle(text = stringResource(id = R.string.playback))
            Column(
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                ClickablePreferenceItem(
                    title = stringResource(id = R.string.resume),
                    description = stringResource(id = R.string.resume_description),
                    icon = NextIcons.Resume,
                    onClick = {
                        onAction(
                            PlayerPreferencesUiEvent.ShowDialog(
                                value = PlayerPreferenceDialog.ResumeDialog,
                            ),
                        )
                    },
                    isFirstItem = true,
                )
                PreferenceSlider(
                    title = stringResource(id = R.string.default_playback_speed),
                    description = state.preferences.defaultPlaybackSpeed.toString(),
                    icon = NextIcons.Speed,
                    value = state.preferences.defaultPlaybackSpeed,
                    valueRange = 0.2f..4.0f,
                    onValueChange = {
                        onAction(PlayerPreferencesUiEvent.UpdateDefaultPlaybackSpeed(value = it))
                    },
                    onReset = {
                        onAction(PlayerPreferencesUiEvent.UpdateDefaultPlaybackSpeed(value = 1f))
                    },
                    trailingContent = {
                        FilledIconButton(onClick = {
                            onAction(
                                PlayerPreferencesUiEvent.UpdateDefaultPlaybackSpeed(value = 1f),
                            )
                        }) {
                            Icon(
                                imageVector = NextIcons.History,
                                contentDescription = stringResource(
                                    id = R.string.reset_default_playback_speed,
                                ),
                            )
                        }
                    },
                )
                PreferenceSwitch(
                    title = stringResource(id = R.string.autoplay_settings),
                    description = stringResource(
                        id = R.string.autoplay_settings_description,
                    ),
                    icon = NextIcons.Player,
                    isChecked = state.preferences.autoplay,
                    onClick = { onAction(PlayerPreferencesUiEvent.ToggleAutoplay) },
                )
                PreferenceSwitch(
                    title = stringResource(id = R.string.tunneled_playback),
                    description = stringResource(id = R.string.tunneled_playback_description),
                    icon = NextIcons.Decoder,
                    isChecked = state.preferences.enableTunneledPlayback,
                    onClick = { onAction(PlayerPreferencesUiEvent.ToggleTunneledPlayback) },
                )
                if (LocalContext.current.isPipFeatureSupported) {
                    PreferenceSwitch(
                        title = stringResource(id = R.string.pip_settings),
                        description = stringResource(
                            id = R.string.pip_settings_description,
                        ),
                        icon = NextIcons.Pip,
                        isChecked = state.preferences.autoPip,
                        onClick = { onAction(PlayerPreferencesUiEvent.ToggleAutoPip) },
                    )
                }
                PreferenceSwitch(
                    title = stringResource(id = R.string.background_play),
                    description = stringResource(
                        id = R.string.background_play_description,
                    ),
                    icon = NextIcons.Headset,
                    isChecked = state.preferences.autoBackgroundPlay,
                    onClick = { onAction(PlayerPreferencesUiEvent.ToggleAutoBackgroundPlay) },
                )
                PreferenceSwitch(
                    title = stringResource(id = R.string.vibrate_on_track_change),
                    description = stringResource(
                        id = R.string.vibrate_on_track_change_description,
                    ),
                    icon = NextIcons.Tap,
                    isChecked = state.preferences.vibrateOnTrackChange,
                    onClick = { onAction(PlayerPreferencesUiEvent.ToggleVibrateOnTrackChange) },
                )
                PreferenceSwitch(
                    title = stringResource(id = R.string.shake_to_skip),
                    description = stringResource(id = R.string.shake_to_skip_description),
                    icon = NextIcons.SkipNext,
                    isChecked = state.preferences.shakeToSkipEnabled,
                    onClick = { onAction(PlayerPreferencesUiEvent.ToggleShakeToSkip) },
                )
                if (state.preferences.shakeToSkipEnabled) {
                    PreferenceSlider(
                        title = stringResource(id = R.string.shake_to_skip_cooldown),
                        description = stringResource(
                            id = R.string.shake_to_skip_cooldown_description,
                            state.preferences.shakeToSkipCooldownSeconds,
                        ),
                        value = state.preferences.shakeToSkipCooldownSeconds.toFloat(),
                        valueRange = 1f..5f,
                        steps = 3,
                        onValueChange = { seconds ->
                            onAction(
                                PlayerPreferencesUiEvent.UpdateShakeToSkipCooldown(
                                    value = seconds.roundToInt(),
                                ),
                            )
                        },
                    )
                }
                PreferenceSwitch(
                    title = stringResource(id = R.string.replay_gain),
                    description = stringResource(id = R.string.replay_gain_description),
                    icon = NextIcons.VolumeUp,
                    isChecked = state.preferences.replayGainEnabled,
                    onClick = { onAction(PlayerPreferencesUiEvent.ToggleReplayGain) },
                )
                PreferenceSlider(
                    title = stringResource(id = R.string.crossfade),
                    description = stringResource(
                        id = R.string.crossfade_description,
                        state.preferences.crossfadeSeconds,
                    ),
                    value = state.preferences.crossfadeSeconds.toFloat(),
                    valueRange = 0f..12f,
                    steps = 11,
                    onValueChange = { seconds ->
                        onAction(
                            PlayerPreferencesUiEvent.UpdateCrossfadeSeconds(
                                value = seconds.roundToInt(),
                            ),
                        )
                    },
                )
                if (state.preferences.replayGainEnabled) {
                    PreferenceSwitch(
                        title = stringResource(id = R.string.loudness_scan),
                        description = stringResource(id = R.string.loudness_scan_description),
                        icon = NextIcons.VolumeUp,
                        isChecked = state.preferences.loudnessScanEnabled,
                        onClick = { onAction(PlayerPreferencesUiEvent.ToggleLoudnessScan) },
                    )
                }
                PreferenceSwitch(
                    title = stringResource(id = R.string.online_lyrics),
                    description = stringResource(id = R.string.online_lyrics_description),
                    icon = NextIcons.Caption,
                    isChecked = state.preferences.onlineLyricsEnabled,
                    onClick = { onAction(PlayerPreferencesUiEvent.ToggleOnlineLyrics) },
                )
                PreferenceSwitch(
                    title = stringResource(id = R.string.scrobble),
                    description = stringResource(id = R.string.scrobble_description),
                    icon = NextIcons.Cloud,
                    isChecked = state.preferences.scrobbleEnabled,
                    onClick = { onAction(PlayerPreferencesUiEvent.ToggleScrobble) },
                )
                if (state.preferences.scrobbleEnabled) {
                    ClickablePreferenceItem(
                        title = stringResource(id = R.string.listenbrainz_token),
                        description = state.preferences.listenBrainzToken.ifBlank {
                            stringResource(id = R.string.token_not_set)
                        },
                        icon = NextIcons.MusicNote,
                        onClick = {
                            onAction(
                                PlayerPreferencesUiEvent.ShowDialog(
                                    value = PlayerPreferenceDialog.ListenBrainzTokenDialog,
                                ),
                            )
                        },
                    )
                }
                ClickablePreferenceItem(
                    title = stringResource(id = R.string.opensubtitles_api_key),
                    description = state.preferences.opensubtitlesApiKey.ifBlank {
                        stringResource(id = R.string.token_not_set)
                    },
                    icon = NextIcons.Caption,
                    onClick = {
                        onAction(
                            PlayerPreferencesUiEvent.ShowDialog(
                                value = PlayerPreferenceDialog.OpenSubtitlesKeyDialog,
                            ),
                        )
                    },
                )
                PreferenceSwitch(
                    title = stringResource(id = R.string.remember_brightness_level),
                    description = stringResource(
                        id = R.string.remember_brightness_level_description,
                    ),
                    icon = NextIcons.Brightness,
                    isChecked = state.preferences.rememberPlayerBrightness,
                    onClick = { onAction(PlayerPreferencesUiEvent.ToggleRememberBrightnessLevel) },
                )
                PreferenceSwitch(
                    title = stringResource(id = R.string.remember_selections),
                    description = stringResource(id = R.string.remember_selections_description),
                    icon = NextIcons.Selection,
                    isChecked = state.preferences.rememberSelections,
                    onClick = { onAction(PlayerPreferencesUiEvent.ToggleRememberSelections) },
                )
                ClickablePreferenceItem(
                    title = stringResource(id = R.string.player_screen_orientation),
                    description = state.preferences.playerScreenOrientation.name(),
                    icon = NextIcons.Rotation,
                    onClick = {
                        onAction(
                            PlayerPreferencesUiEvent.ShowDialog(
                                value = PlayerPreferenceDialog.PlayerScreenOrientationDialog,
                            ),
                        )
                    },
                    isLastItem = true,
                )
            }
        }

        state.showDialog?.let { showDialog ->
            when (showDialog) {
                PlayerPreferenceDialog.ResumeDialog -> {
                    OptionsDialog(
                        text = stringResource(id = R.string.resume),
                        onDismissClick = {
                            onAction(PlayerPreferencesUiEvent.ShowDialog(value = null))
                        },
                    ) {
                        items(Resume.entries.toTypedArray()) {
                            RadioTextButton(
                                text = it.name(),
                                selected = (it == state.preferences.resume),
                                onClick = {
                                    onAction(
                                        PlayerPreferencesUiEvent.UpdatePlaybackResume(resume = it),
                                    )
                                    onAction(PlayerPreferencesUiEvent.ShowDialog(value = null))
                                },
                            )
                        }
                    }
                }

                PlayerPreferenceDialog.PlayerScreenOrientationDialog -> {
                    OptionsDialog(
                        text = stringResource(id = R.string.player_screen_orientation),
                        onDismissClick = {
                            onAction(PlayerPreferencesUiEvent.ShowDialog(value = null))
                        },
                    ) {
                        items(ScreenOrientation.entries.toTypedArray()) {
                            RadioTextButton(
                                text = it.name(),
                                selected = it == state.preferences.playerScreenOrientation,
                                onClick = {
                                    onAction(
                                        PlayerPreferencesUiEvent.UpdatePreferredPlayerOrientation(
                                            value = it,
                                        ),
                                    )
                                    onAction(PlayerPreferencesUiEvent.ShowDialog(value = null))
                                },
                            )
                        }
                    }
                }

                PlayerPreferenceDialog.ControlButtonsDialog -> {
                    OptionsDialog(
                        text = stringResource(id = R.string.control_buttons_alignment),
                        onDismissClick = {
                            onAction(PlayerPreferencesUiEvent.ShowDialog(value = null))
                        },
                    ) {
                        items(ControlButtonsPosition.entries.toTypedArray()) {
                            RadioTextButton(
                                text = it.name(),
                                selected = it == state.preferences.controlButtonsPosition,
                                onClick = {
                                    onAction(
                                        UpdatePreferredControlButtonsPosition(
                                            value = it,
                                        ),
                                    )
                                    onAction(PlayerPreferencesUiEvent.ShowDialog(value = null))
                                },
                            )
                        }
                    }
                }
                PlayerPreferenceDialog.ListenBrainzTokenDialog -> {
                    var tokenText by remember {
                        mutableStateOf(state.preferences.listenBrainzToken)
                    }
                    AlertDialog(
                        onDismissRequest = {
                            onAction(PlayerPreferencesUiEvent.ShowDialog(value = null))
                        },
                        title = {
                            Text(text = stringResource(id = R.string.listenbrainz_token))
                        },
                        text = {
                            OutlinedTextField(
                                value = tokenText,
                                onValueChange = { tokenText = it },
                                label = {
                                    Text(text = stringResource(id = R.string.listenbrainz_token))
                                },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    onAction(
                                        PlayerPreferencesUiEvent.UpdateListenBrainzToken(
                                            token = tokenText.trim(),
                                        ),
                                    )
                                    onAction(PlayerPreferencesUiEvent.ShowDialog(value = null))
                                },
                            ) {
                                Text(text = stringResource(id = R.string.save))
                            }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = {
                                    onAction(PlayerPreferencesUiEvent.ShowDialog(value = null))
                                },
                            ) {
                                Text(text = stringResource(id = R.string.cancel))
                            }
                        },
                    )
                }
                PlayerPreferenceDialog.OpenSubtitlesKeyDialog -> {
                    var keyText by remember {
                        mutableStateOf(state.preferences.opensubtitlesApiKey)
                    }
                    AlertDialog(
                        onDismissRequest = {
                            onAction(PlayerPreferencesUiEvent.ShowDialog(value = null))
                        },
                        title = {
                            Text(text = stringResource(id = R.string.opensubtitles_api_key))
                        },
                        text = {
                            OutlinedTextField(
                                value = keyText,
                                onValueChange = { keyText = it },
                                label = {
                                    Text(text = stringResource(id = R.string.opensubtitles_api_key))
                                },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    onAction(
                                        PlayerPreferencesUiEvent.UpdateOpensubtitlesApiKey(
                                            token = keyText.trim(),
                                        ),
                                    )
                                    onAction(PlayerPreferencesUiEvent.ShowDialog(value = null))
                                },
                            ) {
                                Text(text = stringResource(id = R.string.save))
                            }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = {
                                    onAction(PlayerPreferencesUiEvent.ShowDialog(value = null))
                                },
                            ) {
                                Text(text = stringResource(id = R.string.cancel))
                            }
                        },
                    )
                }
            }
        }
    }
}

@DayNightPreview
@Composable
private fun PlayerPreferencesScreenPreview() {
    NextPlayerTheme {
        PlayerPreferencesScreenContent(
            state = PlayerPreferencesUiState(),
            onAction = {},
        )
    }
}
