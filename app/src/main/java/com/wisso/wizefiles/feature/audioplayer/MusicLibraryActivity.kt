// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.audioplayer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.database.ContentObserver
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.TextUtils
import android.text.format.DateUtils
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.wisso.wizefiles.R
import com.wisso.wizefiles.core.files.mime.MimeType
import com.wisso.wizefiles.feature.mediapreview.MediaPreviewIntents
import com.wisso.wizefiles.feature.mediapreview.MediaPreviewItem
import com.wisso.wizefiles.util.extraPath
import com.wisso.wizefiles.core.files.provider.legacy.fileProviderUri
import com.wisso.wizefiles.storage.path.LocalAppPath
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Capability upgrade (additive): full music library browsing by tracks,
 * folders, albums, artists and playlists (favorites, recently played and
 * user-created). Querying MediaStore is permission-gated with a clear
 * rationale and grant action; playback reuses the existing audio session
 * pipeline through [AudioPlayerIntents].
 */
class MusicLibraryActivity : AppCompatActivity() {

    private enum class LibraryMode { TRACKS, FOLDERS, ALBUMS, ARTISTS, PLAYLISTS, VIDEOS }

    private data class LibraryTrack(
        val title: String,
        val artist: String,
        val album: String,
        val durationMs: Long,
        val filePath: String,
        val mimeType: String,
        val dateAddedSec: Long = 0
    )

    private data class LibraryVideo(
        val title: String,
        val durationMs: Long,
        val filePath: String,
        val mimeType: String
    )

    private sealed interface LibraryRow {
        data class Song(val track: LibraryTrack) : LibraryRow
        data class Video(val video: LibraryVideo) : LibraryRow
        data class Group(val key: String, val title: String, val subtitle: String) : LibraryRow
    }

    private lateinit var adapter: LibraryAdapter
    private lateinit var statusView: TextView
    private lateinit var headerView: TextView
    private lateinit var backView: TextView
    private lateinit var grantButton: Button
    private val modeButtons = mutableMapOf<LibraryMode, TextView>()

    // Opening the player/library starts on the combined folders list
    // (all song folders and all video folders).
    private var mode = LibraryMode.FOLDERS
    private var sortOverride: MusicPlayerSettingsStore.LibrarySort? = null
    private var groupFilterKey: String? = null
    private var tracks: List<LibraryTrack> = emptyList()
    private var allTracks: List<LibraryTrack> = emptyList()
    private var tracksByPath: Map<String, LibraryTrack> = emptyMap()
    private var videos: List<LibraryVideo> = emptyList()
    private lateinit var searchEditText: EditText
    private var searchQuery: String = ""
    private lateinit var shuffleAllButton: Button
    private lateinit var musicController: AudioPlaybackController

    // Auto-rescan: MediaStore changes (added/removed music files) reload the
    // library while this screen is visible, debounced to avoid query storms.
    private val rescanHandler = Handler(Looper.getMainLooper())
    private val rescanRunnable = Runnable {
        if (
            lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
        ) {
            if (hasAudioPermission()) loadTracks()
            if (hasVideoPermission()) loadVideos()
        }
    }
    private val mediaObserver = object : ContentObserver(rescanHandler) {
        override fun onChange(selfChange: Boolean) {
            rescanHandler.removeCallbacks(rescanRunnable)
            rescanHandler.postDelayed(rescanRunnable, RESCAN_DEBOUNCE_MS)
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            loadTracks()
            loadVideos()
        } else {
            updateContent()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.music_library_title)
        intent.getStringExtra(MusicLibraryIntents.EXTRA_MODE)?.let { modeName ->
            runCatching { mode = LibraryMode.valueOf(modeName) }
        }
        intent.getStringExtra(MusicLibraryIntents.EXTRA_GROUP)?.let { group ->
            groupFilterKey = group
        }
        intent.getStringExtra(MusicLibraryIntents.EXTRA_SORT)?.let { sortName ->
            runCatching {
                sortOverride = MusicPlayerSettingsStore.LibrarySort.valueOf(sortName)
            }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        }

        val chipsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), dp(10), dp(12), dp(4))
        }
        listOf(
            LibraryMode.TRACKS to R.string.music_library_all_tracks,
            LibraryMode.FOLDERS to R.string.music_library_folders,
            LibraryMode.VIDEOS to R.string.music_library_videos,
            LibraryMode.ALBUMS to R.string.music_library_albums,
            LibraryMode.ARTISTS to R.string.music_library_artists,
            LibraryMode.PLAYLISTS to R.string.music_library_playlists
        ).forEach { (chipMode, labelRes) ->
            val chip = TextView(this).apply {
                text = getString(labelRes)
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(8), dp(16), dp(8))
                setOnClickListener { selectMode(chipMode) }
            }
            chipsContainer.addView(
                chip,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8) }
            )
            modeButtons[chipMode] = chip
        }
        root.addView(
            HorizontalScrollView(this).apply { addView(chipsContainer) },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        searchEditText = EditText(this).apply {
            hint = getString(R.string.music_library_search_hint)
            setSingleLine(true)
            setPadding(dp(16), dp(6), dp(16), dp(6))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(text: Editable?) {
                    searchQuery = text?.toString().orEmpty().trim()
                    updateContent()
                }
            })
        }
        root.addView(
            searchEditText,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(4))
        }
        backView = TextView(this).apply {
            text = "← ${getString(R.string.music_library_back)}"
            textSize = 14f
            setPadding(0, 0, dp(12), 0)
            isVisible = false
            setOnClickListener {
                groupFilterKey = null
                updateContent()
            }
        }
        headerView = TextView(this).apply {
            textSize = 16f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        headerRow.addView(backView)
        headerRow.addView(
            headerView,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        root.addView(headerRow)

        statusView = TextView(this).apply {
            textSize = 14f
            setPadding(dp(16), dp(8), dp(16), dp(4))
        }
        root.addView(statusView)

        grantButton = Button(this).apply {
            text = getString(R.string.music_library_grant_permission)
            isAllCaps = false
            isVisible = false
            setOnClickListener {
                permissionLauncher.launch(
                    if (mode == LibraryMode.VIDEOS) videoPermission() else audioPermission()
                )
            }
        }
        root.addView(
            grantButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(16), dp(4), dp(16), dp(8)) }
        )

        shuffleAllButton = Button(this).apply {
            text = getString(R.string.music_library_shuffle_all)
            isAllCaps = false
            isVisible = false
            setOnClickListener {
                val pool = searchedTracks()
                if (pool.isNotEmpty()) {
                    val shuffled = pool.shuffled()
                    playSongs(shuffled, shuffled.first())
                }
            }
        }
        root.addView(
            shuffleAllButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(16), dp(4), dp(16), dp(8)) }
        )

        adapter = LibraryAdapter()
        val recyclerView = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MusicLibraryActivity)
            adapter = this@MusicLibraryActivity.adapter
        }
        root.addView(
            recyclerView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        setContentView(root)
        refreshChips()
        intent.getStringExtra(MusicLibraryIntents.EXTRA_QUERY)?.let { query ->
            if (query.isNotBlank()) searchEditText.setText(query)
        }
        musicController = AudioPlaybackController(this).also { controller ->
            controller.connect({}, {})
        }
    }

    override fun onResume() {
        super.onResume()
        val audioPermitted = hasAudioPermission()
        val videoPermitted = hasVideoPermission()
        if (audioPermitted) loadTracks()
        if (videoPermitted) loadVideos()
        if (!audioPermitted && !videoPermitted) updateContent()
    }

    override fun onDestroy() {
        if (::musicController.isInitialized) musicController.release()
        super.onDestroy()
    }

    override fun onStart() {
        super.onStart()
        contentResolver.registerContentObserver(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            true,
            mediaObserver
        )
        contentResolver.registerContentObserver(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            true,
            mediaObserver
        )
    }

    override fun onStop() {
        rescanHandler.removeCallbacks(rescanRunnable)
        contentResolver.unregisterContentObserver(mediaObserver)
        super.onStop()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_music_library, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_music_open_url -> {
            showOpenUrlDialog()
            true
        }
        R.id.action_music_library_folders -> {
            showLibraryFoldersDialog()
            true
        }
        R.id.action_music_library_rescan -> {
            val audioPermitted = hasAudioPermission()
            val videoPermitted = hasVideoPermission()
            if (audioPermitted) loadTracks()
            if (videoPermitted) loadVideos()
            if (!audioPermitted && !videoPermitted) updateContent()
            true
        }
        R.id.action_music_player_settings -> {
            startActivity(Intent(this, MusicSettingsActivity::class.java))
            true
        }
        R.id.action_music_home -> {
            startActivity(Intent(this, MusicHomeActivity::class.java))
            true
        }
        else -> super.onOptionsItemSelected(item)
    }

    /** Asks for a stream URL and plays it in the audio player (Open URL). */
    private fun showOpenUrlDialog() {
        val input = EditText(this).apply {
            hint = getString(R.string.media_preview_open_url_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.music_library_open_url)
            .setView(input)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val intent = AudioPlayerIntents.createForUrl(this, input.text.toString())
                if (intent != null) {
                    startActivity(intent)
                } else {
                    Toast.makeText(
                        this,
                        R.string.media_preview_open_url_invalid,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .show()
    }

    private fun selectMode(newMode: LibraryMode) {
        mode = newMode
        groupFilterKey = null
        refreshChips()
        updateContent()
    }

    private fun refreshChips() {
        val storedAccent = MusicPlayerSettingsStore.accentColor(this)
        val primary = if (storedAccent != 0) {
            storedAccent
        } else {
            themeColor(
                com.google.android.material.R.attr.colorPrimary,
                Color.parseColor("#6750A4")
            )
        }
        val onPrimary = themeColor(
            com.google.android.material.R.attr.colorOnPrimary,
            Color.WHITE
        )
        val outline = themeColor(
            com.google.android.material.R.attr.colorOutline,
            Color.parseColor("#79747E")
        )
        val onSurface = themeColor(
            com.google.android.material.R.attr.colorOnSurface,
            Color.parseColor("#1D1B20")
        )
        modeButtons.forEach { (chipMode, chip) ->
            val active = chipMode == mode
            chip.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(20).toFloat()
                if (active) {
                    setColor(primary)
                } else {
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(1), outline)
                }
            }
            chip.setTextColor(if (active) onPrimary else onSurface)
        }
    }

    private fun themeColor(attrRes: Int, fallback: Int): Int = runCatching {
        com.google.android.material.color.MaterialColors.getColor(statusView, attrRes)
    }.getOrDefault(fallback)

    private fun updateContent() {
        if (!::adapter.isInitialized) return
        val permitted = hasAudioPermission()
        val videoPermitted = hasVideoPermission()
        grantButton.isVisible =
            if (mode == LibraryMode.VIDEOS) !videoPermitted else !permitted
        if (::shuffleAllButton.isInitialized) {
            shuffleAllButton.isVisible =
                MusicPlayerSettingsStore.customShuffleButton(this) &&
                    permitted && mode != LibraryMode.VIDEOS && tracks.isNotEmpty()
        }
        backView.isVisible = groupFilterKey != null
        headerView.text = currentHeaderText()
        if (mode == LibraryMode.VIDEOS) {
            if (!videoPermitted) {
                adapter.submit(emptyList())
                statusView.text = getString(R.string.music_library_video_permission_body)
                return
            }
            if (videos.isEmpty()) {
                adapter.submit(emptyList())
                statusView.text = getString(R.string.music_library_videos_empty)
                return
            }
            val videoFilter = groupFilterKey
            statusView.text = if (videoFilter != null) {
                getString(
                    R.string.music_library_videos_count,
                    filteredVideos(videoFilter).size
                )
            } else {
                ""
            }
            adapter.submit(buildRows())
            return
        }
        if (!permitted) {
            // The combined Folders view can still list the video folders.
            if (mode == LibraryMode.FOLDERS && videoPermitted && videos.isNotEmpty()) {
                statusView.text = ""
                adapter.submit(buildRows())
                return
            }
            adapter.submit(emptyList())
            statusView.text = getString(R.string.music_library_permission_body)
            return
        }
        if (tracks.isEmpty() && (videos.isEmpty() || mode != LibraryMode.FOLDERS)) {
            adapter.submit(emptyList())
            statusView.text = if (allTracks.isEmpty()) {
                getString(R.string.music_library_empty)
            } else {
                getString(
                    R.string.music_library_filter_active,
                    0,
                    allTracks.size
                )
            }
            return
        }
        statusView.text = if (LibraryFoldersStore.isSelected(this)) {
            getString(
                R.string.music_library_filter_active,
                tracks.size,
                allTracks.size
            )
        } else {
            ""
        }
        adapter.submit(buildRows())
    }

    private fun currentHeaderText(): String {
        val filter = groupFilterKey
        if (filter != null) {
            return groupDisplayName(filter)
        }
        return getString(
            when (mode) {
                LibraryMode.TRACKS -> R.string.music_library_all_tracks
                LibraryMode.FOLDERS -> R.string.music_library_folders
                LibraryMode.VIDEOS -> R.string.music_library_videos
                LibraryMode.ALBUMS -> R.string.music_library_albums
                LibraryMode.ARTISTS -> R.string.music_library_artists
                LibraryMode.PLAYLISTS -> R.string.music_library_playlists
            }
        )
    }

    private fun groupDisplayName(key: String): String = when (mode) {
        LibraryMode.FOLDERS, LibraryMode.VIDEOS -> File(key).name.ifBlank { key }
        LibraryMode.PLAYLISTS -> when (key) {
            FAVORITES_KEY -> getString(R.string.music_library_favorites)
            RECENT_KEY -> getString(R.string.music_library_recent)
            MusicLibraryIntents.DEFAULT_PLAYLIST ->
                getString(R.string.music_home_default_list)
            else -> key
        }

        else -> key
    }

    /** Tracks visible under the current search text (settings: queue after search). */
    private fun searchedTracks(): List<LibraryTrack> {
        val query = searchQuery
        if (query.isBlank()) return tracks
        val needle = query.lowercase()
        return tracks.filter { track ->
            track.title.lowercase().contains(needle) ||
                artistKey(track).lowercase().contains(needle) ||
                albumKey(track).lowercase().contains(needle)
        }
    }

    /** Library order chosen in the player settings (default: title). */
    private fun trackComparator(): Comparator<LibraryTrack> =
        when (sortOverride ?: MusicPlayerSettingsStore.librarySort(this)) {
            MusicPlayerSettingsStore.LibrarySort.ARTIST ->
                compareBy<LibraryTrack> { artistKey(it).lowercase() }
                    .thenBy { it.title.lowercase() }

            MusicPlayerSettingsStore.LibrarySort.ALBUM ->
                compareBy<LibraryTrack> { albumKey(it).lowercase() }
                    .thenBy { it.title.lowercase() }

            MusicPlayerSettingsStore.LibrarySort.DATE_ADDED ->
                compareByDescending<LibraryTrack> { it.dateAddedSec }
                    .thenBy { it.title.lowercase() }

            MusicPlayerSettingsStore.LibrarySort.DURATION ->
                compareBy<LibraryTrack> { it.durationMs }
                    .thenBy { it.title.lowercase() }

            MusicPlayerSettingsStore.LibrarySort.TITLE ->
                compareBy<LibraryTrack> { it.title.lowercase() }
        }

    private fun buildRows(): List<LibraryRow> {
        val filter = groupFilterKey
        if (filter != null) {
            return if (mode == LibraryMode.VIDEOS) {
                filteredVideos(filter)
                    .sortedBy { it.title.lowercase() }
                    .map { LibraryRow.Video(it) }
            } else {
                filteredSongs(filter)
                    .sortedWith(trackComparator())
                    .map { LibraryRow.Song(it) }
            }
        }
        return when (mode) {
            LibraryMode.TRACKS -> searchedTracks()
                .sortedWith(trackComparator())
                .map { LibraryRow.Song(it) }

            LibraryMode.FOLDERS -> folderRows()

            LibraryMode.ALBUMS -> groupRows(
                searchedTracks().groupBy { albumKey(it) }
            ) { it }

            LibraryMode.ARTISTS -> groupRows(
                searchedTracks().groupBy { artistKey(it) }
            ) { it }

            LibraryMode.PLAYLISTS -> playlistRows()

            LibraryMode.VIDEOS -> videoFolderRows()
        }
    }

    /**
     * Combined folders view shown when the player/library opens: every song
     * folder followed by every video folder. Video folders carry a prefixed
     * key so a folder holding both media types still gets two distinct rows.
     */
    private fun folderRows(): List<LibraryRow> {
        val songFolders = groupRows(
            searchedTracks().groupBy { File(it.filePath).parent.orEmpty() }
        ) { path -> File(path).name.ifBlank { path } }
        return songFolders + videoFolderRows()
    }

    private fun videoFolderRows(): List<LibraryRow> =
        videos.groupBy { File(it.filePath).parent.orEmpty() }
            .entries
            .sortedBy { entry ->
                File(entry.key).name.ifBlank { entry.key }.lowercase()
            }
            .map { entry ->
                LibraryRow.Group(
                    VIDEO_FOLDER_KEY_PREFIX + entry.key,
                    File(entry.key).name.ifBlank { entry.key },
                    getString(R.string.music_library_videos_count, entry.value.size)
                )
            }

    private fun groupRows(
        grouped: Map<String, List<LibraryTrack>>,
        titleOf: (String) -> String
    ): List<LibraryRow> = grouped.entries
        .sortedBy { titleOf(it.key).lowercase() }
        .map { (key, list) -> LibraryRow.Group(key, titleOf(key), groupSubtitle(list)) }

    private fun playlistRows(): List<LibraryRow> {
        val rows = mutableListOf<LibraryRow>()
        val favorites = playlistSongs(FAVORITES_KEY)
        rows += LibraryRow.Group(
            FAVORITES_KEY,
            getString(R.string.music_library_favorites),
            groupSubtitle(favorites)
        )
        val recent = playlistSongs(RECENT_KEY)
        rows += LibraryRow.Group(
            RECENT_KEY,
            getString(R.string.music_library_recent),
            groupSubtitle(recent)
        )
        PlaylistStore.names(this).forEach { name ->
            rows += LibraryRow.Group(name, name, groupSubtitle(playlistSongs(name)))
        }
        return rows
    }

    private fun filteredSongs(key: String): List<LibraryTrack> = when (mode) {
        LibraryMode.FOLDERS -> searchedTracks()
            .filter { File(it.filePath).parent.orEmpty() == key }

        LibraryMode.ALBUMS -> searchedTracks().filter { albumKey(it) == key }
        LibraryMode.ARTISTS -> searchedTracks().filter { artistKey(it) == key }
        LibraryMode.PLAYLISTS -> playlistSongs(key)
        LibraryMode.TRACKS -> emptyList()
        LibraryMode.VIDEOS -> emptyList()
    }

    private fun filteredVideos(folderPath: String): List<LibraryVideo> =
        videos.filter { File(it.filePath).parent.orEmpty() == folderPath }

    private fun videoSubtitle(video: LibraryVideo): String {
        val folder = File(video.filePath).parentFile?.name.orEmpty()
        val duration = formatDurationMs(video.durationMs)
        return listOf(folder, duration)
            .filter { it.isNotBlank() && it != "0:00" }
            .joinToString(" \u2022 ")
    }

    /** Opens a video in the video preview with its folder siblings for paging. */
    private fun playVideo(video: LibraryVideo) {
        val siblingsInFolder = filteredVideos(File(video.filePath).parent.orEmpty())
            .sortedBy { it.title.lowercase() }
        val mediaItems = siblingsInFolder.map { item ->
            MediaPreviewItem(
                path = LocalAppPath(File(item.filePath)),
                mimeType = MimeType(item.mimeType.ifBlank { "video/*" }),
                displayName = item.title.ifBlank { File(item.filePath).name }
            )
        }
        val current = mediaItems.firstOrNull {
            it.path == LocalAppPath(File(video.filePath))
        } ?: mediaItems.firstOrNull() ?: return
        val intent = MediaPreviewIntents.create(this, current, mediaItems)
        if (intent == null) {
            Toast.makeText(this, R.string.media_preview_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        startActivity(intent)
    }

    private fun playlistSongs(key: String): List<LibraryTrack> {
        if (key == MusicLibraryIntents.MOST_PLAYED_KEY) {
            val byPath = searchedTracks().associateBy { track -> track.filePath }
            return PlayCountStore.sortedPaths(this).mapNotNull { path -> byPath[path] }
        }
        val paths = when (key) {
            FAVORITES_KEY -> FavoritesStore.paths(this)
            RECENT_KEY -> {
                val months = MusicPlayerSettingsStore.recentLimitMonths(this)
                if (months <= 0) {
                    RecentTracksStore.paths(this).toSet()
                } else {
                    val cutoff = System.currentTimeMillis() -
                        months.toLong() * 30L * 24L * 60L * 60L * 1000L
                    RecentTracksStore.pathsWithin(this, cutoff)
                }
            }

            else -> PlaylistStore.trackPaths(this, key).toSet()
        }
        return searchedTracks().filter { track -> track.filePath in paths }
    }
    private fun albumKey(track: LibraryTrack): String =
        track.album.ifBlank { getString(R.string.music_library_unknown_album) }

    private fun artistKey(track: LibraryTrack): String =
        track.artist.ifBlank { getString(R.string.audio_player_unknown_artist) }

    private fun groupSubtitle(list: List<LibraryTrack>): String {
        val count = getString(R.string.music_library_tracks_count, list.size)
        val total = formatDurationMs(list.sumOf { it.durationMs })
        return "$count • $total"
    }

    private fun songSubtitle(track: LibraryTrack): String {
        val artist = artistKey(track)
        val duration = formatDurationMs(track.durationMs)
        return if (track.durationMs > 0) "$artist • $duration" else artist
    }

    private fun formatDurationMs(durationMs: Long): String =
        DateUtils.formatElapsedTime(durationMs.coerceAtLeast(0L) / 1000)

    private fun onRowClicked(row: LibraryRow) {
        when (row) {
            is LibraryRow.Song -> playSongs(adapter.currentSongs(), row.track)
            is LibraryRow.Video -> playVideo(row.video)
            is LibraryRow.Group -> {
                if (row.key.startsWith(VIDEO_FOLDER_KEY_PREFIX)) {
                    mode = LibraryMode.VIDEOS
                    groupFilterKey = row.key.removePrefix(VIDEO_FOLDER_KEY_PREFIX)
                    refreshChips()
                } else {
                    groupFilterKey = row.key
                }
                updateContent()
            }
        }
    }

    private fun onRowLongClicked(row: LibraryRow): Boolean = when (row) {
        is LibraryRow.Video -> false
        is LibraryRow.Song -> {
            showTrackOptions(row.track)
            true
        }

        is LibraryRow.Group -> {
            if (mode == LibraryMode.PLAYLISTS &&
                row.key != FAVORITES_KEY && row.key != RECENT_KEY
            ) {
                showDeletePlaylistDialog(row.key)
                true
            } else {
                false
            }
        }
    }

    private fun playSongs(songs: List<LibraryTrack>, startTrack: LibraryTrack) {
        if (songs.isEmpty()) return
        RecentTracksStore.record(this, startTrack.filePath)

        // Settings: replay the song when clicking the currently playing track.
        if (
            MusicPlayerSettingsStore.replayCurrentOnClick(this) &&
            isCurrentlyPlaying(startTrack)
        ) {
            musicController.seekTo(0L)
            musicController.play()
            if (MusicPlayerSettingsStore.openNowPlayingOnPlay(this)) openCurrentPlayer()
            return
        }

        val mediaItems = songs.map { track ->
            MediaPreviewItem(
                path = LocalAppPath(File(track.filePath)),
                mimeType = MimeType(track.mimeType.ifBlank { "audio/*" }),
                displayName = track.title.ifBlank { File(track.filePath).name }
            )
        }
        val current = mediaItems.firstOrNull {
            it.path == LocalAppPath(File(startTrack.filePath))
        } ?: mediaItems.firstOrNull() ?: return

        // Settings: queue-only modes add to the playing queue (end or top)
        // instead of replacing it and opening the player.
        val queueOnly = MusicPlayerSettingsStore.clickAddsToQueueOnly(this) ||
            (searchQuery.isNotBlank() &&
                MusicPlayerSettingsStore.queueAfterSearch(this) ==
                    MusicPlayerSettingsStore.QueueAfterSearch.ADD_TO_QUEUE)
        if (
            queueOnly && ::musicController.isInitialized &&
            musicController.mediaItemCount() > 0
        ) {
            val index = if (MusicPlayerSettingsStore.addToQueueTop(this)) {
                0
            } else {
                musicController.mediaItemCount()
            }
            musicController.addMediaItemAt(index, trackMediaItem(startTrack))
            Toast.makeText(
                this,
                R.string.music_library_added_to_queue,
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        val intent = AudioPlayerIntents.create(this, current, mediaItems)
        if (intent == null) {
            Toast.makeText(this, R.string.audio_player_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        if (MusicPlayerSettingsStore.openNowPlayingOnPlay(this)) {
            startActivity(intent)
            return
        }
        val sessionId = intent.getStringExtra(AudioPlayerIntents.EXTRA_SESSION_ID)
        if (sessionId == null || !::musicController.isInitialized) {
            startActivity(intent)
            return
        }
        musicController.loadSession(sessionId) {
            Toast.makeText(this, R.string.audio_player_unavailable, Toast.LENGTH_SHORT).show()
        }
        Toast.makeText(this, R.string.music_library_added_to_queue, Toast.LENGTH_SHORT).show()
    }

    private fun trackMediaItem(track: LibraryTrack): MediaItem =
        MediaItem.Builder()
            .setUri(File(track.filePath).toPath().fileProviderUri)
            .setMimeType(track.mimeType.ifBlank { "audio/*" })
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setDisplayTitle(track.title.ifBlank { File(track.filePath).name })
                    .build()
            )
            .build()

    private fun isCurrentlyPlaying(track: LibraryTrack): Boolean {
        if (!::musicController.isInitialized) return false
        if (musicController.mediaItemCount() == 0) return false
        val sessionId = AudioPlaybackRuntimeStore.activeSessionId() ?: return false
        val session = AudioPlaybackSessionStore.get(sessionId) ?: return false
        val currentPath = session.items
            .getOrNull(musicController.currentSourceIndex())
            ?.path?.rawPath ?: return false
        return currentPath == track.filePath
    }

    private fun openCurrentPlayer() {
        val sessionId = AudioPlaybackRuntimeStore.activeSessionId() ?: return
        val session = AudioPlaybackSessionStore.get(sessionId) ?: return
        val current = session.items[session.initialIndex.coerceIn(session.items.indices)]
        startActivity(
            Intent(this, AudioPlayerActivity::class.java)
                .setType(current.mimeType.value)
                .putExtra(AudioPlayerIntents.EXTRA_SESSION_ID, sessionId)
                .apply { extraPath = current.path }
        )
    }

    private fun showTrackOptions(track: LibraryTrack) {
        val isFavorite = FavoritesStore.contains(this, track.filePath)
        val labels = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()
        labels += getString(
            if (isFavorite) R.string.audio_player_favorite_remove
            else R.string.audio_player_favorite_add
        )
        actions += {
            val added = FavoritesStore.toggle(this, track.filePath)
            Toast.makeText(
                this,
                getString(
                    if (added) R.string.audio_player_favorite_add
                    else R.string.audio_player_favorite_remove
                ),
                Toast.LENGTH_SHORT
            ).show()
            updateContent()
        }
        PlaylistStore.names(this).forEach { name ->
            labels += name
            actions += {
                if (PlaylistStore.addTrack(this, name, track.filePath)) {
                    Toast.makeText(
                        this,
                        getString(R.string.music_library_added, name),
                        Toast.LENGTH_SHORT
                    ).show()
                }
                updateContent()
            }
        }
        labels += getString(R.string.music_library_new_playlist)
        actions += { showNewPlaylistDialog(track.filePath) }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.music_library_add_to_playlist)
            .setItems(labels.toTypedArray()) { dialog, which ->
                actions.getOrNull(which)?.invoke()
                dialog.dismiss()
            }
            .show()
    }

    private fun showNewPlaylistDialog(pathToAdd: String?) {
        val input = EditText(this).apply {
            hint = getString(R.string.music_library_playlist_name)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.music_library_new_playlist)
            .setView(input)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val name = input.text.toString().trim()
                if (!PlaylistStore.create(this, name)) {
                    Toast.makeText(
                        this,
                        R.string.music_library_playlist_create_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                    return@setPositiveButton
                }
                if (pathToAdd != null) {
                    PlaylistStore.addTrack(this, name, pathToAdd)
                }
                updateContent()
            }
            .show()
    }

    private fun showDeletePlaylistDialog(name: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.music_library_delete_playlist)
            .setMessage(name)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.music_library_delete_playlist) { _, _ ->
                PlaylistStore.delete(this, name)
                if (groupFilterKey == name) groupFilterKey = null
                Toast.makeText(this, R.string.music_library_deleted, Toast.LENGTH_SHORT).show()
                updateContent()
            }
            .show()
    }

    /** Rebuilds the visible track list from [allTracks] honoring the folder scope. */
    private fun applyFolderFilter() {
        tracks = LibraryFoldersStore.selectedFolders(this)
            .let { selected ->
                if (selected.isEmpty()) {
                    allTracks
                } else {
                    allTracks.filter { track ->
                        LibraryFoldersStore.isTrackAllowed(selected, track.filePath)
                    }
                }
            }
    }

    /**
     * Medialibrary-style folder scope picker: the user ticks which folders
     * belong to the library. Ticking everything (or "All folders") stores an
     * empty selection, which means no filtering.
     */
    private fun showLibraryFoldersDialog() {
        val counts = allTracks.groupBy { File(it.filePath).parent.orEmpty() }
            .mapValues { entry -> entry.value.size }
        val folders = counts.keys.sorted()
        if (folders.isEmpty()) {
            Toast.makeText(this, R.string.music_library_empty, Toast.LENGTH_SHORT).show()
            return
        }
        val selected = LibraryFoldersStore.selectedFolders(this)
        val checked = BooleanArray(folders.size) { index ->
            selected.isEmpty() || folders[index] in selected
        }
        val labels = folders.map { path ->
            val name = File(path).name.ifBlank { path }
            "$name \u2022 " + getString(
                R.string.music_library_tracks_count,
                counts[path] ?: 0
            )
        }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.music_library_folders_select)
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setNeutralButton(R.string.music_library_folders_all) { _, _ ->
                LibraryFoldersStore.saveSelectedFolders(this, emptySet())
                applyFolderFilter()
                groupFilterKey = null
                updateContent()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val picked = folders.filterIndexed { index, _ -> checked[index] }.toSet()
                LibraryFoldersStore.saveSelectedFolders(
                    this,
                    if (picked.size == folders.size) emptySet() else picked
                )
                applyFolderFilter()
                groupFilterKey = null
                updateContent()
            }
            .show()
    }

    private fun loadTracks() {
        lifecycleScope.launch(Dispatchers.IO) {
            val loaded = queryTracks()
            withContext(Dispatchers.Main) {
                allTracks = loaded
                tracksByPath = loaded.associateBy { it.filePath }
                applyFolderFilter()
                updateContent()
            }
        }
    }

    /** True when any path segment is a hidden (dot) folder or file name. */
    private fun String.isInHiddenSegment(): Boolean =
        split('/').any { segment -> segment.length > 1 && segment.startsWith(".") }

    private fun queryTracks(): List<LibraryTrack> {
        if (!hasAudioPermission()) return emptyList()
        val result = mutableListOf<LibraryTrack>()
        runCatching {
            val projection = arrayOf(
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.DATA,
                MediaStore.Audio.Media.MIME_TYPE,
                MediaStore.Audio.Media.DATE_ADDED
            )
            contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                "${MediaStore.Audio.Media.IS_MUSIC} != 0",
                null,
                "${MediaStore.Audio.Media.TITLE} ASC"
            )?.use { cursor ->
                val titleColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val dataColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                val mimeColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                val hiddenPaths = HiddenTracksStore.paths(this)
                while (cursor.moveToNext()) {
                    val path = cursor.getString(dataColumn).orEmpty()
                    if (path.isBlank()) continue
                    if (
                        MusicPlayerSettingsStore.hideHiddenFolders(this) &&
                        path.isInHiddenSegment()
                    ) {
                        continue
                    }
                    if (path in hiddenPaths) continue
                    result += LibraryTrack(
                        title = cursor.getString(titleColumn).orEmpty()
                            .ifBlank { File(path).name },
                        artist = cursor.getString(artistColumn).orEmpty(),
                        album = cursor.getString(albumColumn).orEmpty(),
                        durationMs = cursor.getLong(durationColumn),
                        filePath = path,
                        mimeType = cursor.getString(mimeColumn).orEmpty().ifBlank { "audio/*" },
                        dateAddedSec = cursor.getLong(dateColumn)
                    )
                }
            }
        }
        if (
            MusicPlayerSettingsStore.replayGainMode(this) !=
            MusicPlayerSettingsStore.ReplayGainMode.NONE
        ) {
            val cached = ReplayGainStore.all(this)
            val parsed = result
                .filter { track -> track.filePath !in cached }
                .associate { track -> track.filePath to ReplayGainParser.parse(File(track.filePath)) }
            if (parsed.isNotEmpty()) ReplayGainStore.save(this, parsed)
        }
        return result
    }

    private fun audioPermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    private fun hasAudioPermission(): Boolean {
        if (Environment.isExternalStorageManager()) return true
        return ContextCompat.checkSelfPermission(
            this,
            audioPermission()
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun loadVideos() {
        lifecycleScope.launch(Dispatchers.IO) {
            val loaded = queryVideos()
            withContext(Dispatchers.Main) {
                videos = loaded
                updateContent()
            }
        }
    }

    private fun queryVideos(): List<LibraryVideo> {
        if (!hasVideoPermission()) return emptyList()
        val result = mutableListOf<LibraryVideo>()
        runCatching {
            val projection = arrayOf(
                MediaStore.Video.Media.TITLE,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.DATA,
                MediaStore.Video.Media.MIME_TYPE
            )
            contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Video.Media.TITLE} ASC"
            )?.use { cursor ->
                val titleColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.TITLE)
                val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val dataColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATA)
                val mimeColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
                while (cursor.moveToNext()) {
                    val path = cursor.getString(dataColumn).orEmpty()
                    if (path.isBlank()) continue
                    result += LibraryVideo(
                        title = cursor.getString(titleColumn).orEmpty()
                            .ifBlank { File(path).name },
                        durationMs = cursor.getLong(durationColumn),
                        filePath = path,
                        mimeType = cursor.getString(mimeColumn).orEmpty().ifBlank { "video/*" }
                    )
                }
            }
        }
        return result
    }

    private fun videoPermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    private fun hasVideoPermission(): Boolean {
        if (Environment.isExternalStorageManager()) return true
        return ContextCompat.checkSelfPermission(
            this,
            videoPermission()
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private inner class LibraryAdapter : RecyclerView.Adapter<LibraryAdapter.RowViewHolder>() {
        private var rows: List<LibraryRow> = emptyList()

        fun submit(newRows: List<LibraryRow>) {
            rows = newRows
            notifyDataSetChanged()
        }

        fun currentSongs(): List<LibraryTrack> =
            rows.filterIsInstance<LibraryRow.Song>().map { it.track }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowViewHolder {
            val row = LinearLayout(this@MusicLibraryActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(10), dp(16), dp(10))
            }
            val avatar = TextView(this@MusicLibraryActivity).apply {
                gravity = Gravity.CENTER
                textSize = 16f
                setTextColor(Color.WHITE)
            }
            val avatarSize = dp(44)
            row.addView(
                avatar,
                LinearLayout.LayoutParams(avatarSize, avatarSize).apply {
                    marginEnd = dp(12)
                }
            )
            val texts = LinearLayout(this@MusicLibraryActivity).apply {
                orientation = LinearLayout.VERTICAL
            }
            val titleView = TextView(this@MusicLibraryActivity).apply {
                textSize = 15f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val subtitleView = TextView(this@MusicLibraryActivity).apply {
                textSize = 13f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            texts.addView(titleView)
            texts.addView(subtitleView)
            row.addView(
                texts,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            return RowViewHolder(row, avatar, titleView, subtitleView)
        }

        override fun getItemCount(): Int = rows.size

        override fun onBindViewHolder(holder: RowViewHolder, position: Int) {
            val row = rows[position]
            holder.bind(row)
            holder.itemView.setOnClickListener { onRowClicked(row) }
            holder.itemView.setOnLongClickListener { onRowLongClicked(row) }
        }

        inner class RowViewHolder(
            itemView: View,
            private val avatarView: TextView,
            private val titleView: TextView,
            private val subtitleView: TextView
        ) : RecyclerView.ViewHolder(itemView) {

            fun bind(row: LibraryRow) {
                val title: String
                val subtitle: String
                when (row) {
                    is LibraryRow.Song -> {
                        title = row.track.title
                        subtitle = songSubtitle(row.track)
                    }

                    is LibraryRow.Video -> {
                        title = row.video.title
                        subtitle = videoSubtitle(row.video)
                    }

                    is LibraryRow.Group -> {
                        title = row.title
                        subtitle = row.subtitle
                    }
                }
                titleView.text = title
                subtitleView.text = subtitle
                avatarView.text = title.trim().firstOrNull()
                    ?.toString()?.uppercase().orEmpty()
                val hue = Math.floorMod(title.hashCode(), 360).toFloat()
                avatarView.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.HSVToColor(floatArrayOf(hue, 0.45f, 0.72f)))
                }
            }
        }
    }

    private companion object {
        const val FAVORITES_KEY = "__favorites__"
        const val RECENT_KEY = "__recent__"
        const val RESCAN_DEBOUNCE_MS = 800L
        const val VIDEO_FOLDER_KEY_PREFIX = "__video__:"
    }
}
