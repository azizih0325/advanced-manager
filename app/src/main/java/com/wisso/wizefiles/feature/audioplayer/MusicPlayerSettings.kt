// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.audioplayer

import android.content.Context
import android.content.SharedPreferences
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Player settings mirroring the reference music-player settings page
 * (Normal / Lyrics / Sound / ReplayGain / Playlist / Notification /
 * Lockscreen / Headset). Persistent single source of truth for every
 * toggle and value shown by [MusicSettingsActivity]; the playback service,
 * the audio player and the music library read these values live.
 */
object MusicPlayerSettingsStore {
    private const val PREFS = "music_player_settings"

    enum class QueueAfterSearch { OPEN_PLAYER, ADD_TO_QUEUE }
    enum class ReplayGainMode { NONE, TRACK, ALBUM }
    enum class HeadsetControlMode { SYSTEM, DOUBLE_NEXT }
    enum class LibrarySort { TITLE, ARTIST, ALBUM, DURATION, DATE_ADDED }
    enum class LockArtwork { ARTWORK, NONE }

    fun preferences(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun bool(context: Context, key: String, default: Boolean): Boolean =
        preferences(context).getBoolean(key, default)

    private fun putBool(context: Context, key: String, value: Boolean) {
        preferences(context).edit().putBoolean(key, value).apply()
    }

    private fun int(context: Context, key: String, default: Int): Int =
        preferences(context).getInt(key, default)

    private fun putInt(context: Context, key: String, value: Int) {
        preferences(context).edit().putInt(key, value).apply()
    }

    private inline fun <reified T : Enum<T>> enumValue(
        context: Context,
        key: String,
        default: T
    ): T = runCatching {
        enumValueOf<T>(preferences(context).getString(key, default.name) ?: default.name)
    }.getOrDefault(default)

    private fun <T : Enum<T>> putEnum(context: Context, key: String, value: T) {
        preferences(context).edit().putString(key, value.name).apply()
    }

    // Normal
    fun hideHiddenFolders(context: Context): Boolean =
        bool(context, "hide_hidden_folders", true)
    fun setHideHiddenFolders(context: Context, value: Boolean) =
        putBool(context, "hide_hidden_folders", value)

    fun showSkipButtons(context: Context): Boolean =
        bool(context, "show_skip_buttons", false)
    fun setShowSkipButtons(context: Context, value: Boolean) =
        putBool(context, "show_skip_buttons", value)

    fun seekStepSeconds(context: Context): Int =
        int(context, "seek_step_seconds", 15).coerceIn(5, 60)
    fun setSeekStepSeconds(context: Context, value: Int) =
        putInt(context, "seek_step_seconds", value.coerceIn(5, 60))

    fun queueAfterSearch(context: Context): QueueAfterSearch =
        enumValue(context, "queue_after_search", QueueAfterSearch.OPEN_PLAYER)
    fun setQueueAfterSearch(context: Context, value: QueueAfterSearch) =
        putEnum(context, "queue_after_search", value)

    fun customShuffleButton(context: Context): Boolean =
        bool(context, "custom_shuffle_button", true)
    fun setCustomShuffleButton(context: Context, value: Boolean) =
        putBool(context, "custom_shuffle_button", value)

    fun accentColor(context: Context): Int = int(context, "accent_color", 0)
    fun setAccentColor(context: Context, value: Int) =
        putInt(context, "accent_color", value)

    fun backgroundPreset(context: Context): String =
        preferences(context).getString("background_preset", "").orEmpty()

    fun setBackgroundPreset(context: Context, value: String) {
        preferences(context).edit().putString("background_preset", value).apply()
    }

    fun backgroundCustomPath(context: Context): String =
        preferences(context).getString("background_custom_path", "").orEmpty()

    fun setBackgroundCustomPath(context: Context, value: String) {
        preferences(context).edit().putString("background_custom_path", value).apply()
    }

    fun soundEffectName(context: Context): String =
        preferences(context).getString("sound_effect_name", "").orEmpty()

    fun setSoundEffectName(context: Context, value: String) {
        preferences(context).edit().putString("sound_effect_name", value).apply()
    }


    fun librarySort(context: Context): LibrarySort =
        enumValue(context, "library_sort", LibrarySort.TITLE)
    fun setLibrarySort(context: Context, value: LibrarySort) =
        putEnum(context, "library_sort", value)

    fun repeatByDefault(context: Context): Boolean =
        bool(context, "repeat_by_default", false)
    fun setRepeatByDefault(context: Context, value: Boolean) =
        putBool(context, "repeat_by_default", value)

    // Lyrics
    fun desktopLyrics(context: Context): Boolean =
        bool(context, "desktop_lyrics", false)
    fun setDesktopLyrics(context: Context, value: Boolean) =
        putBool(context, "desktop_lyrics", value)

    fun bluetoothLyrics(context: Context): Boolean =
        bool(context, "bluetooth_lyrics", true)
    fun setBluetoothLyrics(context: Context, value: Boolean) =
        putBool(context, "bluetooth_lyrics", value)

    fun statusBarLyrics(context: Context): Boolean =
        bool(context, "status_bar_lyrics", false)
    fun setStatusBarLyrics(context: Context, value: Boolean) =
        putBool(context, "status_bar_lyrics", value)

    // Sound
    fun shakeToNext(context: Context): Boolean =
        bool(context, "shake_to_next", false)
    fun setShakeToNext(context: Context, value: Boolean) =
        putBool(context, "shake_to_next", value)

    fun allowOtherAudio(context: Context): Boolean =
        bool(context, "allow_other_audio", true)
    fun setAllowOtherAudio(context: Context, value: Boolean) =
        putBool(context, "allow_other_audio", value)

    fun fadeOnPlayPause(context: Context): Boolean =
        bool(context, "fade_on_play_pause", false)
    fun setFadeOnPlayPause(context: Context, value: Boolean) =
        putBool(context, "fade_on_play_pause", value)

    fun gaplessPlayback(context: Context): Boolean =
        bool(context, "gapless_playback", true)
    fun setGaplessPlayback(context: Context, value: Boolean) =
        putBool(context, "gapless_playback", value)

    fun crossfadeSeconds(context: Context): Int =
        int(context, "crossfade_seconds", 0).coerceIn(0, 30)
    fun setCrossfadeSeconds(context: Context, value: Int) =
        putInt(context, "crossfade_seconds", value.coerceIn(0, 30))

    fun openNowPlayingOnPlay(context: Context): Boolean =
        bool(context, "open_nowplaying_on_play", true)
    fun setOpenNowPlayingOnPlay(context: Context, value: Boolean) =
        putBool(context, "open_nowplaying_on_play", value)

    fun replayCurrentOnClick(context: Context): Boolean =
        bool(context, "replay_current_on_click", false)
    fun setReplayCurrentOnClick(context: Context, value: Boolean) =
        putBool(context, "replay_current_on_click", value)

    fun shakeSensitivity(context: Context): Int =
        int(context, "shake_sensitivity", 8).coerceIn(1, 20)
    fun setShakeSensitivity(context: Context, value: Int) =
        putInt(context, "shake_sensitivity", value.coerceIn(1, 20))

    // ReplayGain
    fun replayGainMode(context: Context): ReplayGainMode =
        enumValue(context, "replaygain_mode", ReplayGainMode.NONE)
    fun setReplayGainMode(context: Context, value: ReplayGainMode) =
        putEnum(context, "replaygain_mode", value)

    fun replayGainPreampDb(context: Context): Int =
        int(context, "replaygain_preamp_db", 0).coerceIn(-12, 12)
    fun setReplayGainPreampDb(context: Context, value: Int) =
        putInt(context, "replaygain_preamp_db", value.coerceIn(-12, 12))

    // Playlist
    fun clickAddsToQueueOnly(context: Context): Boolean =
        bool(context, "click_adds_to_queue_only", false)
    fun setClickAddsToQueueOnly(context: Context, value: Boolean) =
        putBool(context, "click_adds_to_queue_only", value)

    fun addToQueueTop(context: Context): Boolean =
        bool(context, "add_to_queue_top", false)
    fun setAddToQueueTop(context: Context, value: Boolean) =
        putBool(context, "add_to_queue_top", value)

    fun recentLimitMonths(context: Context): Int =
        int(context, "recent_limit_months", 6).coerceIn(0, 24)
    fun setRecentLimitMonths(context: Context, value: Int) =
        putInt(context, "recent_limit_months", value.coerceIn(0, 24))

    // Notification / Lockscreen
    fun classicNotification(context: Context): Boolean =
        bool(context, "classic_notification", false)
    fun setClassicNotification(context: Context, value: Boolean) =
        putBool(context, "classic_notification", value)

    fun coloredNotification(context: Context): Boolean =
        bool(context, "colored_notification", true)
    fun setColoredNotification(context: Context, value: Boolean) =
        putBool(context, "colored_notification", value)

    fun lockScreenPlaying(context: Context): Boolean =
        bool(context, "lock_screen_playing", true)
    fun setLockScreenPlaying(context: Context, value: Boolean) =
        putBool(context, "lock_screen_playing", value)

    fun lockTimeFormat(context: Context): Int =
        int(context, "lock_time_format", 0).coerceIn(0, 2)
    fun setLockTimeFormat(context: Context, value: Int) =
        putInt(context, "lock_time_format", value.coerceIn(0, 2))

    fun lockArtwork(context: Context): LockArtwork =
        enumValue(context, "lock_artwork", LockArtwork.ARTWORK)
    fun setLockArtwork(context: Context, value: LockArtwork) =
        putEnum(context, "lock_artwork", value)

    // Headset
    fun autoPlayWired(context: Context): Boolean =
        bool(context, "autoplay_wired", false)
    fun setAutoPlayWired(context: Context, value: Boolean) =
        putBool(context, "autoplay_wired", value)

    fun autoStopWired(context: Context): Boolean =
        bool(context, "autostop_wired", true)
    fun setAutoStopWired(context: Context, value: Boolean) =
        putBool(context, "autostop_wired", value)

    fun autoPlayBluetooth(context: Context): Boolean =
        bool(context, "autoplay_bluetooth", false)
    fun setAutoPlayBluetooth(context: Context, value: Boolean) =
        putBool(context, "autoplay_bluetooth", value)

    fun autoStopBluetooth(context: Context): Boolean =
        bool(context, "autostop_bluetooth", true)
    fun setAutoStopBluetooth(context: Context, value: Boolean) =
        putBool(context, "autostop_bluetooth", value)

    fun headsetControlMode(context: Context): HeadsetControlMode =
        enumValue(context, "headset_control_mode", HeadsetControlMode.DOUBLE_NEXT)
    fun setHeadsetControlMode(context: Context, value: HeadsetControlMode) =
        putEnum(context, "headset_control_mode", value)

    fun equalizer10Band(context: Context): Boolean =
        bool(context, "equalizer_10_band", true)
    fun setEqualizer10Band(context: Context, value: Boolean) =
        putBool(context, "equalizer_10_band", value)
}

/** ReplayGain tags extracted from a media file header. */
data class ReplayGainTags(
    val trackDb: Float? = null,
    val albumDb: Float? = null
) {
    val hasAnyTag: Boolean get() = trackDb != null || albumDb != null
}

/**
 * Minimal ReplayGain reader: scans the file header (128 KiB) for the
 * REPLAYGAIN_TRACK_GAIN / REPLAYGAIN_ALBUM_GAIN Vorbis/ID3 comments in both
 * ASCII and UTF-16LE encodings, which covers FLAC, OGG, Opus and MP3 files
 * carrying those tags.
 */
object ReplayGainParser {
    private const val MAX_SCAN_BYTES = 128 * 1024

    private val TRACK_PATTERN = Regex(
        """REPLAYGAIN_TRACK_GAIN\s*=\s*([+-]?\d+(?:\.\d+)?)""",
        RegexOption.IGNORE_CASE
    )
    private val ALBUM_PATTERN = Regex(
        """REPLAYGAIN_ALBUM_GAIN\s*=\s*([+-]?\d+(?:\.\d+)?)""",
        RegexOption.IGNORE_CASE
    )

    fun parse(file: File): ReplayGainTags {
        val bytes = runCatching {
            file.inputStream().use { input ->
                val buffer = ByteArray(MAX_SCAN_BYTES)
                var offset = 0
                while (offset < MAX_SCAN_BYTES) {
                    val read = input.read(buffer, offset, MAX_SCAN_BYTES - offset)
                    if (read < 0) break
                    offset += read
                }
                buffer.copyOf(offset)
            }
        }.getOrDefault(ByteArray(0))
        if (bytes.isEmpty()) return ReplayGainTags()
        val ascii = String(bytes, StandardCharsets.ISO_8859_1)
        val utf16 = runCatching { String(bytes, StandardCharsets.UTF_16LE) }
            .getOrDefault("")
        return ReplayGainTags(
            trackDb = findGain(TRACK_PATTERN, ascii) ?: findGain(TRACK_PATTERN, utf16),
            albumDb = findGain(ALBUM_PATTERN, ascii) ?: findGain(ALBUM_PATTERN, utf16)
        )
    }

    private fun findGain(pattern: Regex, text: String): Float? =
        pattern.find(text)?.groupValues?.getOrNull(1)?.toFloatOrNull()
}

/** Persistent per-file ReplayGain cache populated by library scans. */
object ReplayGainStore {
    private const val PREFS = "replaygain_cache"
    private const val KEY = "tags"

    private fun preferences(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun tags(context: Context, path: String): ReplayGainTags? = all(context)[path]

    fun all(context: Context): Map<String, ReplayGainTags> {
        val raw = preferences(context).getString(KEY, null).orEmpty()
        if (raw.isBlank()) return emptyMap()
        return raw.lineSequence().mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size != 3) return@mapNotNull null
            parts[0] to ReplayGainTags(
                trackDb = parts[1].toFloatOrNull(),
                albumDb = parts[2].toFloatOrNull()
            )
        }.toMap()
    }

    fun save(context: Context, parsed: Map<String, ReplayGainTags>) {
        if (parsed.isEmpty()) return
        val merged = all(context).toMutableMap().apply { putAll(parsed) }
        val encoded = merged.entries.joinToString("\n") { (path, tags) ->
            path + "\t" + (tags.trackDb?.toString() ?: "-") +
                "\t" + (tags.albumDb?.toString() ?: "-")
        }
        preferences(context).edit().putString(KEY, encoded).apply()
    }
}
