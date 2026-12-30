// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.audioplayer

import android.content.ContentUris
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings as AndroidSettings
import android.view.Gravity
import android.view.MenuItem
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.wisso.wizefiles.R
import com.wisso.wizefiles.core.app.BaseThemedActivity
import com.wisso.wizefiles.core.files.mime.MimeType
import com.wisso.wizefiles.feature.mediapreview.MediaPreviewItem
import com.wisso.wizefiles.feature.playback.AudioFxDialog
import com.wisso.wizefiles.settings.Settings
import com.wisso.wizefiles.storage.path.LocalAppPath
import com.wisso.wizefiles.theme.night.NightMode
import com.wisso.wizefiles.theme.night.NightModeHelper
import com.wisso.wizefiles.util.valueCompat
import java.io.File

/**
 * Player settings page mirroring the reference layout (Normal / Lyrics /
 * Sound / ReplayGain / Playlist / Notification / Lockscreen / Headset).
 * Every row reads and writes [MusicPlayerSettingsStore] (or the app-wide
 * night-mode setting); the playback service, the audio player and the
 * music library consume those values live.
 */
class MusicSettingsActivity : BaseThemedActivity() {
    private lateinit var container: LinearLayout
    private val valueRefreshers = mutableListOf<() -> Unit>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.music_settings_title)
        container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        buildSettings()
        setContentView(ScrollView(this).apply { addView(container) })
    }

    override fun onResume() {
        super.onResume()
        refreshAllValues()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        if (item.itemId == android.R.id.home) {
            finish()
            true
        } else {
            super.onOptionsItemSelected(item)
        }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == DUPLICATE_DELETE_REQUEST_CODE && resultCode == RESULT_OK) {
            Toast.makeText(
                this,
                R.string.music_settings_duplicates_deleted,
                Toast.LENGTH_SHORT
            ).show()
            showDuplicates()
        }
    }

    // ------------------------------------------------------------------ rows

    private fun showHiddenTracks() {
        val paths = HiddenTracksStore.paths(this)
            .sortedBy { path -> path.substringAfterLast('/').lowercase() }
        if (paths.isEmpty()) {
            Toast.makeText(
                this,
                R.string.music_settings_hidden_tracks_empty,
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        val names = paths.map { path -> path.substringAfterLast('/') }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.music_settings_hidden_tracks)
            .setItems(names) { _, which ->
                HiddenTracksStore.unhide(this, paths[which])
                recreate()
            }
            .show()
    }

    private fun buildSettings() {
        section(R.string.music_settings_section_normal)
        toggleRow(
            titleRes = R.string.music_settings_equalizer10,
            iconRes = R.drawable.ic_audio_equalizer_24dp,
            getter = { MusicPlayerSettingsStore.equalizer10Band(this) },
            setter = { MusicPlayerSettingsStore.setEqualizer10Band(this, it) },
            onBodyClick = { AudioFxDialog.show(this) {} }
        )
        toggleRow(
            titleRes = R.string.music_settings_hidden_folders,
            iconRes = R.drawable.ic_folder_white_24dp,
            getter = { MusicPlayerSettingsStore.hideHiddenFolders(this) },
            setter = { MusicPlayerSettingsStore.setHideHiddenFolders(this, it) }
        )
        valueRow(
            titleRes = R.string.music_settings_paths,
            iconRes = R.drawable.ic_folder_white_24dp,
            value = {
                if (LibraryFoldersStore.isSelected(this)) {
                    getString(
                        R.string.music_settings_folders_count,
                        LibraryFoldersStore.selectedFolders(this).size
                    )
                } else {
                    getString(R.string.music_settings_folders_all)
                }
            },
            onClick = { showFolderPicker() }
        )
        valueRow(
            titleRes = R.string.music_settings_night_mode,
            iconRes = R.drawable.ic_music_settings_moon_24dp,
            value = { nightLabel(Settings.NIGHT_MODE.valueCompat) },
            onClick = {
                choose(
                    titleRes = R.string.music_settings_night_mode,
                    options = NightMode.entries.map { mode -> nightLabel(mode) to mode },
                    current = Settings.NIGHT_MODE.valueCompat,
                    apply = { mode ->
                        Settings.NIGHT_MODE.putValue(mode)
                        NightModeHelper.sync()
                    }
                )
            }
        )
        toggleRow(
            titleRes = R.string.music_settings_show_skip_buttons,
            subtitleRes = R.string.music_settings_show_skip_buttons_sub,
            iconRes = R.drawable.ic_audio_seek_forward_24dp,
            getter = { MusicPlayerSettingsStore.showSkipButtons(this) },
            setter = { MusicPlayerSettingsStore.setShowSkipButtons(this, it) }
        )
        valueRow(
            titleRes = R.string.music_settings_seek_step,
            value = {
                getString(
                    R.string.music_settings_seek_seconds_value,
                    MusicPlayerSettingsStore.seekStepSeconds(this)
                )
            },
            onClick = {
                choose(
                    titleRes = R.string.music_settings_seek_step,
                    options = listOf(5, 10, 15, 20, 30, 45, 60).map { seconds ->
                        getString(R.string.music_settings_seek_seconds_value, seconds) to seconds
                    },
                    current = MusicPlayerSettingsStore.seekStepSeconds(this),
                    apply = { MusicPlayerSettingsStore.setSeekStepSeconds(this, it) }
                )
            }
        )
        valueRow(
            titleRes = R.string.music_settings_queue_after_search,
            iconRes = R.drawable.ic_search_control_normal_24dp,
            value = {
                getString(
                    when (MusicPlayerSettingsStore.queueAfterSearch(this)) {
                        MusicPlayerSettingsStore.QueueAfterSearch.OPEN_PLAYER ->
                            R.string.music_settings_queue_open_player

                        MusicPlayerSettingsStore.QueueAfterSearch.ADD_TO_QUEUE ->
                            R.string.music_settings_queue_add
                    }
                )
            },
            onClick = {
                choose(
                    titleRes = R.string.music_settings_queue_after_search,
                    options = listOf(
                        getString(R.string.music_settings_queue_open_player) to
                            MusicPlayerSettingsStore.QueueAfterSearch.OPEN_PLAYER,
                        getString(R.string.music_settings_queue_add) to
                            MusicPlayerSettingsStore.QueueAfterSearch.ADD_TO_QUEUE
                    ),
                    current = MusicPlayerSettingsStore.queueAfterSearch(this),
                    apply = { MusicPlayerSettingsStore.setQueueAfterSearch(this, it) }
                )
            }
        )
        toggleRow(
            titleRes = R.string.music_settings_custom_shuffle,
            subtitleRes = R.string.music_settings_custom_shuffle_sub,
            iconRes = R.drawable.ic_audio_shuffle_24dp,
            getter = { MusicPlayerSettingsStore.customShuffleButton(this) },
            setter = { MusicPlayerSettingsStore.setCustomShuffleButton(this, it) }
        )
        valueRow(
            titleRes = R.string.music_settings_accent_color,
            subtitleRes = R.string.music_settings_accent_color_sub,
            iconRes = R.drawable.ic_music_settings_palette_24dp,
            value = { accentLabel(MusicPlayerSettingsStore.accentColor(this)) },
            onClick = {
                choose(
                    titleRes = R.string.music_settings_accent_color,
                    options = accentOptions(),
                    current = MusicPlayerSettingsStore.accentColor(this),
                    apply = { color ->
                        MusicPlayerSettingsStore.setAccentColor(this, color)
                        window.statusBarColor = if (color == 0) {
                            themeColor(com.google.android.material.R.attr.colorPrimary)
                        } else {
                            color
                        }
                    }
                )
            }
        )
        valueRow(
            titleRes = R.string.music_settings_library_order,
            iconRes = R.drawable.ic_sort_control_normal_24dp,
            value = {
                getString(
                    when (MusicPlayerSettingsStore.librarySort(this)) {
                        MusicPlayerSettingsStore.LibrarySort.TITLE ->
                            R.string.music_settings_sort_title

                        MusicPlayerSettingsStore.LibrarySort.ARTIST ->
                            R.string.music_settings_sort_artist

                        MusicPlayerSettingsStore.LibrarySort.ALBUM ->
                            R.string.music_settings_sort_album

                        MusicPlayerSettingsStore.LibrarySort.DATE_ADDED ->
                            R.string.music_settings_sort_date_added

                        MusicPlayerSettingsStore.LibrarySort.DURATION ->
                            R.string.music_settings_sort_duration
                    }
                )
            },
            onClick = {
                choose(
                    titleRes = R.string.music_settings_library_order,
                    options = listOf(
                        getString(R.string.music_settings_sort_title) to
                            MusicPlayerSettingsStore.LibrarySort.TITLE,
                        getString(R.string.music_settings_sort_artist) to
                            MusicPlayerSettingsStore.LibrarySort.ARTIST,
                        getString(R.string.music_settings_sort_album) to
                            MusicPlayerSettingsStore.LibrarySort.ALBUM,
                        getString(R.string.music_settings_sort_duration) to
                            MusicPlayerSettingsStore.LibrarySort.DURATION,
                        getString(R.string.music_settings_sort_date_added) to
                            MusicPlayerSettingsStore.LibrarySort.DATE_ADDED
                    ),
                    current = MusicPlayerSettingsStore.librarySort(this),
                    apply = { MusicPlayerSettingsStore.setLibrarySort(this, it) }
                )
            }
        )
        toggleRow(
            titleRes = R.string.music_settings_repeat_default,
            iconRes = R.drawable.ic_audio_repeat_24dp,
            getter = { MusicPlayerSettingsStore.repeatByDefault(this) },
            setter = { MusicPlayerSettingsStore.setRepeatByDefault(this, it) }
        )
        valueRow(
            titleRes = R.string.music_settings_always_background,
            subtitleRes = R.string.music_settings_always_background_sub,
            iconRes = R.drawable.ic_music_settings_shield_24dp,
            value = { "" },
            onClick = { openBackgroundPermission() }
        )
        valueRow(
            titleRes = R.string.music_settings_find_duplicates,
            subtitleRes = R.string.music_settings_find_duplicates_sub,
            iconRes = R.drawable.ic_copy_control_normal_24dp,
            value = { "" },
            onClick = { showDuplicates() }
        )

        section(R.string.music_settings_section_lyrics)
        toggleRow(
            titleRes = R.string.music_settings_desktop_lyrics,
            iconRes = R.drawable.ic_audio_white_24dp,
            getter = { MusicPlayerSettingsStore.desktopLyrics(this) },
            setter = { MusicPlayerSettingsStore.setDesktopLyrics(this, it) }
        )
        toggleRow(
            titleRes = R.string.music_settings_bluetooth_lyrics,
            iconRes = R.drawable.ic_music_settings_bluetooth_24dp,
            getter = { MusicPlayerSettingsStore.bluetoothLyrics(this) },
            setter = { MusicPlayerSettingsStore.setBluetoothLyrics(this, it) }
        )
        valueRow(
            titleRes = R.string.music_settings_status_bar_lyrics,
            iconRes = R.drawable.ic_music_settings_mic_24dp,
            value = {
                getString(
                    if (MusicPlayerSettingsStore.statusBarLyrics(this)) {
                        R.string.music_settings_on
                    } else {
                        R.string.music_settings_off
                    }
                )
            },
            onClick = {
                chooseBool(
                    titleRes = R.string.music_settings_status_bar_lyrics,
                    current = MusicPlayerSettingsStore.statusBarLyrics(this),
                    apply = { MusicPlayerSettingsStore.setStatusBarLyrics(this, it) }
                )
            }
        )

        section(R.string.music_settings_section_sound)
        toggleRow(
            titleRes = R.string.music_settings_shake_next,
            subtitleRes = R.string.music_settings_shake_next_sub,
            getter = { MusicPlayerSettingsStore.shakeToNext(this) },
            setter = { MusicPlayerSettingsStore.setShakeToNext(this, it) }
        )
        toggleRow(
            titleRes = R.string.music_settings_allow_others,
            subtitleRes = R.string.music_settings_allow_others_sub,
            getter = { MusicPlayerSettingsStore.allowOtherAudio(this) },
            setter = { MusicPlayerSettingsStore.setAllowOtherAudio(this, it) }
        )
        toggleRow(
            titleRes = R.string.music_settings_fade_playpause,
            subtitleRes = R.string.music_settings_fade_playpause_sub,
            getter = { MusicPlayerSettingsStore.fadeOnPlayPause(this) },
            setter = { MusicPlayerSettingsStore.setFadeOnPlayPause(this, it) }
        )
        toggleRow(
            titleRes = R.string.music_settings_gapless,
            subtitleRes = R.string.music_settings_gapless_sub,
            getter = { MusicPlayerSettingsStore.gaplessPlayback(this) },
            setter = { MusicPlayerSettingsStore.setGaplessPlayback(this, it) }
        )
        valueRow(
            titleRes = R.string.music_settings_crossfade,
            value = {
                getString(
                    R.string.music_settings_seconds_value,
                    MusicPlayerSettingsStore.crossfadeSeconds(this)
                )
            },
            onClick = {
                choose(
                    titleRes = R.string.music_settings_crossfade,
                    options = listOf(0, 3, 5, 10, 15, 20, 30).map { seconds ->
                        getString(R.string.music_settings_seconds_value, seconds) to seconds
                    },
                    current = MusicPlayerSettingsStore.crossfadeSeconds(this),
                    apply = { MusicPlayerSettingsStore.setCrossfadeSeconds(this, it) }
                )
            }
        )
        toggleRow(
            titleRes = R.string.music_settings_open_nowplaying,
            subtitleRes = R.string.music_settings_open_nowplaying_sub,
            iconRes = R.drawable.ic_audio_queue_24dp,
            getter = { MusicPlayerSettingsStore.openNowPlayingOnPlay(this) },
            setter = { MusicPlayerSettingsStore.setOpenNowPlayingOnPlay(this, it) }
        )
        toggleRow(
            titleRes = R.string.music_settings_replay_song,
            subtitleRes = R.string.music_settings_replay_song_sub,
            iconRes = R.drawable.ic_audio_repeat_24dp,
            getter = { MusicPlayerSettingsStore.replayCurrentOnClick(this) },
            setter = { MusicPlayerSettingsStore.setReplayCurrentOnClick(this, it) }
        )
        valueRow(
            titleRes = R.string.music_settings_shake_sensitivity,
            value = { MusicPlayerSettingsStore.shakeSensitivity(this).toString() },
            onClick = {
                choose(
                    titleRes = R.string.music_settings_shake_sensitivity,
                    options = (1..20).map { sensitivity -> sensitivity.toString() to sensitivity },
                    current = MusicPlayerSettingsStore.shakeSensitivity(this),
                    apply = { MusicPlayerSettingsStore.setShakeSensitivity(this, it) }
                )
            }
        )

        section(R.string.music_settings_section_replaygain)
        valueRow(
            titleRes = R.string.music_settings_rg_mode,
            iconRes = R.drawable.ic_audio_equalizer_24dp,
            value = {
                getString(
                    when (MusicPlayerSettingsStore.replayGainMode(this)) {
                        MusicPlayerSettingsStore.ReplayGainMode.NONE ->
                            R.string.music_settings_rg_none

                        MusicPlayerSettingsStore.ReplayGainMode.TRACK ->
                            R.string.music_settings_rg_track

                        MusicPlayerSettingsStore.ReplayGainMode.ALBUM ->
                            R.string.music_settings_rg_album
                    }
                )
            },
            onClick = {
                choose(
                    titleRes = R.string.music_settings_rg_mode,
                    options = listOf(
                        getString(R.string.music_settings_rg_none) to
                            MusicPlayerSettingsStore.ReplayGainMode.NONE,
                        getString(R.string.music_settings_rg_track) to
                            MusicPlayerSettingsStore.ReplayGainMode.TRACK,
                        getString(R.string.music_settings_rg_album) to
                            MusicPlayerSettingsStore.ReplayGainMode.ALBUM
                    ),
                    current = MusicPlayerSettingsStore.replayGainMode(this),
                    apply = { MusicPlayerSettingsStore.setReplayGainMode(this, it) }
                )
            }
        )
        valueRow(
            titleRes = R.string.music_settings_rg_preamp,
            value = {
                getString(
                    R.string.music_settings_db_value,
                    MusicPlayerSettingsStore.replayGainPreampDb(this)
                )
            },
            onClick = {
                choose(
                    titleRes = R.string.music_settings_rg_preamp,
                    options = (-12..12).map { db ->
                        getString(R.string.music_settings_db_value, db) to db
                    },
                    current = MusicPlayerSettingsStore.replayGainPreampDb(this),
                    apply = { MusicPlayerSettingsStore.setReplayGainPreampDb(this, it) }
                )
            }
        )

        section(R.string.music_settings_section_playlist)
        toggleRow(
            titleRes = R.string.music_settings_click_queue_only,
            subtitleRes = R.string.music_settings_click_queue_only_sub,
            iconRes = R.drawable.ic_audio_queue_24dp,
            getter = { MusicPlayerSettingsStore.clickAddsToQueueOnly(this) },
            setter = { MusicPlayerSettingsStore.setClickAddsToQueueOnly(this, it) }
        )
        valueRow(
            titleRes = R.string.music_settings_add_position,
            subtitleRes = R.string.music_settings_add_position_sub,
            value = {
                getString(
                    if (MusicPlayerSettingsStore.addToQueueTop(this)) {
                        R.string.music_settings_add_top
                    } else {
                        R.string.music_settings_add_end
                    }
                )
            },
            onClick = {
                choose(
                    titleRes = R.string.music_settings_add_position,
                    options = listOf(
                        getString(R.string.music_settings_add_end) to false,
                        getString(R.string.music_settings_add_top) to true
                    ),
                    current = MusicPlayerSettingsStore.addToQueueTop(this),
                    apply = { MusicPlayerSettingsStore.setAddToQueueTop(this, it) }
                )
            }
        )
        valueRow(
            titleRes = R.string.music_settings_recent_limit,
            subtitleRes = R.string.music_settings_recent_limit_sub,
            iconRes = R.drawable.ic_alarm_white_24dp,
            value = {
                val months = MusicPlayerSettingsStore.recentLimitMonths(this)
                if (months <= 0) {
                    getString(R.string.music_settings_recent_all_time)
                } else {
                    getString(R.string.music_settings_months_value, months)
                }
            },
            onClick = {
                choose(
                    titleRes = R.string.music_settings_recent_limit,
                    options = listOf(0, 1, 3, 6, 12, 24).map { months ->
                        (
                            if (months <= 0) {
                                getString(R.string.music_settings_recent_all_time)
                            } else {
                                getString(R.string.music_settings_months_value, months)
                            }
                            ) to months
                    },
                    current = MusicPlayerSettingsStore.recentLimitMonths(this),
                    apply = { MusicPlayerSettingsStore.setRecentLimitMonths(this, it) }
                )
            }
        )

        section(R.string.music_settings_section_notification)
        toggleRow(
            titleRes = R.string.music_settings_classic_notification,
            getter = { MusicPlayerSettingsStore.classicNotification(this) },
            setter = { MusicPlayerSettingsStore.setClassicNotification(this, it) }
        )
        valueRow(
            titleRes = R.string.music_settings_colored_notification,
            value = {
                getString(
                    if (MusicPlayerSettingsStore.coloredNotification(this)) {
                        R.string.music_settings_on
                    } else {
                        R.string.music_settings_off
                    }
                )
            },
            onClick = {
                chooseBool(
                    titleRes = R.string.music_settings_colored_notification,
                    current = MusicPlayerSettingsStore.coloredNotification(this),
                    apply = { MusicPlayerSettingsStore.setColoredNotification(this, it) }
                )
            }
        )

        section(R.string.music_settings_section_lockscreen)
        toggleRow(
            titleRes = R.string.music_settings_lock_playing,
            subtitleRes = R.string.music_settings_lock_playing_sub,
            iconRes = R.drawable.ic_lock_white_24dp,
            getter = { MusicPlayerSettingsStore.lockScreenPlaying(this) },
            setter = { MusicPlayerSettingsStore.setLockScreenPlaying(this, it) }
        )
        valueRow(
            titleRes = R.string.music_settings_lock_time_format,
            iconRes = R.drawable.ic_alarm_white_24dp,
            value = {
                getString(
                    when (MusicPlayerSettingsStore.lockTimeFormat(this)) {
                        1 -> R.string.music_settings_locktime_12
                        2 -> R.string.music_settings_locktime_24
                        else -> R.string.music_settings_locktime_auto
                    }
                )
            },
            onClick = {
                choose(
                    titleRes = R.string.music_settings_lock_time_format,
                    options = listOf(
                        getString(R.string.music_settings_locktime_auto) to 0,
                        getString(R.string.music_settings_locktime_12) to 1,
                        getString(R.string.music_settings_locktime_24) to 2
                    ),
                    current = MusicPlayerSettingsStore.lockTimeFormat(this),
                    apply = { MusicPlayerSettingsStore.setLockTimeFormat(this, it) }
                )
            }
        )
        valueRow(
            titleRes = R.string.music_settings_lock_artwork,
            iconRes = R.drawable.ic_audio_artwork_placeholder_24dp,
            value = {
                getString(
                    when (MusicPlayerSettingsStore.lockArtwork(this)) {
                        MusicPlayerSettingsStore.LockArtwork.ARTWORK ->
                            R.string.music_settings_artwork_show

                        MusicPlayerSettingsStore.LockArtwork.NONE ->
                            R.string.music_settings_artwork_none
                    }
                )
            },
            onClick = {
                choose(
                    titleRes = R.string.music_settings_lock_artwork,
                    options = listOf(
                        getString(R.string.music_settings_artwork_show) to
                            MusicPlayerSettingsStore.LockArtwork.ARTWORK,
                        getString(R.string.music_settings_artwork_none) to
                            MusicPlayerSettingsStore.LockArtwork.NONE
                    ),
                    current = MusicPlayerSettingsStore.lockArtwork(this),
                    apply = { MusicPlayerSettingsStore.setLockArtwork(this, it) }
                )
            }
        )

        section(R.string.music_settings_section_headset)
        toggleRow(
            titleRes = R.string.music_settings_autoplay_wired,
            subtitleRes = R.string.music_settings_autoplay_wired_sub,
            iconRes = R.drawable.ic_music_settings_headset_24dp,
            getter = { MusicPlayerSettingsStore.autoPlayWired(this) },
            setter = { MusicPlayerSettingsStore.setAutoPlayWired(this, it) }
        )
        toggleRow(
            titleRes = R.string.music_settings_autostop_wired,
            subtitleRes = R.string.music_settings_autostop_wired_sub,
            iconRes = R.drawable.ic_music_settings_headset_24dp,
            getter = { MusicPlayerSettingsStore.autoStopWired(this) },
            setter = { MusicPlayerSettingsStore.setAutoStopWired(this, it) }
        )
        toggleRow(
            titleRes = R.string.music_settings_autoplay_bt,
            subtitleRes = R.string.music_settings_autoplay_bt_sub,
            iconRes = R.drawable.ic_music_settings_bluetooth_24dp,
            getter = { MusicPlayerSettingsStore.autoPlayBluetooth(this) },
            setter = { MusicPlayerSettingsStore.setAutoPlayBluetooth(this, it) }
        )
        toggleRow(
            titleRes = R.string.music_settings_autostop_bt,
            subtitleRes = R.string.music_settings_autostop_bt_sub,
            iconRes = R.drawable.ic_music_settings_bluetooth_24dp,
            getter = { MusicPlayerSettingsStore.autoStopBluetooth(this) },
            setter = { MusicPlayerSettingsStore.setAutoStopBluetooth(this, it) }
        )
        valueRow(
            titleRes = R.string.music_settings_headset_controls,
            subtitleRes = R.string.music_settings_headset_controls_sub,
            iconRes = R.drawable.ic_music_settings_headset_24dp,
            value = {
                getString(
                    when (MusicPlayerSettingsStore.headsetControlMode(this)) {
                        MusicPlayerSettingsStore.HeadsetControlMode.SYSTEM ->
                            R.string.music_settings_headset_system

                        MusicPlayerSettingsStore.HeadsetControlMode.DOUBLE_NEXT ->
                            R.string.music_settings_headset_double_next
                    }
                )
            },
            onClick = {
                choose(
                    titleRes = R.string.music_settings_headset_controls,
                    options = listOf(
                        getString(R.string.music_settings_headset_system) to
                            MusicPlayerSettingsStore.HeadsetControlMode.SYSTEM,
                        getString(R.string.music_settings_headset_double_next) to
                            MusicPlayerSettingsStore.HeadsetControlMode.DOUBLE_NEXT
                    ),
                    current = MusicPlayerSettingsStore.headsetControlMode(this),
                    apply = { MusicPlayerSettingsStore.setHeadsetControlMode(this, it) }
                )
            }
        )

        val note = TextView(this).apply {
            text = getString(R.string.music_settings_apply_on_restart)
            textSize = 13f
            setTextColor(
                themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant)
            )
            setPadding(dp(16), dp(24), dp(16), dp(32))
        }
        container.addView(note)
    }

    // ---------------------------------------------------------------- helpers

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun themeColor(attrRes: Int): Int {
        val typed = obtainStyledAttributes(intArrayOf(attrRes))
        return try {
            typed.getColor(0, 0)
        } finally {
            typed.recycle()
        }
    }

    private fun clickableBackground(): android.graphics.drawable.Drawable? {
        val typed = obtainStyledAttributes(
            intArrayOf(android.R.attr.selectableItemBackground)
        )
        return try {
            typed.getDrawable(0)
        } finally {
            typed.recycle()
        }
    }

    private fun refreshAllValues() {
        valueRefreshers.forEach { refresh -> refresh() }
    }

    private fun section(titleRes: Int) {
        val header = TextView(this).apply {
            text = getString(titleRes)
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(themeColor(com.google.android.material.R.attr.colorPrimary))
            setPadding(dp(16), dp(20), dp(16), dp(8))
        }
        container.addView(header)
    }

    private fun divider() {
        val line = View(this).apply {
            setBackgroundColor(
                themeColor(com.google.android.material.R.attr.colorOutlineVariant)
            )
        }
        container.addView(
            line,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(1)
            ).apply { leftMargin = dp(16) }
        )
    }

    private fun rowLayout(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(10), dp(12), dp(10))
        background = clickableBackground()
    }

    private fun addRowIcon(row: LinearLayout, drawableRes: Int) {
        val icon = ImageView(this).apply {
            setImageResource(drawableRes)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setColorFilter(
                themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant)
            )
        }
        row.addView(
            icon,
            LinearLayout.LayoutParams(dp(24), dp(24)).apply {
                rightMargin = dp(16)
                gravity = Gravity.CENTER_VERTICAL
            }
        )
    }

    private fun textsColumn(titleRes: Int, subtitleRes: Int?): LinearLayout {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        column.addView(
            TextView(this).apply {
                text = getString(titleRes)
                textSize = 16f
                setTextColor(
                    themeColor(com.google.android.material.R.attr.colorOnSurface)
                )
            }
        )
        if (subtitleRes != null) {
            column.addView(
                TextView(this).apply {
                    text = getString(subtitleRes)
                    textSize = 13f
                    setTextColor(
                        themeColor(
                            com.google.android.material.R.attr.colorOnSurfaceVariant
                        )
                    )
                }
            )
        }
        return column
    }

    private fun weightedTextParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            0,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            1f
        )

    private fun toggleRow(
        titleRes: Int,
        subtitleRes: Int? = null,
        iconRes: Int? = null,
        getter: () -> Boolean,
        setter: (Boolean) -> Unit,
        onBodyClick: (() -> Unit)? = null
    ) {
        val row = rowLayout()
        if (iconRes != null) addRowIcon(row, iconRes)
        row.addView(textsColumn(titleRes, subtitleRes), weightedTextParams())
        val switch = SwitchCompat(this).apply {
            isChecked = getter()
            setOnCheckedChangeListener { _, checked -> setter(checked) }
        }
        row.addView(switch)
        row.setOnClickListener {
            if (onBodyClick != null) {
                onBodyClick.invoke()
            } else {
                switch.isChecked = !switch.isChecked
            }
        }
        container.addView(row)
        divider()
    }

    private fun valueRow(
        titleRes: Int,
        subtitleRes: Int? = null,
        iconRes: Int? = null,
        value: () -> String,
        onClick: () -> Unit
    ) {
        val row = rowLayout()
        if (iconRes != null) addRowIcon(row, iconRes)
        row.addView(textsColumn(titleRes, subtitleRes), weightedTextParams())
        val valueText = TextView(this).apply {
            textSize = 14f
            setTextColor(
                themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant)
            )
        }
        row.addView(valueText)
        val chevron = ImageView(this).apply {
            setImageResource(R.drawable.ic_music_settings_chevron_24dp)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setColorFilter(
                themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant)
            )
        }
        row.addView(
            chevron,
            LinearLayout.LayoutParams(dp(24), dp(24)).apply {
                leftMargin = dp(4)
                gravity = Gravity.CENTER_VERTICAL
            }
        )
        val refresh: () -> Unit = {
            val newValue = value()
            valueText.text = newValue
            valueText.isVisible = newValue.isNotEmpty()
        }
        valueRefreshers += refresh
        refresh()
        row.setOnClickListener { onClick() }
        container.addView(row)
        divider()
    }

    private fun <T> choose(
        titleRes: Int,
        options: List<Pair<String, T>>,
        current: T,
        apply: (T) -> Unit
    ) {
        val labels = options.map { option -> option.first }.toTypedArray()
        val checked = options.indexOfFirst { option -> option.second == current }
            .coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(titleRes)
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                apply(options[which].second)
                dialog.dismiss()
                refreshAllValues()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun chooseBool(
        titleRes: Int,
        current: Boolean,
        apply: (Boolean) -> Unit
    ) {
        choose(
            titleRes = titleRes,
            options = listOf(
                getString(R.string.music_settings_on) to true,
                getString(R.string.music_settings_off) to false
            ),
            current = current,
            apply = apply
        )
    }

    private fun nightLabel(mode: NightMode): String = getString(
        when (mode) {
            NightMode.FOLLOW_SYSTEM -> R.string.music_settings_night_system
            NightMode.OFF -> R.string.music_settings_night_off
            NightMode.ON -> R.string.music_settings_night_on
            NightMode.AUTO_TIME -> R.string.music_settings_night_auto_time
            NightMode.AUTO_BATTERY -> R.string.music_settings_night_auto_battery
        }
    )

    private fun accentOptions(): List<Pair<String, Int>> = listOf(
        getString(R.string.music_settings_accent_default) to 0,
        getString(R.string.music_settings_accent_teal) to Color.parseColor("#009688"),
        getString(R.string.music_settings_accent_blue) to Color.parseColor("#2196F3"),
        getString(R.string.music_settings_accent_indigo) to Color.parseColor("#3F51B5"),
        getString(R.string.music_settings_accent_purple) to Color.parseColor("#9C27B0"),
        getString(R.string.music_settings_accent_red) to Color.parseColor("#F44336"),
        getString(R.string.music_settings_accent_orange) to Color.parseColor("#FF9800"),
        getString(R.string.music_settings_accent_green) to Color.parseColor("#4CAF50"),
        getString(R.string.music_settings_accent_pink) to Color.parseColor("#E91E63")
    )

    private fun accentLabel(color: Int): String =
        accentOptions().firstOrNull { option -> option.second == color }?.first
            ?: getString(R.string.music_settings_accent_default)

    // ---------------------------------------------------------------- actions

    private fun openBackgroundPermission() {
        val packageUri = Uri.parse("package:$packageName")
        val requestIntent = Intent(
            AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            packageUri
        )
        val detailsIntent = Intent(
            AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
            packageUri
        )
        runCatching { startActivity(requestIntent) }.onFailure {
            runCatching { startActivity(detailsIntent) }
        }
    }

    private fun showFolderPicker() {
        Thread {
            val folders = sortedSetOf<String>()
            runCatching {
                contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Audio.Media.DATA),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    val dataColumn = cursor.getColumnIndexOrThrow(
                        MediaStore.Audio.Media.DATA
                    )
                    while (cursor.moveToNext()) {
                        cursor.getString(dataColumn)?.let { path ->
                            File(path).parent?.let { parent -> folders.add(parent) }
                        }
                    }
                }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val folderList = folders.toList()
                if (folderList.isEmpty()) return@runOnUiThread
                val selected = LibraryFoldersStore.selectedFolders(this)
                val checked = BooleanArray(folderList.size) { index ->
                    selected.isEmpty() || folderList[index] in selected
                }
                val names = folderList.map { path ->
                    File(path).name.ifBlank { path }
                }.toTypedArray()
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.music_library_folders_select)
                    .setMultiChoiceItems(names, checked) { _, which, isChecked ->
                        checked[which] = isChecked
                    }
                    .setNeutralButton(R.string.music_library_folders_all) { _, _ ->
                        LibraryFoldersStore.saveSelectedFolders(this, emptySet())
                        refreshAllValues()
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        val picked = folderList
                            .filterIndexed { index, _ -> checked[index] }
                            .toSet()
                        LibraryFoldersStore.saveSelectedFolders(
                            this,
                            if (picked.size == folderList.size) emptySet() else picked
                        )
                        refreshAllValues()
                    }
                    .show()
            }
        }.start()
    }

    private data class DuplicateCandidate(
        val id: Long,
        val name: String,
        val path: String
    )

    private fun showDuplicates() {
        Thread {
            val groups = mutableMapOf<String, MutableList<DuplicateCandidate>>()
            runCatching {
                contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(
                        MediaStore.Audio.Media._ID,
                        MediaStore.Audio.Media.DATA,
                        MediaStore.Audio.Media.SIZE,
                        MediaStore.Audio.Media.DURATION
                    ),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    val idColumn = cursor.getColumnIndexOrThrow(
                        MediaStore.Audio.Media._ID
                    )
                    val dataColumn = cursor.getColumnIndexOrThrow(
                        MediaStore.Audio.Media.DATA
                    )
                    val sizeColumn = cursor.getColumnIndexOrThrow(
                        MediaStore.Audio.Media.SIZE
                    )
                    val durationColumn = cursor.getColumnIndexOrThrow(
                        MediaStore.Audio.Media.DURATION
                    )
                    while (cursor.moveToNext()) {
                        val path = cursor.getString(dataColumn).orEmpty()
                        if (path.isBlank()) continue
                        val name = File(path).name
                        val key = name.lowercase() + "|" +
                            cursor.getLong(sizeColumn) + "|" +
                            cursor.getLong(durationColumn)
                        groups.getOrPut(key) { mutableListOf() } += DuplicateCandidate(
                            id = cursor.getLong(idColumn),
                            name = name,
                            path = path
                        )
                    }
                }
            }
            val duplicates = groups.values.filter { group -> group.size > 1 }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (duplicates.isEmpty()) {
                    Toast.makeText(
                        this,
                        R.string.music_settings_duplicates_none,
                        Toast.LENGTH_SHORT
                    ).show()
                    return@runOnUiThread
                }
                val entries = duplicates.flatten()
                val labels = entries.map { entry ->
                    entry.name + "\n" + entry.path
                }.toTypedArray()
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.music_settings_find_duplicates)
                    .setItems(labels) { _, which ->
                        confirmDuplicateAction(entries[which])
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
        }.start()
    }

    private fun confirmDuplicateAction(entry: DuplicateCandidate) {
        MaterialAlertDialogBuilder(this)
            .setTitle(entry.name)
            .setMessage(entry.path)
            .setPositiveButton(R.string.audio_player_play) { _, _ ->
                playDuplicate(entry)
            }
            .setNeutralButton(android.R.string.delete) { _, _ ->
                deleteDuplicate(entry)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun playDuplicate(entry: DuplicateCandidate) {
        val item = MediaPreviewItem(
            path = LocalAppPath(File(entry.path)),
            mimeType = MimeType("audio/*"),
            displayName = entry.name
        )
        val intent = AudioPlayerIntents.create(this, item, listOf(item))
        if (intent == null) {
            Toast.makeText(
                this,
                R.string.audio_player_unavailable,
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        startActivity(intent)
    }

    private fun deleteDuplicate(entry: DuplicateCandidate) {
        val uri = ContentUris.withAppendedId(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            entry.id
        )
        runCatching {
            val request = MediaStore.createDeleteRequest(
                contentResolver,
                listOf(uri)
            )
            @Suppress("DEPRECATION")
            startIntentSenderForResult(
                request.intentSender,
                DUPLICATE_DELETE_REQUEST_CODE,
                null,
                0,
                0,
                0
            )
        }.onFailure {
            runCatching { contentResolver.delete(uri, null, null) }
                .onSuccess {
                    Toast.makeText(
                        this,
                        R.string.music_settings_duplicates_deleted,
                        Toast.LENGTH_SHORT
                    ).show()
                    showDuplicates()
                }
        }
    }

    private companion object {
        const val DUPLICATE_DELETE_REQUEST_CODE = 4107
    }
}
