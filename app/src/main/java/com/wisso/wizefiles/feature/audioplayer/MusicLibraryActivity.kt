// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.audioplayer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.database.ContentObserver
import android.media.MediaMetadataRetriever
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.TextUtils
import android.text.format.DateUtils
import android.util.Size
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.PopupMenu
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
        val dateAddedSec: Long = 0,
        val albumId: Long = 0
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
        data class Group(
            val key: String,
            val title: String,
            val subtitle: String,
            val artworkAlbumId: Long = 0,
            val artworkPath: String? = null
        ) : LibraryRow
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
    private lateinit var bgImageView: ImageView
    private lateinit var bannerContainer: FrameLayout
    private lateinit var bannerImageView: ImageView
    private lateinit var bannerTitleView: TextView
    private lateinit var bannerSubtitleView: TextView
    private lateinit var miniBar: LinearLayout
    private lateinit var miniThumbView: ImageView
    private lateinit var miniTitleView: TextView
    private lateinit var miniSubtitleView: TextView
    private lateinit var miniPlayPauseButton: ImageButton
    private var ambientArtPath: String? = null
    private var bannerArtKey: String? = null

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
        supportActionBar?.hide()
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

        val frameRoot = FrameLayout(this).apply {
            fitsSystemWindows = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.parseColor("#3A1745"),
                    Color.parseColor("#1D1128"),
                    Color.parseColor("#120B18")
                )
            )
        }
        bgImageView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            isVisible = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRenderEffect(
                    RenderEffect.createBlurEffect(
                        dp(24).toFloat(),
                        dp(24).toFloat(),
                        Shader.TileMode.CLAMP
                    )
                )
            }
        }
        frameRoot.addView(
            bgImageView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        val bgOverlay = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.parseColor("#4D120B18"),
                    Color.parseColor("#80120B18"),
                    Color.parseColor("#D90D0812")
                )
            )
        }
        frameRoot.addView(
            bgOverlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        }
        frameRoot.addView(
            root,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(10), dp(8), dp(2))
        }
        val topBackButton = ImageButton(this).apply {
            setImageResource(R.drawable.ic_player_arrow_24dp)
            setColorFilter(Color.WHITE)
            background = null
            contentDescription = getString(R.string.music_library_back)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener { finish() }
        }
        topBar.addView(
            topBackButton,
            LinearLayout.LayoutParams(dp(48), dp(48))
        )
        val topTitle = TextView(this).apply {
            text = getString(R.string.music_library_title)
            textSize = 21f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        topBar.addView(
            topTitle,
            LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            ).apply { marginStart = dp(2) }
        )
        val topMoreButton = ImageButton(this).apply {
            setImageResource(R.drawable.ic_player_more_24dp)
            setColorFilter(Color.WHITE)
            background = null
            contentDescription = getString(R.string.audio_player_more_options)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener { anchor ->
                val popup = PopupMenu(this@MusicLibraryActivity, anchor)
                popup.menuInflater.inflate(R.menu.menu_music_library, popup.menu)
                popup.setOnMenuItemClickListener { item -> onOptionsItemSelected(item) }
                popup.show()
            }
        }
        topBar.addView(
            topMoreButton,
            LinearLayout.LayoutParams(dp(48), dp(48))
        )
        root.addView(topBar)

        val chipsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), dp(8), dp(12), dp(6))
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
                textSize = 13.5f
                gravity = Gravity.CENTER
                setPadding(dp(15), dp(7), dp(15), dp(7))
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
            textSize = 14f
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#9A8BB5"))
            background = null
            setPadding(dp(4), dp(8), dp(12), dp(8))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(text: Editable?) {
                    searchQuery = text?.toString().orEmpty().trim()
                    updateContent()
                }
            })
        }
        val searchBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(Color.parseColor("#33FFFFFF"))
                setStroke(dp(1), Color.parseColor("#4DFFFFFF"))
            }
            setPadding(dp(14), 0, dp(6), 0)
        }
        val searchIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_search_control_normal_24dp)
            setColorFilter(Color.parseColor("#C9BCE8"))
        }
        searchBar.addView(
            searchIcon,
            LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(8) }
        )
        searchBar.addView(
            searchEditText,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        root.addView(
            searchBar,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(16), dp(4), dp(16), dp(2)) }
        )

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(4))
        }
        backView = TextView(this).apply {
            text = "← ${getString(R.string.music_library_back)}"
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(Color.parseColor("#E9E2F7"))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#30FFFFFF"))
            }
            setPadding(dp(12), dp(7), dp(14), dp(7))
            isVisible = false
            setOnClickListener {
                groupFilterKey = null
                updateContent()
            }
        }
        headerView = TextView(this).apply {
            textSize = 20f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        headerRow.addView(
            backView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(10) }
        )
        headerRow.addView(
            headerView,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        root.addView(headerRow)

        bannerContainer = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#2A1A38"))
            }
            isVisible = false
        }
        bannerImageView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        bannerContainer.addView(
            bannerImageView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        val bannerShade = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.parseColor("#00120B18"),
                    Color.parseColor("#E6120B18")
                )
            )
        }
        bannerContainer.addView(
            bannerShade,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        val bannerTexts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            setPadding(dp(16), dp(16), dp(16), dp(14))
        }
        bannerTitleView = TextView(this).apply {
            textSize = 23f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        bannerSubtitleView = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#D8CBEA"))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        bannerTexts.addView(bannerTitleView)
        bannerTexts.addView(bannerSubtitleView)
        bannerContainer.addView(
            bannerTexts,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        root.addView(
            bannerContainer,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(172)
            ).apply { setMargins(dp(16), dp(4), dp(16), dp(2)) }
        )

        statusView = TextView(this).apply {
            textSize = 12.5f
            setTextColor(Color.parseColor("#A79BC4"))
            setPadding(dp(16), dp(6), dp(16), dp(2))
        }
        root.addView(statusView)

        grantButton = Button(this).apply {
            text = getString(R.string.music_library_grant_permission)
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(22).toFloat()
                setColor(Color.parseColor("#8E24AA"))
            }
            setPadding(dp(18), dp(10), dp(18), dp(10))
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
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(22).toFloat()
                setColor(Color.parseColor("#8E24AA"))
            }
            setPadding(dp(18), dp(10), dp(18), dp(10))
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

        miniBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(Color.parseColor("#E61D1226"))
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
            setPadding(dp(12), dp(8), dp(8), dp(8))
            isVisible = false
            setOnClickListener { openCurrentPlayer() }
        }
        miniThumbView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#3A2A4D"))
            }
        }
        miniBar.addView(
            miniThumbView,
            LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(12) }
        )
        val miniTexts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        miniTitleView = TextView(this).apply {
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        miniSubtitleView = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.parseColor("#B7A8D4"))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        miniTexts.addView(miniTitleView)
        miniTexts.addView(miniSubtitleView)
        miniBar.addView(
            miniTexts,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        miniPlayPauseButton = ImageButton(this).apply {
            setImageResource(R.drawable.ic_audio_play_24dp)
            setColorFilter(Color.WHITE)
            background = null
            contentDescription = getString(R.string.audio_player_play)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener {
                musicController.togglePlayPause()
                postDelayed({ refreshNowPlayingUi() }, 300)
            }
        }
        miniBar.addView(
            miniPlayPauseButton,
            LinearLayout.LayoutParams(dp(44), dp(44))
        )
        val miniNextButton = ImageButton(this).apply {
            setImageResource(R.drawable.ic_audio_next_24dp)
            setColorFilter(Color.WHITE)
            background = null
            contentDescription = getString(R.string.audio_player_next)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener {
                musicController.next()
                postDelayed({ refreshNowPlayingUi() }, 400)
            }
        }
        miniBar.addView(
            miniNextButton,
            LinearLayout.LayoutParams(dp(44), dp(44))
        )
        root.addView(
            miniBar,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        )

        setContentView(frameRoot)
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
        refreshNowPlayingUi()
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
                    setColor(Color.parseColor("#2BFFFFFF"))
                    setStroke(dp(1), Color.parseColor("#4DFFFFFF"))
                }
            }
            chip.setTextColor(
                if (active) onPrimary else Color.parseColor("#E6DEF2")
            )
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
        updateBanner()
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

    private fun updateBanner() {
        if (!::bannerContainer.isInitialized) return
        val filter = groupFilterKey
        if (filter == null) {
            bannerContainer.isVisible = false
            return
        }
        bannerTitleView.text = currentHeaderText()
        val songs = if (mode == LibraryMode.VIDEOS) emptyList() else filteredSongs(filter)
        bannerSubtitleView.text = if (mode == LibraryMode.VIDEOS) {
            getString(R.string.music_library_videos_count, filteredVideos(filter).size)
        } else {
            groupSubtitle(songs)
        }
        val first = songs.firstOrNull()
        val artKey = first?.filePath
        if (artKey != bannerArtKey) {
            bannerArtKey = artKey
            val art = first?.let { loadAlbumArt(it.albumId, it.filePath, 512) }
            if (art != null) {
                bannerImageView.setImageBitmap(art)
                bannerImageView.isVisible = true
            } else {
                bannerImageView.setImageBitmap(null)
                bannerImageView.isVisible = false
            }
        }
        bannerContainer.isVisible = true
    }

    private fun loadAlbumArt(albumId: Long, fallbackPath: String?, sizeDp: Int): Bitmap? {
        val sizePx = dp(sizeDp).coerceAtLeast(1)
        if (albumId > 0) {
            val loaded = runCatching {
                val uri = MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI
                    .buildUpon()
                    .appendPath(albumId.toString())
                    .build()
                contentResolver.loadThumbnail(uri, Size(sizePx, sizePx), null)
            }.getOrNull()
            if (loaded != null) return loaded
        }
        if (!fallbackPath.isNullOrBlank()) {
            val decoded = runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(fallbackPath)
                    val bytes = retriever.embeddedPicture
                    if (bytes == null) {
                        null
                    } else {
                        BitmapFactory.decodeByteArray(
                            bytes, 0, bytes.size,
                            BitmapFactory.Options().apply { inSampleSize = 4 }
                        )
                    }
                } finally {
                    runCatching { retriever.release() }
                }
            }.getOrNull()
            if (decoded != null) {
                return Bitmap.createScaledBitmap(decoded, sizePx, sizePx, true)
            }
        }
        return null
    }

    private fun trackFormatLabel(track: LibraryTrack): String {
        val mime = track.mimeType.lowercase()
        val ext = File(track.filePath).extension.uppercase()
        return when {
            mime.contains("flac") -> "FLAC"
            mime.contains("mpeg") || mime.contains("mp3") -> "MP3"
            mime.contains("mp4") || mime.contains("m4a") || mime.contains("aac") -> "AAC"
            mime.contains("ogg") || mime.contains("opus") -> "OGG"
            mime.contains("wav") -> "WAV"
            mime.contains("amr") -> "AMR"
            mime.contains("3gpp") -> "3GP"
            mime.contains("webm") -> "WEBM"
            ext.length in 2..5 -> ext
            else -> ""
        }
    }

    private fun currentSessionPath(): String? {
        val sessionId = AudioPlaybackRuntimeStore.activeSessionId() ?: return null
        val session = AudioPlaybackSessionStore.get(sessionId) ?: return null
        if (session.items.isEmpty()) return null
        val index = if (::musicController.isInitialized) {
            musicController.currentSourceIndex().coerceIn(session.items.indices)
        } else {
            session.initialIndex.coerceIn(session.items.indices)
        }
        return session.items[index].path.rawPath
    }

    private fun refreshNowPlayingUi() {
        if (!::miniBar.isInitialized || !::musicController.isInitialized) return
        val path = currentSessionPath()
        val hasSession = path != null && musicController.mediaItemCount() > 0
        miniBar.isVisible = hasSession
        if (!hasSession) {
            ambientArtPath = null
            bgImageView.isVisible = false
            return
        }
        val metadata = runCatching { musicController.currentMediaMetadata() }.getOrNull()
        val safePath = path!!
        miniTitleView.text =
            metadata?.title?.toString()?.takeIf { it.isNotBlank() } ?: File(safePath).name
        miniSubtitleView.text =
            metadata?.artist?.toString()?.takeIf { it.isNotBlank() }
                ?: File(safePath).parentFile?.name.orEmpty()
        miniPlayPauseButton.setImageResource(
            if (musicController.isPlaying()) {
                R.drawable.ic_audio_pause_24dp
            } else {
                R.drawable.ic_audio_play_24dp
            }
        )
        loadNowPlayingArtwork(safePath)
    }

    private fun loadNowPlayingArtwork(path: String) {
        if (ambientArtPath == path) return
        ambientArtPath = path
        miniThumbView.setImageBitmap(null)
        lifecycleScope.launch(Dispatchers.IO) {
            val track = tracksByPath[path]
                ?: allTracks.firstOrNull { it.filePath == path }
            val bmp = track?.let { loadAlbumArt(it.albumId, it.filePath, 360) }
                ?: loadAlbumArt(0, path, 360)
            withContext(Dispatchers.Main) {
                if (ambientArtPath != path) return@withContext
                if (bmp != null) {
                    miniThumbView.setImageBitmap(bmp)
                    bgImageView.setImageBitmap(bmp)
                    bgImageView.isVisible = true
                } else {
                    bgImageView.isVisible = false
                }
            }
        }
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
        .map { (key, list) ->
            val first = list.firstOrNull()
            LibraryRow.Group(
                key,
                titleOf(key),
                groupSubtitle(list),
                first?.albumId ?: 0L,
                first?.filePath
            )
        }

    private fun playlistRows(): List<LibraryRow> {
        val rows = mutableListOf<LibraryRow>()
        val favorites = playlistSongs(FAVORITES_KEY)
        rows += LibraryRow.Group(
            FAVORITES_KEY,
            getString(R.string.music_library_favorites),
            groupSubtitle(favorites),
            favorites.firstOrNull()?.albumId ?: 0L,
            favorites.firstOrNull()?.filePath
        )
        val recent = playlistSongs(RECENT_KEY)
        rows += LibraryRow.Group(
            RECENT_KEY,
            getString(R.string.music_library_recent),
            groupSubtitle(recent),
            recent.firstOrNull()?.albumId ?: 0L,
            recent.firstOrNull()?.filePath
        )
        PlaylistStore.names(this).forEach { name ->
            val songs = playlistSongs(name)
            rows += LibraryRow.Group(
                name,
                name,
                groupSubtitle(songs),
                songs.firstOrNull()?.albumId ?: 0L,
                songs.firstOrNull()?.filePath
            )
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

    private fun songSubtitle(track: LibraryTrack): String =
        "${artistKey(track)} • ${albumKey(track)}"

    private fun formatDurationMs(durationMs: Long): String =
        DateUtils.formatElapsedTime(durationMs.coerceAtLeast(0L) / 1000)

    private fun onRowClicked(row: LibraryRow) {
        when (row) {
            is LibraryRow.Song -> {
                playSongs(adapter.currentSongs(), row.track)
                if (::miniBar.isInitialized) {
                    miniBar.postDelayed({ refreshNowPlayingUi() }, 450)
                }
            }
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
                MediaStore.Audio.Media.ALBUM_ID,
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
                val albumIdColumn =
                    cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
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
                        albumId = cursor.getLong(albumIdColumn),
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
        private var playingPath: String? = null

        fun submit(newRows: List<LibraryRow>) {
            rows = newRows
            playingPath = runCatching { currentSessionPath() }.getOrNull()
            notifyDataSetChanged()
        }

        fun currentSongs(): List<LibraryTrack> =
            rows.filterIsInstance<LibraryRow.Song>().map { it.track }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowViewHolder {
            val row = LinearLayout(this@MusicLibraryActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(8), dp(14), dp(8))
                val typedValue = android.util.TypedValue()
                if (
                    context.theme.resolveAttribute(
                        android.R.attr.selectableItemBackgroundBorderless,
                        typedValue,
                        true
                    ) && typedValue.resourceId != 0
                ) {
                    setBackgroundResource(typedValue.resourceId)
                }
            }
            val numberView = TextView(this@MusicLibraryActivity).apply {
                gravity = Gravity.CENTER
                textSize = 12f
                setTextColor(Color.parseColor("#9A8BB5"))
                isVisible = false
            }
            row.addView(
                numberView,
                LinearLayout.LayoutParams(dp(26), LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { marginEnd = dp(4) }
            )
            val avatarBox = FrameLayout(this@MusicLibraryActivity)
            val avatar = TextView(this@MusicLibraryActivity).apply {
                gravity = Gravity.CENTER
                textSize = 17f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(Color.WHITE)
            }
            avatarBox.addView(
                avatar,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
            val coverView = ImageView(this@MusicLibraryActivity).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: android.graphics.Outline) {
                        outline.setRoundRect(
                            0, 0, view.width, view.height, dp(12).toFloat()
                        )
                    }
                }
                isVisible = false
            }
            avatarBox.addView(
                coverView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
            val avatarSize = dp(46)
            row.addView(
                avatarBox,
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
                textSize = 12.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            texts.addView(titleView)
            texts.addView(subtitleView)
            row.addView(
                texts,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            val metaView = TextView(this@MusicLibraryActivity).apply {
                textSize = 11.5f
                gravity = Gravity.END
                setTextColor(Color.parseColor("#B7A8D4"))
                maxLines = 1
            }
            row.addView(
                metaView,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(8) }
            )
            return RowViewHolder(
                row, avatar, coverView, numberView, titleView, subtitleView, metaView
            )
        }

        override fun getItemCount(): Int = rows.size

        override fun onBindViewHolder(holder: RowViewHolder, position: Int) {
            val row = rows[position]
            holder.bind(row, position)
            holder.itemView.setOnClickListener { onRowClicked(row) }
            holder.itemView.setOnLongClickListener { onRowLongClicked(row) }
        }

        inner class RowViewHolder(
            itemView: View,
            private val avatarView: TextView,
            private val coverView: ImageView,
            private val numberView: TextView,
            private val titleView: TextView,
            private val subtitleView: TextView,
            private val metaView: TextView
        ) : RecyclerView.ViewHolder(itemView) {

            fun bind(row: LibraryRow, position: Int) {
                val title: String
                val subtitle: String
                var meta = ""
                var showNumber = false
                var playing = false
                var art: Bitmap? = null
                when (row) {
                    is LibraryRow.Song -> {
                        title = row.track.title
                        subtitle = songSubtitle(row.track)
                        showNumber = groupFilterKey != null || mode == LibraryMode.TRACKS
                        playing = playingPath != null &&
                            playingPath == row.track.filePath
                        val duration = if (row.track.durationMs > 0) {
                            formatDurationMs(row.track.durationMs)
                        } else {
                            ""
                        }
                        val format = trackFormatLabel(row.track)
                        meta = listOf(duration, format)
                            .filter { it.isNotBlank() }
                            .joinToString(" | ")
                        art = loadAlbumArt(row.track.albumId, row.track.filePath, 46)
                    }

                    is LibraryRow.Video -> {
                        title = row.video.title
                        subtitle = videoSubtitle(row.video)
                        meta = if (row.video.durationMs > 0) {
                            formatDurationMs(row.video.durationMs)
                        } else {
                            ""
                        }
                    }

                    is LibraryRow.Group -> {
                        title = row.title
                        subtitle = row.subtitle
                        meta = "\u203A"
                        art = loadAlbumArt(row.artworkAlbumId, row.artworkPath, 46)
                    }
                }
                titleView.text = title
                subtitleView.text = subtitle
                metaView.text = meta
                metaView.textSize = if (row is LibraryRow.Group) 20f else 11.5f
                numberView.isVisible = showNumber
                if (showNumber) numberView.text = (position + 1).toString()
                val accent = Color.parseColor("#CE93D8")
                titleView.setTextColor(if (playing) accent else Color.WHITE)
                titleView.setTypeface(
                    titleView.typeface,
                    if (playing) {
                        android.graphics.Typeface.BOLD
                    } else {
                        android.graphics.Typeface.NORMAL
                    }
                )
                subtitleView.setTextColor(
                    Color.parseColor(if (playing) "#CE93D8" else "#B7A8D4")
                )
                metaView.setTextColor(
                    Color.parseColor(if (playing) "#CE93D8" else "#B7A8D4")
                )
                avatarView.text = title.trim().firstOrNull()
                    ?.toString()?.uppercase().orEmpty()
                val hue = Math.floorMod(title.hashCode(), 360).toFloat()
                avatarView.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(12).toFloat()
                    setColor(Color.HSVToColor(floatArrayOf(hue, 0.45f, 0.72f)))
                    if (playing) setStroke(dp(2), accent)
                }
                if (art != null) {
                    coverView.setImageBitmap(art)
                    coverView.isVisible = true
                } else {
                    coverView.setImageBitmap(null)
                    coverView.isVisible = false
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
