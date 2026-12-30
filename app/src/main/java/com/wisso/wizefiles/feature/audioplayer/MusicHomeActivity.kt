// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.audioplayer

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.wisso.wizefiles.R
import com.wisso.wizefiles.core.app.BaseThemedActivity
import com.wisso.wizefiles.databinding.ActivityMusicHomeBinding
import com.wisso.wizefiles.feature.playback.AudioFxDialog
import com.wisso.wizefiles.feature.playback.EqBarsDecorView
import com.wisso.wizefiles.util.extraPath
import java.io.File

/**
 * Music home page matching the reference app: colorful collection tiles,
 * playlist strip, skyline backdrop with shuffle FAB and a mini player,
 * plus the side drawer menu (scan, equalizer, order, themes, widgets,
 * sleep timer, drive mode, hidden folders, settings, quit).
 */
class MusicHomeActivity : BaseThemedActivity() {
    private lateinit var binding: ActivityMusicHomeBinding
    private lateinit var controller: AudioPlaybackController

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            refreshMiniPlayer()
            handler.postDelayed(this, TICKER_INTERVAL_MS)
        }
    }
    private var sleepRunnable: Runnable? = null
    private var sleepMinutesSelected = 0
    private var playlistsCollapsed = false
    private var currentArtworkKey: String? = null
    private val countViews = mutableMapOf<String, TextView>()

    private data class TileSpec(
        val key: String,
        val color: Int,
        val iconRes: Int,
        val labelRes: Int,
        val action: () -> Unit
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMusicHomeBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBarInsets()

        ensureDefaultPlaylist()

        binding.drawerDecor.addView(
            EqBarsDecorView(this),
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        buildTiles()
        rebuildPlaylistTiles()
        wireHeaderAndDrawer()
        wireMiniPlayer()

        binding.miniArtwork.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setOval(0, 0, view.width, view.height)
            }
        }
        binding.miniArtwork.clipToOutline = true

        loadCounts()

        controller = AudioPlaybackController(this)
        controller.connect({ refreshMiniPlayer() }, {})
    }

    override fun onStart() {
        super.onStart()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onStop() {
        handler.removeCallbacks(ticker)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        loadCounts()
        rebuildPlaylistTiles()
        refreshMiniPlayer()
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        sleepRunnable?.let { handler.removeCallbacks(it) }
        if (::controller.isInitialized) controller.release()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ tiles

    private fun buildTiles() {
        val specs = listOf(
            TileSpec(
                key = "favorite",
                color = 0xFFC97B84.toInt(),
                iconRes = R.drawable.ic_audio_favorite_24dp,
                labelRes = R.string.music_home_favorite
            ) { openLibrary("PLAYLISTS", group = MusicLibraryIntents.FAVORITES_KEY) },
            TileSpec(
                key = "folder",
                color = 0xFFD08A4E.toInt(),
                iconRes = R.drawable.ic_folder_white_24dp,
                labelRes = R.string.music_home_folder
            ) { openLibrary("FOLDERS") },
            TileSpec(
                key = "library",
                color = 0xFF3B82C4.toInt(),
                iconRes = R.drawable.ic_audio_white_24dp,
                labelRes = R.string.music_home_library
            ) { openLibrary("TRACKS") },
            TileSpec(
                key = "most",
                color = 0xFF9B7ED9.toInt(),
                iconRes = R.drawable.ic_player_wave_24dp,
                labelRes = R.string.music_home_most_play
            ) { openLibrary("PLAYLISTS", group = MusicLibraryIntents.MOST_PLAYED_KEY) },
            TileSpec(
                key = "recentAdd",
                color = 0xFF1DB584.toInt(),
                iconRes = R.drawable.ic_music_home_sleep_24dp,
                labelRes = R.string.music_home_recent_add
            ) { openLibrary("TRACKS", sort = "DATE_ADDED") },
            TileSpec(
                key = "recentPlay",
                color = 0xFF7FB3D5.toInt(),
                iconRes = R.drawable.ic_music_home_sleep_24dp,
                labelRes = R.string.music_home_recent_play
            ) { openLibrary("PLAYLISTS", group = MusicLibraryIntents.RECENT_KEY) }
        )
        specs.chunked(3).forEach { rowSpecs ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            rowSpecs.forEach { spec ->
                row.addView(
                    makeTile(spec),
                    LinearLayout.LayoutParams(
                        0,
                        dp(104),
                        1f
                    ).apply {
                        marginStart = dp(4)
                        marginEnd = dp(4)
                        bottomMargin = dp(8)
                    }
                )
            }
            binding.tilesGrid.addView(row)
        }
    }

    private fun makeTile(spec: TileSpec): FrameLayout {
        val tile = FrameLayout(this).apply {
            background = roundedRect(spec.color)
            isClickable = true
            setOnClickListener { spec.action() }
        }
        val count = TextView(this).apply {
            text = "0"
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding(dp(10), dp(8), 0, 0)
        }
        tile.addView(
            count,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            )
        )
        countViews[spec.key] = count
        val icon = ImageView(this).apply {
            setImageResource(spec.iconRes)
            setColorFilter(Color.WHITE)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
        }
        tile.addView(
            icon,
            FrameLayout.LayoutParams(dp(46), dp(46), Gravity.CENTER)
        )
        val label = TextView(this).apply {
            text = getString(spec.labelRes)
            textSize = 15f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(10))
        }
        tile.addView(
            label,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )
        return tile
    }

    private fun loadCounts() {
        Thread {
            var total = 0
            var folders = 0
            runCatching {
                contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Audio.Media.DATA),
                    "${MediaStore.Audio.Media.IS_MUSIC} != 0",
                    null,
                    null
                )?.use { cursor ->
                    val dataColumn = cursor.getColumnIndexOrThrow(
                        MediaStore.Audio.Media.DATA
                    )
                    val folderSet = mutableSetOf<String>()
                    val hideHidden = MusicPlayerSettingsStore.hideHiddenFolders(this)
                    while (cursor.moveToNext()) {
                        val path = cursor.getString(dataColumn).orEmpty()
                        if (path.isBlank()) continue
                        if (
                            hideHidden &&
                            path.split('/').any { segment ->
                                segment.length > 1 && segment.startsWith(".")
                            }
                        ) {
                            continue
                        }
                        total++
                        File(path).parent?.let { parent -> folderSet.add(parent) }
                    }
                    folders = folderSet.size
                }
            }
            val favorites = FavoritesStore.paths(this).size
            val mostPlayed = PlayCountStore.counts(this).values.count { it > 0 }
            val months = MusicPlayerSettingsStore.recentLimitMonths(this)
            val recentPlayed = if (months <= 0) {
                RecentTracksStore.paths(this).size
            } else {
                val cutoff = System.currentTimeMillis() -
                    months.toLong() * 30L * 24L * 60L * 60L * 1000L
                RecentTracksStore.pathsWithin(this, cutoff).size
            }
            runOnUiThread {
                countViews["favorite"]?.text = favorites.toString()
                countViews["folder"]?.text = folders.toString()
                countViews["library"]?.text = total.toString()
                countViews["recentAdd"]?.text = total.toString()
                countViews["most"]?.text = mostPlayed.toString()
                countViews["recentPlay"]?.text = recentPlayed.toString()
            }
        }.start()
    }

    // --------------------------------------------------------------- playlists

    private fun ensureDefaultPlaylist() {
        if (MusicLibraryIntents.DEFAULT_PLAYLIST !in PlaylistStore.names(this)) {
            PlaylistStore.create(this, MusicLibraryIntents.DEFAULT_PLAYLIST)
        }
    }

    private fun playlistsHeaderText(count: Int): String =
        getString(R.string.music_home_playlists) + " (" + count + ")"

    private fun rebuildPlaylistTiles() {
        ensureDefaultPlaylist()
        binding.playlistsRow.removeAllViews()
        val names = listOf(MusicLibraryIntents.DEFAULT_PLAYLIST) +
            PlaylistStore.names(this)
                .filter { it != MusicLibraryIntents.DEFAULT_PLAYLIST }
        binding.playlistsTitle.text = playlistsHeaderText(names.size)
        names.forEach { name ->
            binding.playlistsRow.addView(
                makePlaylistTile(name, PlaylistStore.trackPaths(this, name).size)
            )
        }
        binding.playlistsRow.addView(makeCreateTile())
    }

    private fun makePlaylistTile(name: String, trackCount: Int): FrameLayout {
        val tile = FrameLayout(this).apply {
            background = roundedRect(PLAYLIST_TILE_COLOR)
            isClickable = true
            setOnClickListener {
                openLibrary("PLAYLISTS", group = name)
            }
        }
        val count = TextView(this).apply {
            text = trackCount.toString()
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding(dp(10), dp(8), 0, 0)
        }
        tile.addView(
            count,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            )
        )
        val icon = ImageView(this).apply {
            setImageResource(R.drawable.ic_audio_queue_24dp)
            setColorFilter(Color.WHITE)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
        }
        tile.addView(
            icon,
            FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER).apply {
                gravity = Gravity.CENTER
                bottomMargin = dp(18)
            }
        )
        val labelBand = TextView(this).apply {
            text = name
            textSize = 14f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setBackgroundColor(0x33000000)
            setPadding(0, dp(8), 0, dp(8))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        tile.addView(
            labelBand,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )
        val params = LinearLayout.LayoutParams(dp(118), dp(118))
        params.marginEnd = dp(10)
        tile.layoutParams = params
        return tile
    }

    private fun makeCreateTile(): FrameLayout {
        val tile = FrameLayout(this).apply {
            background = roundedRect(PLAYLIST_TILE_COLOR)
            isClickable = true
            setOnClickListener { promptCreatePlaylist() }
        }
        val plus = ImageView(this).apply {
            setImageResource(R.drawable.ic_music_home_plus_24dp)
            setColorFilter(Color.WHITE)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
        }
        tile.addView(plus, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER))
        val params = LinearLayout.LayoutParams(dp(118), dp(118))
        params.marginEnd = dp(10)
        tile.layoutParams = params
        return tile
    }

    private fun promptCreatePlaylist() {
        val editText = EditText(this).apply {
            hint = getString(R.string.music_home_playlists)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.music_home_playlists)
            .setView(editText)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val name = editText.text?.toString().orEmpty()
                if (PlaylistStore.create(this, name)) {
                    rebuildPlaylistTiles()
                } else {
                    Toast.makeText(
                        this,
                        R.string.audio_player_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // --------------------------------------------------------- header and drawer

    private fun wireHeaderAndDrawer() {
        binding.drawerButton.setOnClickListener {
            binding.homeDrawer.openDrawer(Gravity.END)
        }
        binding.searchButton.setOnClickListener { showSearchDialog() }
        binding.plusButton.setOnClickListener { promptCreatePlaylist() }
        binding.collapseButton.setOnClickListener {
            playlistsCollapsed = !playlistsCollapsed
            binding.playlistsScroll.isVisible = !playlistsCollapsed
            binding.collapseButton.rotation = if (playlistsCollapsed) 90f else 180f
        }

        binding.drawerScan.setOnClickListener {
            closeDrawer()
            openLibrary("FOLDERS")
        }
        binding.drawerEqualizer.setOnClickListener {
            closeDrawer()
            showAudioFx()
        }
        binding.drawerOrder.setOnClickListener {
            closeDrawer()
            showSortChooser()
        }
        binding.drawerThemes.setOnClickListener {
            closeDrawer()
            showThemeChooser()
        }
        binding.drawerWidgets.setOnClickListener {
            closeDrawer()
            pinWidget()
        }
        binding.drawerSleep.setOnClickListener {
            closeDrawer()
            showSleepChooser()
        }
        binding.drawerDrive.setOnClickListener {
            closeDrawer()
            startActivity(Intent(this, DriveModeActivity::class.java))
        }
        binding.drawerHidden.setOnClickListener {
            val next = !MusicPlayerSettingsStore.hideHiddenFolders(this)
            MusicPlayerSettingsStore.setHideHiddenFolders(this, next)
            Toast.makeText(
                this,
                getString(R.string.music_settings_hidden_folders) + ": " +
                    getString(
                        if (next) {
                            R.string.music_settings_on
                        } else {
                            R.string.music_settings_off
                        }
                    ),
                Toast.LENGTH_SHORT
            ).show()
            closeDrawer()
        }
        binding.drawerSettings.setOnClickListener {
            closeDrawer()
            startActivity(Intent(this, MusicSettingsActivity::class.java))
        }
        binding.drawerQuit.setOnClickListener {
            if (::controller.isInitialized) controller.stopPlayback {}
            finish()
        }
    }

    private fun closeDrawer() {
        binding.homeDrawer.closeDrawer(Gravity.END)
    }

    private fun showSearchDialog() {
        val editText = EditText(this).apply {
            hint = getString(R.string.music_library_search_hint)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.music_library_search_hint)
            .setView(editText)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val query = editText.text?.toString().orEmpty().trim()
                if (query.isNotBlank()) {
                    openLibrary("TRACKS", query = query)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showAudioFx() {
        AudioFxDialog.show(
            activity = this,
            getVolume = {
                if (::controller.isInitialized) controller.volumeRatio() else 1f
            },
            setVolume = { volume ->
                if (::controller.isInitialized) controller.setVolumeRatio(volume)
            },
            onSettingsChanged = {
                if (::controller.isInitialized) controller.applyAudioFx()
            }
        )
    }

    private fun showSortChooser() {
        val options = listOf(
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
        )
        val checked = options.indexOfFirst { option ->
            option.second == MusicPlayerSettingsStore.librarySort(this)
        }.coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.music_home_order)
            .setSingleChoiceItems(
                options.map { option -> option.first }.toTypedArray(),
                checked
            ) { dialog, which ->
                MusicPlayerSettingsStore.setLibrarySort(this, options[which].second)
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showThemeChooser() {
        val options = listOf(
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
        val checked = options.indexOfFirst { option ->
            option.second == MusicPlayerSettingsStore.accentColor(this)
        }.coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.music_home_themes)
            .setSingleChoiceItems(
                options.map { option -> option.first }.toTypedArray(),
                checked
            ) { dialog, which ->
                val color = options[which].second
                MusicPlayerSettingsStore.setAccentColor(this, color)
                window.statusBarColor = if (color == 0) {
                    themeColor(com.google.android.material.R.attr.colorPrimary)
                } else {
                    color
                }
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun pinWidget() {
        val manager = AppWidgetManager.getInstance(this)
        val component = ComponentName(this, MusicWidgetProvider::class.java)
        val supported = runCatching { manager.isRequestPinAppWidgetSupported }
            .getOrDefault(false)
        val requested = supported &&
            manager.requestPinAppWidget(component, null, null)
        if (!requested) {
            Toast.makeText(
                this,
                R.string.music_widget_unsupported,
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun showSleepChooser() {
        if (!::controller.isInitialized || controller.mediaItemCount() == 0) {
            Toast.makeText(
                this,
                R.string.audio_player_unavailable,
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        val options = listOf(0, 5, 15, 30, 45, 60)
        val labels = options.map { minutes ->
            if (minutes == 0) {
                getString(R.string.audio_player_sleep_off)
            } else {
                minutes.toString()
            }
        }.toTypedArray()
        val checked = options.indexOf(sleepMinutesSelected).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.audio_player_sleep_timer)
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                val minutes = options[which]
                sleepMinutesSelected = minutes
                sleepRunnable?.let { handler.removeCallbacks(it) }
                sleepRunnable = null
                if (minutes > 0) {
                    val runnable = Runnable {
                        sleepMinutesSelected = 0
                        if (::controller.isInitialized) controller.pause()
                        Toast.makeText(
                            this,
                            R.string.audio_player_sleep_done,
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    sleepRunnable = runnable
                    handler.postDelayed(runnable, minutes * 60_000L)
                }
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // --------------------------------------------------------------- mini player

    private fun wireMiniPlayer() {
        binding.miniPlayPauseButton.setOnClickListener {
            if (::controller.isInitialized) controller.togglePlayPause()
        }
        binding.miniPreviousButton.setOnClickListener {
            if (::controller.isInitialized) controller.previous()
        }
        binding.miniQueueButton.setOnClickListener { openPlayerOrLibrary() }
        binding.miniTitles.setOnClickListener { openPlayerOrLibrary() }
        binding.miniArtwork.setOnClickListener { openPlayerOrLibrary() }
        binding.shuffleFab.setOnClickListener {
            if (!::controller.isInitialized) return@setOnClickListener
            controller.setShuffleEnabled(!controller.isShuffleEnabled())
            refreshShuffleFab()
        }
    }

    private fun refreshMiniPlayer() {
        if (!::controller.isInitialized) return
        val hasSession = controller.mediaItemCount() > 0
        val metadata = runCatching { controller.currentMediaMetadata() }.getOrNull()
        val title = metadata?.title?.toString()?.takeIf { it.isNotBlank() }
            ?: metadata?.displayTitle?.toString()?.takeIf { it.isNotBlank() }
        val artist = metadata?.artist?.toString()?.takeIf { it.isNotBlank() }
        val album = metadata?.albumTitle?.toString()?.takeIf { it.isNotBlank() }
        if (hasSession) {
            binding.miniTitle.text = listOfNotNull(artist, title)
                .joinToString(" - ")
                .ifBlank { getString(R.string.music_home_no_track) }
            binding.miniArtist.text = listOfNotNull(album, artist)
                .joinToString(" - ")
                .ifBlank { album.orEmpty() }
        } else {
            binding.miniTitle.text = getString(R.string.music_home_no_track)
            binding.miniArtist.text = getString(R.string.music_home_title)
        }
        binding.miniPlayPauseButton.setImageResource(
            if (controller.isPlaying()) {
                R.drawable.ic_audio_pause_24dp
            } else {
                R.drawable.ic_audio_play_24dp
            }
        )
        binding.miniPlayPauseButton.alpha = if (hasSession) 1f else 0.45f
        updateMiniProgress()
        refreshShuffleFab()
        updateMiniArtwork(metadata?.artworkData)
    }

    private fun updateMiniProgress() {
        val track = binding.miniProgressTrack
        val fill = binding.miniProgressFill
        val duration = controller.duration()
        val fraction = if (duration > 0L) {
            (controller.position().toFloat() / duration).coerceIn(0f, 1f)
        } else {
            0f
        }
        val trackWidth = track.width
        if (trackWidth <= 0) return
        val targetWidth = (trackWidth * fraction).toInt()
        val params = fill.layoutParams
        if (params.width != targetWidth) {
            params.width = targetWidth
            fill.layoutParams = params
        }
    }

    private fun refreshShuffleFab() {
        if (!::controller.isInitialized) return
        val enabled = controller.isShuffleEnabled()
        binding.shuffleFab.background = androidx.appcompat.content.res
            .AppCompatResources.getDrawable(
                this,
                if (enabled) R.drawable.fab_bg else R.drawable.fab_bg_off
            )
    }

    private fun updateMiniArtwork(artworkData: ByteArray?) {
        val key = artworkData?.let { data ->
            data.size.toString() + ":" + controller.currentSourceIndex()
        } ?: "none"
        if (key == currentArtworkKey) return
        currentArtworkKey = key
        binding.miniArtwork.clearColorFilter()
        if (artworkData == null) {
            binding.miniArtwork.setImageResource(
                R.drawable.ic_audio_artwork_placeholder_24dp
            )
            return
        }
        val bitmap = runCatching {
            val options = BitmapFactory.Options().apply { inSampleSize = 4 }
            BitmapFactory.decodeByteArray(artworkData, 0, artworkData.size, options)
        }.getOrNull()
        if (bitmap != null) {
            binding.miniArtwork.setImageBitmap(bitmap)
        } else {
            binding.miniArtwork.setImageResource(
                R.drawable.ic_audio_artwork_placeholder_24dp
            )
        }
    }

    private fun openPlayerOrLibrary() {
        val sessionId = AudioPlaybackRuntimeStore.activeSessionId()
        val session = sessionId?.let { AudioPlaybackSessionStore.get(it) }
        if (session == null || session.items.isEmpty()) {
            openLibrary("TRACKS")
            return
        }
        val sourceIndex = if (
            ::controller.isInitialized &&
            controller.currentSourceIndex() in session.items.indices
        ) {
            controller.currentSourceIndex()
        } else {
            session.initialIndex.coerceIn(session.items.indices)
        }
        val current = session.items[sourceIndex]
        startActivity(
            Intent(this, AudioPlayerActivity::class.java)
                .setType(current.mimeType.value)
                .putExtra(AudioPlayerIntents.EXTRA_SESSION_ID, sessionId)
                .apply { extraPath = current.path }
        )
    }

    // ------------------------------------------------------------------- misc

    private fun openLibrary(
        mode: String,
        group: String? = null,
        sort: String? = null,
        query: String? = null
    ) {
        startActivity(
            MusicLibraryIntents.create(
                context = this,
                mode = mode,
                group = group,
                sort = sort,
                query = query
            )
        )
    }

    private fun roundedRect(color: Int, radiusDp: Int = 6): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(color)
        }

    private fun themeColor(attrRes: Int): Int {
        val typed = obtainStyledAttributes(intArrayOf(attrRes))
        return try {
            typed.getColor(0, 0)
        } finally {
            typed.recycle()
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val TICKER_INTERVAL_MS = 700L
        val PLAYLIST_TILE_COLOR: Int = 0xFF6FA8C8.toInt()
    }
}
