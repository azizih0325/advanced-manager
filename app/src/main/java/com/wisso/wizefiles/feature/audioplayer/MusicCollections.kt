// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.audioplayer
import android.content.Intent

import android.content.Context
import android.content.SharedPreferences

/**
 * Persistent music collections for the music library (additive feature):
 * favorites, recently played tracks and user playlists. Tracks are keyed by
 * absolute file path, matching both MediaStore DATA values and legacy local
 * paths used by the audio player.
 */
object MusicCollectionsPrefs {
    const val PREFS = "music_collections"

    fun preferences(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun readJoined(context: Context, key: String): List<String> =
        preferences(context).getString(key, null).orEmpty()
            .split('\n')
            .filter { it.isNotBlank() }

    fun writeJoined(context: Context, key: String, values: List<String>) {
        preferences(context).edit().putString(key, values.joinToString("\n")).apply()
    }
}

/** Starred tracks toggled from the player and the library. */
object FavoritesStore {
    private const val KEY = "favorite_paths"

    fun paths(context: Context): Set<String> =
        MusicCollectionsPrefs.readJoined(context, KEY).toSet()

    fun contains(context: Context, path: String): Boolean = path in paths(context)

    /** @return true when the track is a favorite after toggling. */
    fun toggle(context: Context, path: String): Boolean {
        val current = MusicCollectionsPrefs.readJoined(context, KEY).toMutableSet()
        val added = if (path in current) {
            current.remove(path)
            false
        } else {
            current.add(path)
            true
        }
        MusicCollectionsPrefs.writeJoined(context, KEY, current.toList())
        return added
    }
}

/** Most-recently-played tracks, newest first, capped at [MAX_RECENT]. */
object RecentTracksStore {
    private const val KEY = "recent_paths"
    private const val KEY_TIMES = "recent_times"
    const val MAX_RECENT = 100

    fun paths(context: Context): List<String> = MusicCollectionsPrefs.readJoined(context, KEY)

    fun record(context: Context, path: String) {
        if (path.isBlank()) return
        val updated = paths(context).toMutableList()
        updated.remove(path)
        updated.add(0, path)
        val retained = updated.take(MAX_RECENT)
        MusicCollectionsPrefs.writeJoined(context, KEY, retained)
        val times = times(context).toMutableMap()
        times.keys.retainAll(retained.toSet())
        times[path] = System.currentTimeMillis()
        MusicCollectionsPrefs.writeJoined(
            context,
            KEY_TIMES,
            times.entries.map { entry -> entry.key + "\t" + entry.value }
        )
        PlayCountStore.record(context, path)
    }

    /**
     * Paths played at or after [cutoffMillis]. Legacy entries recorded
     * before timestamps existed are kept (their age is unknown).
     */
    fun pathsWithin(context: Context, cutoffMillis: Long): Set<String> {
        val times = times(context)
        return paths(context).filter { path ->
            val playedAt = times[path]
            playedAt == null || playedAt >= cutoffMillis
        }.toSet()
    }

    private fun times(context: Context): Map<String, Long> =
        MusicCollectionsPrefs.readJoined(context, KEY_TIMES).mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size != 2) return@mapNotNull null
            val millis = parts[1].toLongOrNull() ?: return@mapNotNull null
            parts[0] to millis
        }.toMap()
}


/** Per-track play counts backing the home screen "Most Play" tile. */
object PlayCountStore {
    private const val KEY = "play_counts"

    fun counts(context: Context): Map<String, Int> =
        MusicCollectionsPrefs.readJoined(context, KEY).mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size != 2) return@mapNotNull null
            val count = parts[1].toIntOrNull() ?: return@mapNotNull null
            parts[0] to count
        }.toMap()

    fun count(context: Context, path: String): Int = counts(context)[path] ?: 0

    fun record(context: Context, path: String) {
        if (path.isBlank()) return
        val updated = counts(context).toMutableMap()
        updated[path] = (updated[path] ?: 0) + 1
        MusicCollectionsPrefs.writeJoined(
            context,
            KEY,
            updated.entries.map { entry -> entry.key + "\t" + entry.value }
        )
    }

    fun sortedPaths(context: Context): List<String> =
        counts(context).entries.sortedByDescending { it.value }.map { it.key }
}

/**
 * Deep-link extras used to open the music library in a preset view
 * (home tiles, search, most-played and custom playlists).
 */
internal object MusicLibraryIntents {
    const val EXTRA_MODE = "music_library_mode"
    const val EXTRA_GROUP = "music_library_group"
    const val EXTRA_SORT = "music_library_sort"
    const val EXTRA_QUERY = "music_library_query"

    const val FAVORITES_KEY = "__favorites__"
    const val RECENT_KEY = "__recent__"
    const val MOST_PLAYED_KEY = "__most_played__"
    const val DEFAULT_PLAYLIST = "Default list"

    fun create(
        context: Context,
        mode: String,
        group: String? = null,
        sort: String? = null,
        query: String? = null
    ): Intent = Intent(context, MusicLibraryActivity::class.java).apply {
        putExtra(EXTRA_MODE, mode)
        if (group != null) putExtra(EXTRA_GROUP, group)
        if (sort != null) putExtra(EXTRA_SORT, sort)
        if (query != null) putExtra(EXTRA_QUERY, query)
    }
}

/** User-created playlists with ordered track paths. */
object PlaylistStore {
    private const val KEY_NAMES = "playlist_names"
    private const val KEY_PREFIX = "playlist:"

    fun names(context: Context): List<String> = MusicCollectionsPrefs.readJoined(context, KEY_NAMES)

    fun create(context: Context, rawName: String): Boolean {
        val name = rawName.trim()
        if (name.isBlank() || name.startsWith("__")) return false
        val names = names(context).toMutableList()
        if (name in names) return false
        names += name
        MusicCollectionsPrefs.writeJoined(context, KEY_NAMES, names)
        return true
    }

    fun delete(context: Context, name: String) {
        MusicCollectionsPrefs.writeJoined(
            context,
            KEY_NAMES,
            names(context).filterNot { it == name }
        )
        MusicCollectionsPrefs.preferences(context).edit()
            .remove(KEY_PREFIX + name)
            .apply()
    }

    fun trackPaths(context: Context, name: String): List<String> =
        MusicCollectionsPrefs.readJoined(context, KEY_PREFIX + name)

    fun contains(context: Context, name: String, path: String): Boolean =
        path in trackPaths(context, name)

    /** @return false when the playlist does not exist or already contains the track. */
    fun addTrack(context: Context, name: String, path: String): Boolean {
        if (name !in names(context)) return false
        val tracks = trackPaths(context, name).toMutableList()
        if (path in tracks) return false
        tracks += path
        MusicCollectionsPrefs.writeJoined(context, KEY_PREFIX + name, tracks)
        return true
    }

    fun removeTrack(context: Context, name: String, path: String) {
        MusicCollectionsPrefs.writeJoined(
            context,
            KEY_PREFIX + name,
            trackPaths(context, name).filterNot { it == path }
        )
    }
}

/**
 * Folders the user picked for the music library (medialibrary-style scope):
 * an empty selection means "all folders". A track belongs to the selection
 * when its folder is a selected folder or lives underneath one.
 */
object LibraryFoldersStore {
    private const val KEY = "library_folders"

    fun selectedFolders(context: Context): Set<String> =
        MusicCollectionsPrefs.readJoined(context, KEY).toSet()

    fun saveSelectedFolders(context: Context, folders: Set<String>) {
        MusicCollectionsPrefs.writeJoined(context, KEY, folders.toList())
    }

    fun isSelected(context: Context): Boolean = selectedFolders(context).isNotEmpty()

    fun trackAllowed(context: Context, filePath: String): Boolean {
        val selected = selectedFolders(context)
        return isTrackAllowed(selected, filePath)
    }

    fun isTrackAllowed(selected: Set<String>, filePath: String): Boolean {
        if (selected.isEmpty()) return true
        val folder = java.io.File(filePath).parent.orEmpty()
        return selected.any { selection ->
            folder == selection || folder.startsWith(selection.trimEnd('/') + "/")
        }
    }
}


/**** Tracks hidden from the library via the player more-options sheet. */
object HiddenTracksStore {
    private const val KEY = "hidden_tracks"

    fun paths(context: Context): Set<String> =
        MusicCollectionsPrefs.readJoined(context, KEY).toSet()

    fun isHidden(context: Context, path: String): Boolean =
        path.isNotBlank() && path in paths(context)

    fun hide(context: Context, path: String) {
        if (path.isBlank()) return
        MusicCollectionsPrefs.writeJoined(context, KEY, (paths(context) + path).toList())
    }

    fun unhide(context: Context, path: String) {
        MusicCollectionsPrefs.writeJoined(context, KEY, (paths(context) - path).toList())
    }
}
