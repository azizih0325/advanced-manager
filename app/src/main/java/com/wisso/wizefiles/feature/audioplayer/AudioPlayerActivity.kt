// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.audioplayer
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.Window
import android.view.View
import android.widget.ImageButton
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.PopupMenu
import android.widget.Toast
import android.provider.MediaStore
import com.google.android.material.bottomsheet.BottomSheetDialog

import android.app.Dialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Looper
import android.text.format.DateUtils
import android.view.Menu
import android.view.MenuItem
import android.widget.SeekBar
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.viewpager2.widget.ViewPager2
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.wisso.wizefiles.R
import com.wisso.wizefiles.core.app.BaseThemedActivity
import com.wisso.wizefiles.core.files.model.loadFileItem
import com.wisso.wizefiles.core.files.provider.legacy.fileProviderUri
import com.wisso.wizefiles.databinding.ActivityAudioPlayerBinding
import com.wisso.wizefiles.feature.details.FilePropertiesDialogFragment
import com.wisso.wizefiles.feature.filebrowser.EXTRA_EXTERNAL_DISPLAY_NAME
import com.wisso.wizefiles.feature.playback.AudioFxDialog
import com.wisso.wizefiles.storage.path.toLegacyPathOrNull
import com.wisso.wizefiles.util.createSendStreamIntent
import com.wisso.wizefiles.util.createViewIntent
import com.wisso.wizefiles.util.extraPath
import com.wisso.wizefiles.util.showToast
import com.wisso.wizefiles.util.startActivitySafe
import com.wisso.wizefiles.util.withChooser
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@UnstableApi
class AudioPlayerActivity : BaseThemedActivity() {
    private lateinit var binding: ActivityAudioPlayerBinding
    private lateinit var items: MutableList<AudioPlaybackItem>
    private lateinit var artworkAdapter: AudioArtworkPagerAdapter
    private lateinit var sessionId: String
    private lateinit var playbackController: AudioPlaybackController
    private var currentIndex = 0
    private var controllerReady = false
    private var userSeeking = false
    private var userAdjustingVolume = false
    private val progressHandler = Handler(Looper.getMainLooper())
    private val sleepTimerRunnable = Runnable {
        playbackController.pause()
        if (!isFinishing) showToast(R.string.audio_player_sleep_done)
    }
    private var sleepTimerEndAtMillis = 0L
    private var abStartMs = -1L
    private var abEndMs = -1L
    // Combined repeat / AB-loop mode for the single repeat button:
    // 0 = off, 1 = repeat all, 2 = repeat one, 3 = AB loop.
    private var loopMode = 0
    private var loopModeInitialized = false

    private val sensorManager: SensorManager by lazy {
        getSystemService(SENSOR_SERVICE) as SensorManager
    }
    private var lastShakeAtMillis = 0L
    private var currentVolumeRatio = 1f
    private val pageDots = mutableListOf<android.widget.ImageView>()
    private var dotsInitialized = false
    private var fadeRunnable: Runnable? = null

    private val shakeListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (!MusicPlayerSettingsStore.shakeToNext(this@AudioPlayerActivity)) return
            val now = System.currentTimeMillis()
            if (now - lastShakeAtMillis < 1500L) return
            val x = event.values[0]
            val y = event.values[1]
            val z = event.values[2]
            val acceleration = kotlin.math.sqrt(x * x + y * y + z * z)
            val sensitivity =
                MusicPlayerSettingsStore.shakeSensitivity(this@AudioPlayerActivity)
            if (acceleration > 30f - sensitivity * 1.2f) {
                lastShakeAtMillis = now
                playbackController.next()
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private fun fadeVolumeTo(target: Float, onDone: () -> Unit) {
        fadeRunnable?.let { progressHandler.removeCallbacks(it) }
        val from = currentVolumeRatio
        var step = 0
        val steps = 12
        val runnable = object : Runnable {
            override fun run() {
                step++
                val value = from + (target - from) * (step.toFloat() / steps)
                currentVolumeRatio = value
                playbackController.setVolumeRatio(value)
                if (step < steps) {
                    progressHandler.postDelayed(this, 50L)
                } else {
                    currentVolumeRatio = target
                    onDone()
                }
            }
        }
        fadeRunnable = runnable
        progressHandler.post(runnable)
    }

    private fun lockClockSuffix(): String = when (
        MusicPlayerSettingsStore.lockTimeFormat(this)
    ) {
        1 -> " • " + java.text.DateFormat.getTimeInstance(
            java.text.DateFormat.SHORT
        ).format(java.util.Date())

        2 -> " • " + java.text.SimpleDateFormat(
            "HH:mm",
            java.util.Locale.getDefault()
        ).format(java.util.Date())

        else -> ""
    }

    private val progressTicker = object : Runnable {
        override fun run() {
            updateProgress()
            progressHandler.postDelayed(this, PROGRESS_UPDATE_INTERVAL_MS)
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            updatePlaybackUi()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            abStartMs = -1L
            abEndMs = -1L
            if (loopMode == 3) loopMode = 0
            updateTransportModesUi()
            val sourceIndex = mediaItem?.mediaId?.toIntOrNull() ?: return
            selectSource(sourceIndex)
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            updateMetadata(mediaMetadata)
        }

        override fun onPlayerError(error: PlaybackException) {
            binding.bufferingProgress.isVisible = false
            binding.statusText.setText(R.string.audio_player_failed)
            binding.statusText.isVisible = true
            showToast(R.string.audio_player_failed)
        }
    }

    private val currentItem: AudioPlaybackItem
        get() = items[currentIndex]

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val launch = resolveLaunch() ?: run {
            finish()
            return
        }
        sessionId = launch.first
        items = launch.second.items.toMutableList()
        currentIndex = savedInstanceState?.getInt(STATE_INDEX)
            ?.coerceIn(items.indices)
            ?: launch.second.initialIndex.coerceIn(items.indices)

        binding = ActivityAudioPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MusicBackgrounds.applyTo(this, binding.playerBgImage, binding.playerBgOverlay)
        applySystemBarInsets()

        artworkAdapter = AudioArtworkPagerAdapter(items)
        binding.artworkPager.adapter = artworkAdapter
        binding.artworkPager.setCurrentItem(currentIndex, false)
        binding.artworkPager.registerOnPageChangeCallback(
            object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    if (position !in items.indices) return
                    currentIndex = position
                    updateItemFallbackUi()
                    if (
                        controllerReady &&
                        playbackController.currentSourceIndex() != position
                    ) {
                        playbackController.playSourceIndex(position)
                    }
                }
            }
        )

        binding.backButton.setOnClickListener { navigateBackToLibrary() }
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    navigateBackToLibrary()
                }
            }
        )
        binding.moreButton.setOnClickListener { showMoreDialog() }
        binding.eqButton.setOnClickListener { showAudioFx(AudioFxDialog.TAB_EQ) }
        binding.pitchButton.setOnClickListener { showAudioFx(AudioFxDialog.TAB_PITCH) }
        setupPageDots()
        sizeArtworkContainer()

        binding.previousButton.setOnClickListener { playbackController.previous() }
        binding.playPauseButton.setOnClickListener {
            if (MusicPlayerSettingsStore.fadeOnPlayPause(this)) {
                if (playbackController.isPlaying()) {
                    fadeVolumeTo(0f) {
                        playbackController.pause()
                        currentVolumeRatio = 1f
                        playbackController.setVolumeRatio(1f)
                    }
                } else {
                    currentVolumeRatio = 0f
                    playbackController.setVolumeRatio(0f)
                    playbackController.play()
                    fadeVolumeTo(1f) {}
                }
            } else {
                playbackController.togglePlayPause()
            }
        }
        binding.nextButton.setOnClickListener { playbackController.next() }
        binding.seekBackwardButton.setOnClickListener {
            val stepMs = MusicPlayerSettingsStore.seekStepSeconds(this) * 1000L
            playbackController.seekBy(-stepMs)
        }
        binding.seekForwardButton.setOnClickListener {
            val stepMs = MusicPlayerSettingsStore.seekStepSeconds(this) * 1000L
            playbackController.seekBy(stepMs)
        }
        binding.repeatButton.setOnClickListener { cycleRepeatMode() }
        binding.effectsButton.setOnClickListener { showAudioFx(AudioFxDialog.TAB_EFFECTS) }
        binding.queueButton.setOnClickListener { showQueueDialog() }
        binding.favoriteButton.setOnClickListener { toggleFavorite() }
        binding.dislikeButton.setOnClickListener { playbackController.next() }
        binding.sleepButton.setOnClickListener { showSleepTimerDialog() }
        binding.shuffleButton.setOnClickListener {
            playbackController.setShuffleEnabled(!playbackController.isShuffleEnabled())
            updateTransportModesUi()
        }
        binding.volumeSeekBar.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    binding.volumePercentText.text = "$progress%"
                    if (fromUser && controllerReady) {
                        playbackController.setVolumeRatio(progress / 100f)
                    }
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) {
                    userAdjustingVolume = true
                }

                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    userAdjustingVolume = false
                }
            }
        )
        binding.seekBar.onScrubListener = { fraction, finished ->
            val duration = playbackController.duration().coerceAtLeast(0L)
            if (finished) {
                userSeeking = false
                playbackController.seekTo((fraction * duration).toLong())
                updateProgress()
            } else {
                userSeeking = true
                binding.elapsedText.text =
                    formatDuration((fraction * duration).toLong()) + lockClockSuffix()
            }
        }

        updateItemFallbackUi()
        playbackController = AudioPlaybackController(this)
        playbackController.connect(
            onReady = {
                controllerReady = true
                playbackController.addListener(playerListener)
                playbackController.loadSession(sessionId, ::handleControllerError)
                if (MusicPlayerSettingsStore.repeatByDefault(this)) {
                    playbackController.setRepeatMode(Player.REPEAT_MODE_ALL)
                }
                updatePlaybackUi()
            },
            onError = ::handleControllerError
        )
    }

    override fun onStart() {
        super.onStart()
        progressHandler.removeCallbacks(progressTicker)
        progressHandler.post(progressTicker)
        sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sensor ->
            sensorManager.registerListener(
                shakeListener,
                sensor,
                SensorManager.SENSOR_DELAY_GAME
            )
        }
    }

    override fun onStop() {
        progressHandler.removeCallbacks(progressTicker)
        sensorManager.unregisterListener(shakeListener)
        super.onStop()
    }

    override fun onDestroy() {
        progressHandler.removeCallbacks(progressTicker)
        progressHandler.removeCallbacks(sleepTimerRunnable)
        fadeRunnable?.let { progressHandler.removeCallbacks(it) }
        if (::playbackController.isInitialized) {
            playbackController.removeListener(playerListener)
            playbackController.release()
        }
        if (::binding.isInitialized) {
            binding.artworkPager.adapter = null
            }
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(STATE_INDEX, currentIndex)
        super.onSaveInstanceState(outState)
    }

    /** Back from the player always lands on the music library first. */
    private fun navigateBackToLibrary() {
        startActivity(
            Intent(this, MusicLibraryActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
        )
        finish()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_audio_player, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        when (item.itemId) {
            android.R.id.home -> {
                navigateBackToLibrary()
                true
            }
            R.id.action_audio_share -> {
                shareCurrent()
                true
            }
            R.id.action_audio_set_ringtone -> {
                startActivity(
                    SetRingtoneActivity.createIntent(
                        this,
                        currentItem.path,
                        currentItem.mimeType,
                        currentItem.userFacingName
                    )
                )
                true
            }
            R.id.action_audio_properties -> {
                showProperties()
                true
            }
            R.id.action_audio_open_with -> {
                openExternally()
                true
            }
            R.id.action_audio_library -> {
                startActivity(Intent(this, MusicLibraryActivity::class.java))
                true
            }
            R.id.action_audio_stop -> {
                playbackController.stopPlayback(::handleControllerError)
                finish()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }

    private fun resolveLaunch(): Pair<String, AudioPlaybackSession>? {
        val requestedSessionId = intent.getStringExtra(AudioPlayerIntents.EXTRA_SESSION_ID)
            ?: AudioPlaybackRuntimeStore.activeSessionId()
        val existingSession = AudioPlaybackSessionStore.get(requestedSessionId)
        if (requestedSessionId != null && existingSession?.items?.isNotEmpty() == true) {
            return requestedSessionId to existingSession
        }
        val fallback = AudioPlayerIntents.fallbackItem(
            intent.extraPath,
            intent.type,
            intent.getStringExtra(EXTRA_EXTERNAL_DISPLAY_NAME)
        ) ?: return null
        val fallbackSessionId = AudioPlaybackSessionStore.create(listOf(fallback), fallback)
        val fallbackSession = AudioPlaybackSessionStore.get(fallbackSessionId) ?: return null
        return fallbackSessionId to fallbackSession
    }

    private fun selectSource(sourceIndex: Int) {
        if (sourceIndex !in items.indices) return
        currentIndex = sourceIndex
        updateDots()
        currentPathString()?.let { RecentTracksStore.record(this, it) }
        if (binding.artworkPager.currentItem != sourceIndex) {
            binding.artworkPager.setCurrentItem(sourceIndex, true)
        }
        updateItemFallbackUi()
    }

    private fun updatePlaybackUi() {
        if (!controllerReady) return
        val sourceIndex = playbackController.currentSourceIndex()
        if (sourceIndex in items.indices) selectSource(sourceIndex)
        val isPlaying = playbackController.isPlaying()
        binding.playPauseButton.setImageResource(
            if (isPlaying) R.drawable.ic_audio_pause_24dp else R.drawable.ic_audio_play_24dp
        )
        binding.playPauseButton.contentDescription = getString(
            if (isPlaying) R.string.audio_player_pause else R.string.audio_player_play
        )
        binding.ringsView.setPlaying(isPlaying)
        binding.previousButton.isEnabled = playbackController.hasPrevious()
        val showSkipButtons = MusicPlayerSettingsStore.showSkipButtons(this)
        binding.seekBackwardButton.isVisible = showSkipButtons
        binding.seekForwardButton.isVisible = showSkipButtons
        binding.nextButton.isEnabled = playbackController.hasNext()
        binding.bufferingProgress.isVisible =
            playbackController.playbackState() == Player.STATE_BUFFERING
        if (playbackController.playbackState() == Player.STATE_READY) {
            binding.statusText.isVisible = false
        }
        updateMetadata(playbackController.currentMediaMetadata())
        updateProgress()
        updateTransportModesUi()
    }

    /** Seeds the waveform seek bar for the current track and shows its format badge. */
    private fun updateTrackBadgeAndWaveform() {
        val pathString = currentItem.path.toLegacyPathOrNull()?.toString().orEmpty()
        binding.seekBar.setSeed(pathString.hashCode().toLong())
        val mime = currentItem.mimeType.toString().lowercase()
        val extension = pathString.substringAfterLast('.', "").uppercase()
        val label = when {
            mime.contains("flac") -> "FLAC"
            mime.contains("mpeg") || mime.contains("mp3") -> "MP3"
            mime.contains("mp4") || mime.contains("m4a") || mime.contains("aac") -> "AAC"
            mime.contains("ogg") || mime.contains("opus") -> "OGG"
            mime.contains("wav") -> "WAV"
            mime.contains("amr") -> "AMR"
            mime.contains("3gpp") -> "3GP"
            mime.contains("webm") -> "WEBM"
            extension.length in 2..5 -> extension
            else -> ""
        }
        binding.formatText.text = label
        binding.formatText.isVisible = label.isNotBlank()
    }

    private fun updateMetadata(metadata: MediaMetadata?) {
        val title = (
            metadata?.title?.toString()?.takeIf(String::isNotBlank)
                ?: metadata?.displayTitle?.toString()?.takeIf(String::isNotBlank)
            )
            ?: currentItem.userFacingName
        // The service appends the queue position ("3 of 25") to the artist so
        // the system media panel shows it; strip it here to keep the player
        // screen's artist line clean.
        val positionSuffix = " \u2022 " + getString(
            R.string.audio_player_position, currentIndex + 1, items.size
        )
        val artist = metadata?.artist?.toString()?.takeIf(String::isNotBlank)
            ?.removeSuffix(positionSuffix)
            ?.takeIf(String::isNotBlank)
        val album = metadata?.albumTitle?.toString()?.takeIf(String::isNotBlank)
        binding.titleText.text = listOfNotNull(
            artist,
            title.takeIf { it.isNotBlank() }
        ).joinToString(" - ").ifBlank { currentItem.userFacingName }
        binding.artistText.text = listOfNotNull(
            artist,
            album?.takeIf { it.isNotBlank() }
        ).joinToString(" - ")
            .ifBlank { getString(R.string.audio_player_unknown_artist) }
        binding.albumText.isVisible = false
        updateTrackBadgeAndWaveform()
        artworkAdapter.setArtwork(currentIndex, metadata?.artworkData)
    }

    private fun updateItemFallbackUi() {
        updateDots()
        binding.titleText.text = currentItem.userFacingName
        binding.artistText.setText(R.string.audio_player_unknown_artist)
        binding.albumText.isVisible = false
        binding.positionText.text = getString(
            R.string.audio_player_position,
            currentIndex + 1,
            items.size
        )
        updateTrackBadgeAndWaveform()
    }

    private fun updateProgress() {
        if (!controllerReady) return
        val duration = playbackController.duration()
        val position = playbackController.position().coerceIn(0L, duration.coerceAtLeast(0L))
        binding.seekBar.durationMs = duration
        binding.seekBar.isEnabled = duration > 0
        if (!userSeeking) {
            binding.seekBar.positionMs = position
            binding.elapsedText.text = formatDuration(position) + lockClockSuffix()
        }
        binding.durationText.text = formatDuration(duration)
        if (!userAdjustingVolume) {
            val volumePercent =
                Math.round(playbackController.volumeRatio().coerceIn(0f, 1f) * 100f)
            if (binding.volumeSeekBar.progress != volumePercent) {
                binding.volumeSeekBar.progress = volumePercent
            }
            binding.volumePercentText.text = "$volumePercent%"
        }
    }

    private fun currentPathString(): String? =
        try {
            currentItem.path.toLegacyPathOrNull()?.toString()
        } catch (_: RuntimeException) {
            null
        }

    private fun themeColor(attrRes: Int, fallback: Int): Int = runCatching {
        MaterialColors.getColor(binding.root, attrRes)
    }.getOrDefault(fallback)

    /**
     * Opens the tabbed EQ / Effects / Pitch dialog (full-screen) on the
     * requested tab. The panel used to be embedded at the bottom of this
     * page; it now opens from the dedicated EQ / Effects / Pitch buttons.
     */
    private fun showAudioFx(initialTab: Int) {
        AudioFxDialog.show(
            activity = this,
            getVolume = { playbackController.volumeRatio() },
            setVolume = { volume -> playbackController.setVolumeRatio(volume) },
            initialTab = initialTab,
            getPlaybackSpeed = { playbackController.playbackSpeed() },
            getPlaybackPitch = { playbackController.playbackPitch() },
            setPlaybackSpeedPitch = { speed, pitch ->
                playbackController.setSpeedAndPitch(speed, pitch)
                updateTransportModesUi()
            },
            onSettingsChanged = { playbackController.applyAudioFx() }
        )
    }

    private fun showMoreDialog() {
        val metadata = runCatching { playbackController.currentMediaMetadata() }
            .getOrNull()
        val titleText = listOfNotNull(
            metadata?.artist?.toString()?.takeIf { it.isNotBlank() },
            metadata?.title?.toString()?.takeIf { it.isNotBlank() }
                ?: metadata?.displayTitle?.toString()?.takeIf { it.isNotBlank() }
        ).joinToString(" - ").ifBlank { currentItem.userFacingName }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                this@AudioPlayerActivity.playerDp(16),
                this@AudioPlayerActivity.playerDp(16),
                this@AudioPlayerActivity.playerDp(16),
                this@AudioPlayerActivity.playerDp(14)
            )
        }

        var sheet: BottomSheetDialog? = null

        fun dismissSheet() {
            sheet?.dismiss()
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            borderlessRippleBackground()
            setOnClickListener {
                dismissSheet()
                showProperties()
            }
        }
        val infoIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_bs_info_circle_24dp)
            setColorFilter(Color.WHITE)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
        }
        header.addView(
            infoIcon,
            LinearLayout.LayoutParams(playerDp(24), playerDp(24))
        )
        val headerTitle = TextView(this).apply {
            text = titleText
            textSize = 16.5f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        header.addView(
            headerTitle,
            LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            ).apply { marginStart = playerDp(6) }
        )
        content.addView(
            header,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = playerDp(10) }
        )

        fun cell(iconRes: Int, label: String, action: () -> Unit): LinearLayout {
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(
                    0,
                    this@AudioPlayerActivity.playerDp(10),
                    0,
                    this@AudioPlayerActivity.playerDp(8)
                )
                isClickable = true
                borderlessRippleBackground()
                setOnClickListener { action() }
            }
            val icon = ImageView(this).apply {
                setImageResource(iconRes)
                setColorFilter(Color.WHITE)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
            }
            cell.addView(icon, LinearLayout.LayoutParams(playerDp(27), playerDp(27)))
            val text = TextView(this).apply {
                this.text = label
                textSize = 12f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            cell.addView(
                text,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = playerDp(5)
                    marginStart = playerDp(2)
                    marginEnd = playerDp(2)
                }
            )
            return cell
        }

        fun rowOf(vararg cells: LinearLayout) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            cells.forEach { item ->
                row.addView(
                    item,
                    LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        1f
                    )
                )
            }
            content.addView(
                row,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }

        rowOf(
            cell(
                R.drawable.ic_music_more_add_24dp,
                getString(R.string.audio_more_add_to)
            ) {
                dismissSheet()
                showAddToPlaylistDialog()
            },
            cell(
                R.drawable.ic_person_white_24dp,
                getString(R.string.music_library_artists)
            ) {
                dismissSheet()
                openLibraryMode("ARTISTS")
            },
            cell(
                R.drawable.ic_music_more_album_24dp,
                getString(R.string.music_library_albums)
            ) {
                dismissSheet()
                openLibraryMode("ALBUMS")
            }
        )
        rowOf(
            cell(
                R.drawable.ic_music_more_bell_24dp,
                getString(R.string.audio_more_ringtone)
            ) {
                dismissSheet()
                startActivity(
                    SetRingtoneActivity.createIntent(
                        this,
                        currentItem.path,
                        currentItem.mimeType,
                        currentItem.userFacingName
                    )
                )
            },
            cell(
                R.drawable.ic_share_control_normal_24dp,
                getString(R.string.audio_player_share)
            ) {
                dismissSheet()
                shareCurrent()
            },
            cell(
                R.drawable.ic_bs_trash_24dp,
                getString(R.string.delete)
            ) {
                dismissSheet()
                deleteCurrentTrack()
            }
        )
        rowOf(
            cell(
                R.drawable.ic_info_control_normal_24dp,
                getString(R.string.audio_player_properties)
            ) {
                dismissSheet()
                showProperties()
            },
            cell(
                R.drawable.ic_music_more_external_24dp,
                getString(R.string.audio_player_open_with)
            ) {
                dismissSheet()
                openExternally()
            }
        )
        rowOf(
            cell(
                R.drawable.ic_music_home_settings_24dp,
                getString(R.string.music_settings_title)
            ) {
                dismissSheet()
                startActivity(Intent(this, MusicSettingsActivity::class.java))
            }
        )

        sheet = showMusicSheet(content)
        sheet?.show()
    }

    private fun openLibraryMode(mode: String) {
        startActivity(MusicLibraryIntents.create(this, mode))
    }

    private fun showAddToPlaylistDialog() {
        val names = PlaylistStore.names(this)
        val options = names + getString(R.string.music_library_new_playlist)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.music_library_add_to_playlist)
            .setItems(options.toTypedArray()) { _, which ->
                if (which == names.size) {
                    promptNewPlaylistForTrack()
                } else {
                    addCurrentToPlaylist(names[which])
                }
            }
            .show()
    }

    private fun promptNewPlaylistForTrack() {
        val editText = android.widget.EditText(this).apply {
            hint = getString(R.string.music_library_playlist_name)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.music_library_new_playlist)
            .setView(editText)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val name = editText.text?.toString().orEmpty()
                if (PlaylistStore.create(this, name)) {
                    addCurrentToPlaylist(name)
                } else {
                    showToast(R.string.music_library_playlist_create_failed)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun addCurrentToPlaylist(name: String) {
        val path = currentTrackPathString()
        if (path != null && PlaylistStore.addTrack(this, name, path)) {
            Toast.makeText(
                this,
                getString(R.string.music_library_added, name),
                Toast.LENGTH_SHORT
            ).show()
        } else {
            showToast(R.string.audio_player_failed)
        }
    }

    private fun currentTrackPathString(): String? =
        currentItem.path.toLegacyPathOrNull()?.toString()

    private fun deleteCurrentTrack() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.delete)
            .setMessage(currentItem.userFacingName)
            .setPositiveButton(R.string.delete) { _, _ -> performDeleteCurrent() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun performDeleteCurrent() {
        val path = currentTrackPathString() ?: return
        Thread {
            val deletedViaStore = runCatching {
                contentResolver.delete(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    "${MediaStore.Audio.Media.DATA}=?",
                    arrayOf(path)
                ) > 0
            }.getOrDefault(false)
            if (!deletedViaStore) {
                runCatching { java.io.File(path).delete() }
            }
            if (FavoritesStore.contains(this, path)) {
                FavoritesStore.toggle(this, path)
            }
            runOnUiThread {
                Toast.makeText(this, R.string.audio_more_deleted, Toast.LENGTH_SHORT)
                    .show()
                finish()
            }
        }.start()
    }
    private fun setupPageDots() {
        if (dotsInitialized) return
        dotsInitialized = true
        val density = resources.displayMetrics.density
        repeat(3) {
            val dot = android.widget.ImageView(this).apply {
                setImageResource(R.drawable.ic_player_dot_24dp)
                scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            }
            binding.dotsContainer.addView(
                dot,
                android.widget.LinearLayout.LayoutParams(
                    (10 * density).toInt(),
                    (10 * density).toInt()
                ).apply {
                    marginStart = (4 * density).toInt()
                    marginEnd = (4 * density).toInt()
                }
            )
            pageDots += dot
        }
        updateDots()
    }

    private fun updateDots() {
        if (!dotsInitialized || pageDots.isEmpty()) return
        val total = items.size
        pageDots.forEachIndexed { index, dot ->
            val visible = when {
                total <= 1 -> index == 0
                total == 2 -> index < 2
                else -> true
            }
            dot.isVisible = visible
            val highlighted = when {
                total <= 1 -> index == 0
                total == 2 -> index == currentIndex.coerceIn(0, 1)
                else -> index == 1
            }
            dot.alpha = if (highlighted) 1f else 0.35f
        }
    }

    private fun sizeArtworkContainer() {
        // The artwork now flexes with layout weight (see
        // activity_audio_player.xml) so the transport row and every other
        // control stay on screen without scrolling on any display height.
        // No fixed height is applied at runtime anymore.
    }

    private fun updateTransportModesUi() {
        if (!::binding.isInitialized) return
        val white = android.graphics.Color.WHITE
        val dimWhite = 0x61FFFFFF.toInt()
        if (controllerReady && !loopModeInitialized) {
            loopMode = when (playbackController.repeatMode()) {
                Player.REPEAT_MODE_ALL -> 1
                Player.REPEAT_MODE_ONE -> 2
                else -> 0
            }
            loopModeInitialized = true
        }
        binding.repeatButton.setColorFilter(if (loopMode != 0) white else dimWhite)
        binding.repeatButton.setImageResource(
            if (loopMode == 3) R.drawable.ic_music_more_loop_24dp
            else R.drawable.ic_audio_repeat_24dp
        )
        binding.repeatButton.contentDescription = getString(
            when (loopMode) {
                1 -> R.string.audio_player_repeat_all
                2 -> R.string.audio_player_repeat_one
                3 -> R.string.audio_player_ab_loop
                else -> R.string.audio_player_repeat
            }
        )
        binding.shuffleButton.setColorFilter(
            if (controllerReady && playbackController.isShuffleEnabled()) white else dimWhite
        )
        binding.effectsButton.setColorFilter(white)
        binding.eqButton.setColorFilter(white)
        binding.queueButton.setColorFilter(white)
        binding.sleepButton.setColorFilter(
            if (sleepTimerEndAtMillis > System.currentTimeMillis()) white else dimWhite
        )
        val pitchActive = controllerReady && (
            kotlin.math.abs(playbackController.playbackSpeed() - 1f) > 0.001f ||
                kotlin.math.abs(playbackController.playbackPitch() - 1f) > 0.001f
            )
        binding.pitchButton.setColorFilter(if (pitchActive) white else dimWhite)
        val isFavorite = currentPathString()?.let { FavoritesStore.contains(this, it) } == true
        binding.favoriteButton.setImageResource(
            if (isFavorite) R.drawable.ic_audio_favorite_24dp
            else R.drawable.ic_audio_favorite_border_24dp
        )
        binding.favoriteButton.setColorFilter(
            if (isFavorite) android.graphics.Color.parseColor("#FF4081") else white
        )
    }
    private fun toggleFavorite() {
        val path = currentPathString() ?: run {
            showToast(R.string.audio_player_unavailable)
            return
        }
        val added = FavoritesStore.toggle(this, path)
        showToast(
            getString(
                if (added) R.string.audio_player_favorite_add
                else R.string.audio_player_favorite_remove
            )
        )
        updateTransportModesUi()
    }

    /** Cycles repeat-all -> repeat-one -> AB loop -> off for the combined loop button. */
    private fun cycleRepeatMode() {
        // One button cycles repeat-all -> repeat-one -> AB loop -> off;
        // reaching the AB state opens the A/B picker when no range is set.
        when (loopMode) {
            0 -> {
                loopMode = 1
                playbackController.setRepeatMode(Player.REPEAT_MODE_ALL)
                showToast(getString(R.string.audio_player_repeat_all))
            }
            1 -> {
                loopMode = 2
                playbackController.setRepeatMode(Player.REPEAT_MODE_ONE)
                showToast(getString(R.string.audio_player_repeat_one))
            }
            2 -> {
                loopMode = 3
                playbackController.setRepeatMode(Player.REPEAT_MODE_OFF)
                if (!(abStartMs >= 0L && abEndMs > abStartMs)) {
                    showAbLoopDialog()
                }
                showToast(getString(R.string.audio_player_ab_loop))
            }
            else -> {
                loopMode = 0
                playbackController.setRepeatMode(Player.REPEAT_MODE_OFF)
                abStartMs = -1L
                abEndMs = -1L
                playbackController.clearAbLoop()
                showToast(getString(R.string.audio_player_repeat_off))
            }
        }
        updateTransportModesUi()
    }

    private fun queueDp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    /** Short second line for a queue row: artist for the playing track, else format. */
    private fun queueSubtitle(item: AudioPlaybackItem, isCurrent: Boolean): String {
        if (isCurrent) {
            val artist = playbackController.currentMediaMetadata()?.artist?.toString()
            if (!artist.isNullOrBlank()) return artist
        }
        val extension = item.path.name.substringAfterLast('.', "").uppercase()
        if (extension.length in 2..5) return extension
        return item.mimeType.value.substringAfter('/').uppercase()
    }

    /**
     * Re-reads the queue from the session store after a service-side edit
     * (remove/move/clear) so the pager, dots and position all match the
     * rebuilt playlist. [items] is mutated in place because the artwork
     * adapter holds the same list reference.
     */
    private fun refreshQueueFromSession() {
        val session = AudioPlaybackSessionStore.get(sessionId) ?: return
        if (session.items.isEmpty()) return
        if (session.items.map { it.path } == items.map { it.path }) return
        items.clear()
        items.addAll(session.items)
        artworkAdapter.refreshDataSet()
        val sourceIndex = playbackController.currentSourceIndex()
        if (sourceIndex in items.indices) currentIndex = sourceIndex
        if (binding.artworkPager.currentItem != currentIndex) {
            binding.artworkPager.setCurrentItem(currentIndex, false)
        }
        updateDots()
        updateItemFallbackUi()
        updateTransportModesUi()
    }

    /**
     * Poweramp-style queue panel: full-screen dark screen with Now playing /
     * Queue tabs, numbered rows with drag handles, a highlighted playing row,
     * per-row remove buttons, and a Shuffle / Repeat / Clear bottom bar.
     * Edits go through the playback service, which rebuilds the playlist and
     * the stored session so every view stays in sync.
     */
    private fun showQueueDialog() {
        val accent = 0xFF00AAFF.toInt()
        val dimText = 0xFFB9BEC9.toInt()
        lateinit var dialog: Dialog

        fun dp(value: Int): Int = queueDp(value)
        fun roundedBg(color: Int): android.graphics.drawable.GradientDrawable =
            android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(color)
            }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF101116.toInt())
            fitsSystemWindows = true
        }

        // Header: close, centered title, overflow menu (shuffle / clear).
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(8), dp(6), dp(4))
        }
        val closeButton = ImageButton(this).apply {
            setImageResource(R.drawable.ic_back_white_24dp)
            setColorFilter(0xFFFFFFFF.toInt())
            background = null
            contentDescription = getString(R.string.audio_player_queue)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        closeButton.setOnClickListener { dialog.dismiss() }
        val headerTitle = TextView(this).apply {
            text = getString(R.string.audio_player_queue).uppercase()
            textSize = 20f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        val overflowButton = ImageButton(this).apply {
            setImageResource(R.drawable.ic_more_vertical_white_24dp)
            setColorFilter(0xFFFFFFFF.toInt())
            background = null
            contentDescription = getString(R.string.audio_player_more_options)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        header.addView(closeButton)
        header.addView(
            headerTitle,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        header.addView(overflowButton)
        root.addView(header)

        // Bottom-bar actions, defined before the overflow menu can fire.
        fun refreshBottomBar(
            shuffleIcon: ImageView,
            shuffleLabel: TextView,
            repeatIcon: ImageView,
            repeatLabel: TextView
        ) {
            val shuffleOn = playbackController.isShuffleEnabled()
            shuffleIcon.setColorFilter(if (shuffleOn) accent else dimText)
            shuffleLabel.setTextColor(if (shuffleOn) accent else dimText)
            val loopOn = loopMode != 0
            repeatIcon.setImageResource(
                if (loopMode == 3) R.drawable.ic_music_more_loop_24dp
                else R.drawable.ic_audio_repeat_24dp
            )
            repeatIcon.setColorFilter(if (loopOn) accent else dimText)
            repeatLabel.setTextColor(if (loopOn) accent else dimText)
        }
        var bottomRefs: Array<ImageView>? = null
        var bottomLabels: Array<TextView>? = null
        fun refreshBottom() {
            val refs = bottomRefs
            val labels = bottomLabels
            if (refs != null && labels != null) {
                refreshBottomBar(refs[0], labels[0], refs[1], labels[1])
            }
        }
        fun toggleShuffle() {
            playbackController.setShuffleEnabled(!playbackController.isShuffleEnabled())
            refreshBottom()
        }
        fun confirmClearQueue() {
            MaterialAlertDialogBuilder(this)
                .setMessage(R.string.audio_player_queue_clear_confirm)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.audio_player_queue_clear) { _, _ ->
                    playbackController.clearQueue(
                        onSuccess = {
                            refreshQueueFromSession()
                            refreshBottom()
                            showToast(R.string.audio_player_queue_clear)
                        },
                        onError = { refreshQueueFromSession() }
                    )
                }
                .show()
        }
        overflowButton.setOnClickListener { anchor ->
            val popup = PopupMenu(this, anchor)
            val shuffleItem = popup.menu.add(0, 1, 0, R.string.audio_player_shuffle)
            shuffleItem.isCheckable = true
            shuffleItem.isChecked = playbackController.isShuffleEnabled()
            popup.menu.add(0, 2, 1, R.string.audio_player_queue_clear)
            popup.setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    1 -> {
                        toggleShuffle()
                        true
                    }
                    2 -> {
                        confirmClearQueue()
                        true
                    }
                    else -> false
                }
            }
            popup.show()
        }

        // Tabs: Now playing / Queue.
        val tabsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBg(0xFF1A1C24.toInt())
            val margin = dp(16)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(margin, dp(6), margin, dp(10)) }
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        fun makeTab(labelRes: Int): TextView = TextView(this).apply {
            text = getString(labelRes)
            textSize = 15f
            gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val nowPlayingTab = makeTab(R.string.audio_player_now_playing)
        val queueTab = makeTab(R.string.audio_player_queue)
        tabsRow.addView(nowPlayingTab)
        tabsRow.addView(queueTab)
        root.addView(tabsRow)

        // Now playing pane.
        val nowPlayingContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(28), dp(24), dp(24))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        val nowArtwork = ImageView(this).apply {
            setImageResource(R.drawable.ic_audio_artwork_placeholder_24dp)
            background = roundedBg(0xFF1A1C24.toInt())
            setPadding(dp(48), dp(48), dp(48), dp(48))
            layoutParams = LinearLayout.LayoutParams(dp(180), dp(180))
        }
        val nowTitle = TextView(this).apply {
            textSize = 22f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            maxLines = 2
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(20) }
        }
        val nowArtist = TextView(this).apply {
            textSize = 16f
            setTextColor(dimText)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        val nowPosition = TextView(this).apply {
            textSize = 14f
            setTextColor(accent)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        val nowTransport = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
        }
        fun transportButton(iconRes: Int, description: String, sizeDp: Int): ImageButton =
            ImageButton(this).apply {
                setImageResource(iconRes)
                setColorFilter(0xFFFFFFFF.toInt())
                background = null
                contentDescription = description
                setPadding(dp(12), dp(12), dp(12), dp(12))
                layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
            }
        val nowPrevious = transportButton(
            R.drawable.ic_audio_previous_24dp, getString(R.string.audio_player_previous), 52
        )
        val nowPlayPause = transportButton(
            R.drawable.ic_audio_play_24dp, getString(R.string.audio_player_play), 64
        )
        val nowNext = transportButton(
            R.drawable.ic_audio_next_24dp, getString(R.string.audio_player_next), 52
        )
        nowPrevious.setOnClickListener { playbackController.previous() }
        nowNext.setOnClickListener { playbackController.next() }
        nowPlayPause.setOnClickListener {
            if (playbackController.isPlaying()) {
                playbackController.pause()
                nowPlayPause.setImageResource(R.drawable.ic_audio_play_24dp)
                nowPlayPause.contentDescription = getString(R.string.audio_player_play)
            } else {
                playbackController.play()
                nowPlayPause.setImageResource(R.drawable.ic_audio_pause_24dp)
                nowPlayPause.contentDescription = getString(R.string.audio_player_pause)
            }
        }
        nowTransport.addView(nowPrevious)
        nowTransport.addView(nowPlayPause)
        nowTransport.addView(nowNext)
        nowPlayingContainer.addView(nowArtwork)
        nowPlayingContainer.addView(nowTitle)
        nowPlayingContainer.addView(nowArtist)
        nowPlayingContainer.addView(nowPosition)
        nowPlayingContainer.addView(nowTransport)
        root.addView(nowPlayingContainer)

        // Queue pane with drag-to-reorder.
        var queueAdapter: QueueAdapter? = null
        val touchCallback = object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0
        ) {
            private var dragFrom = -1
            private var dragTo = -1

            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                val from = viewHolder.bindingAdapterPosition
                val to = target.bindingAdapterPosition
                if (from == RecyclerView.NO_POSITION) return false
                if (to == RecyclerView.NO_POSITION) return false
                if (dragFrom == -1) dragFrom = from
                dragTo = to
                val moved = items.removeAt(from)
                items.add(to, moved)
                queueAdapter?.notifyItemMoved(from, to)
                return true
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit

            override fun clearView(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder
            ) {
                super.clearView(recyclerView, viewHolder)
                val from = dragFrom
                val to = dragTo
                dragFrom = -1
                dragTo = -1
                if (from >= 0 && to >= 0 && from != to) {
                    playbackController.moveQueueItem(
                        from,
                        to,
                        onSuccess = {
                            refreshQueueFromSession()
                            queueAdapter?.notifyDataSetChanged()
                        },
                        onError = {
                            refreshQueueFromSession()
                            queueAdapter?.notifyDataSetChanged()
                        }
                    )
                }
            }
        }
        val touchHelper = ItemTouchHelper(touchCallback)
        val adapter = QueueAdapter(
            onPlay = { dialog.dismiss() },
            onDragStart = { holder -> touchHelper.startDrag(holder) },
            onDataChanged = { queueAdapter?.notifyDataSetChanged() }
        )
        queueAdapter = adapter
        val recyclerView = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@AudioPlayerActivity)
            this.adapter = adapter
            setBackgroundColor(0xFF101116.toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            setPadding(0, dp(4), 0, dp(4))
        }
        touchHelper.attachToRecyclerView(recyclerView)
        root.addView(recyclerView)

        fun selectTab(showQueue: Boolean) {
            nowPlayingTab.background =
                if (showQueue) null else roundedBg(accent)
            nowPlayingTab.setTextColor(
                if (showQueue) dimText else 0xFFFFFFFF.toInt()
            )
            queueTab.background =
                if (showQueue) roundedBg(accent) else null
            queueTab.setTextColor(
                if (showQueue) 0xFFFFFFFF.toInt() else dimText
            )
            nowPlayingContainer.isVisible = !showQueue
            recyclerView.isVisible = showQueue
        }
        nowPlayingTab.setOnClickListener { selectTab(false) }
        queueTab.setOnClickListener { selectTab(true) }

        // Bottom bar: Shuffle / Repeat / Clear.
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), dp(10), dp(16), dp(14))
            background = roundedBg(0xFF14161D.toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(12), dp(6), dp(12), dp(12)) }
        }
        fun bottomItem(
            iconRes: Int,
            labelRes: Int,
            onClick: () -> Unit
        ): Pair<LinearLayout, ImageView> {
            val icon = ImageView(this).apply {
                setImageResource(iconRes)
                isClickable = false
                isFocusable = false
                layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
            }
            val label = TextView(this).apply {
                text = getString(labelRes)
                textSize = 13f
                isClickable = false
                isFocusable = false
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
            }
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(8), dp(6), dp(8), dp(6))
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                )
                addView(icon)
                addView(label)
                setOnClickListener { onClick() }
            }
            return item to icon
        }
        val (shuffleItem, shuffleIcon) = bottomItem(
            R.drawable.ic_audio_shuffle_24dp, R.string.audio_player_shuffle
        ) { toggleShuffle() }
        val (repeatItem, repeatIcon) = bottomItem(
            R.drawable.ic_audio_repeat_24dp, R.string.audio_player_repeat
        ) {
            cycleRepeatMode()
            refreshBottom()
        }
        val (clearItem, clearIcon) = bottomItem(
            R.drawable.ic_close_white_24dp, R.string.audio_player_queue_clear
        ) { confirmClearQueue() }
        clearIcon.setColorFilter(dimText)
        bottomRefs = arrayOf(shuffleIcon, repeatIcon)
        bottomLabels = arrayOf(
            shuffleItem.getChildAt(1) as TextView,
            repeatItem.getChildAt(1) as TextView
        )
        bottomBar.addView(shuffleItem)
        bottomBar.addView(repeatItem)
        bottomBar.addView(clearItem)
        root.addView(bottomBar)

        // Now-playing snapshot.
        val metadata = playbackController.currentMediaMetadata()
        val metadataTitle = (metadata?.title ?: metadata?.displayTitle)?.toString()
            ?.takeIf { it.isNotBlank() }
        nowTitle.text = metadataTitle ?: currentItem.userFacingName
        nowArtist.text = metadata?.artist?.toString()?.takeIf { it.isNotBlank() }
            ?: getString(R.string.audio_player_unknown_artist)
        nowPosition.text = getString(
            R.string.audio_player_position, currentIndex + 1, items.size
        )
        if (playbackController.isPlaying()) {
            nowPlayPause.setImageResource(R.drawable.ic_audio_pause_24dp)
            nowPlayPause.contentDescription = getString(R.string.audio_player_pause)
        }

        dialog = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(root)
            setCanceledOnTouchOutside(true)
            window?.apply {
                setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setBackgroundDrawable(ColorDrawable(0xFF101116.toInt()))
            }
            show()
        }
        selectTab(true)
        refreshBottom()
        val startPosition = playbackController.currentSourceIndex()
            .coerceIn(0, (items.size - 1).coerceAtLeast(0))
        recyclerView.scrollToPosition(startPosition)
    }

    private inner class QueueAdapter(
        private val onPlay: () -> Unit,
        private val onDragStart: (RecyclerView.ViewHolder) -> Unit,
        private val onDataChanged: () -> Unit
    ) : RecyclerView.Adapter<QueueAdapter.Row>() {

        inner class Row(root: LinearLayout) : RecyclerView.ViewHolder(root) {
            val rootLayout: LinearLayout = root
            val handle: ImageView = root.findViewById(101)
            val indexText: TextView = root.findViewById(102)
            val eqIcon: ImageView = root.findViewById(103)
            val titleText: TextView = root.findViewById(104)
            val subtitleText: TextView = root.findViewById(105)
            val removeButton: ImageButton = root.findViewById(106)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Row {
            val context = parent.context
            fun dp(value: Int): Int =
                (value * context.resources.displayMetrics.density).toInt()
            val root = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(10), dp(8), dp(10))
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            val handle = ImageView(context).apply {
                id = 101
                setImageResource(R.drawable.ic_drag_handle_white_24dp)
                setColorFilter(0xFF8A8F9E.toInt())
                layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
            }
            val indexText = TextView(context).apply {
                id = 102
                textSize = 16f
                gravity = Gravity.CENTER
                setTextColor(0xFF9AA0AE.toInt())
                layoutParams = LinearLayout.LayoutParams(
                    dp(34), ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            val eqIcon = ImageView(context).apply {
                id = 103
                setImageResource(R.drawable.ic_player_eq_bars_24dp)
                setColorFilter(0xFF00AAFF.toInt())
                layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
                visibility = View.GONE
            }
            val texts = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                ).apply { marginStart = dp(6); marginEnd = dp(6) }
            }
            val title = TextView(context).apply {
                id = 104
                textSize = 17f
                setTextColor(0xFFFFFFFF.toInt())
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            }
            val subtitle = TextView(context).apply {
                id = 105
                textSize = 14f
                setTextColor(0xFFA7ACB8.toInt())
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            texts.addView(title)
            texts.addView(subtitle)
            val remove = ImageButton(context).apply {
                id = 106
                setImageResource(R.drawable.ic_close_white_24dp)
                setColorFilter(0xFFC6CAD4.toInt())
                background = null
                contentDescription = getString(R.string.audio_player_queue_remove)
                setPadding(dp(10), dp(10), dp(10), dp(10))
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            }
            root.addView(handle)
            root.addView(indexText)
            root.addView(eqIcon)
            root.addView(texts)
            root.addView(remove)
            val holder = Row(root)
            handle.setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_DOWN) {
                    onDragStart(holder)
                    true
                } else {
                    false
                }
            }
            remove.setOnClickListener {
                val position = holder.bindingAdapterPosition
                if (position in items.indices) {
                    playbackController.removeQueueItem(
                        position,
                        onSuccess = { refreshQueueFromSession(); onDataChanged() },
                        onError = { refreshQueueFromSession(); onDataChanged() }
                    )
                }
            }
            root.setOnClickListener {
                val position = holder.bindingAdapterPosition
                if (position in items.indices) {
                    playbackController.playSourceIndex(position)
                    onPlay()
                }
            }
            return holder
        }

        override fun onBindViewHolder(holder: Row, position: Int) {
            if (position !in items.indices) return
            val item = items[position]
            val isCurrent = position == playbackController.currentSourceIndex()
            holder.rootLayout.setBackgroundColor(
                if (isCurrent) 0xFF152A3F.toInt() else 0x00000000
            )
            holder.titleText.text = item.userFacingName
            holder.subtitleText.text = queueSubtitle(item, isCurrent)
            if (isCurrent) {
                holder.indexText.visibility = View.GONE
                holder.eqIcon.visibility = View.VISIBLE
            } else {
                holder.indexText.visibility = View.VISIBLE
                holder.eqIcon.visibility = View.GONE
                holder.indexText.text = (position + 1).toString()
            }
            holder.removeButton.visibility = if (isCurrent) View.GONE else View.VISIBLE
            holder.handle.alpha = if (isCurrent) 1f else 0.55f
        }

        override fun getItemCount(): Int = items.size
    }


    private fun showSleepTimerDialog() {
        val options = intArrayOf(0, 5, 10, 15, 30, 45, 60)
        val labels = options.map { minutes ->
            if (minutes == 0) getString(R.string.audio_player_sleep_off) else "$minutes min"
        }.toTypedArray()
        val remainingMinutes = if (sleepTimerEndAtMillis > System.currentTimeMillis()) {
            ((sleepTimerEndAtMillis - System.currentTimeMillis()) / 60_000L).toInt()
        } else {
            0
        }
        val checked = options.indices.minByOrNull { abs(options[it] - remainingMinutes) } ?: 0
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.audio_player_sleep_timer)
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                val minutes = options[which]
                progressHandler.removeCallbacks(sleepTimerRunnable)
                if (minutes > 0) {
                    sleepTimerEndAtMillis = System.currentTimeMillis() + minutes * 60_000L
                    progressHandler.postDelayed(sleepTimerRunnable, minutes * 60_000L)
                    showToast(getString(R.string.audio_player_sleep_set, minutes))
                } else {
                    sleepTimerEndAtMillis = 0L
                    showToast(R.string.audio_player_sleep_off)
                }
                updateTransportModesUi()
                dialog.dismiss()
            }
            .show()
    }

    private fun showAbLoopDialog() {
        val status = when {
            abStartMs >= 0L && abEndMs > abStartMs -> getString(
                R.string.audio_player_ab_active,
                formatDuration(abStartMs),
                formatDuration(abEndMs)
            )
            abStartMs >= 0L -> getString(
                R.string.audio_player_ab_a_set,
                formatDuration(abStartMs)
            )
            else -> getString(R.string.audio_player_ab_not_set)
        }
        val labels = arrayOf(
            getString(R.string.audio_player_ab_set_a),
            getString(R.string.audio_player_ab_set_b),
            getString(R.string.audio_player_ab_clear)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.audio_player_ab_loop)
            .setMessage(status)
            .setItems(labels) { dialog, which ->
                when (which) {
                    0 -> {
                        abStartMs = playbackController.position()
                        if (abEndMs <= abStartMs) abEndMs = -1L
                        playbackController.setAbLoop(abStartMs, abEndMs)
                        showToast(
                            getString(
                                R.string.audio_player_ab_a_set,
                                formatDuration(abStartMs)
                            )
                        )
                    }
                    1 -> {
                        if (abStartMs < 0L) {
                            showToast(R.string.audio_player_ab_need_a)
                        } else {
                            val endMs = playbackController.position()
                            if (endMs <= abStartMs) {
                                showToast(R.string.audio_player_ab_invalid_range)
                            } else {
                                abEndMs = endMs
                                playbackController.setAbLoop(abStartMs, abEndMs)
                                loopMode = 3
                                showToast(
                                    getString(
                                        R.string.audio_player_ab_active,
                                        formatDuration(abStartMs),
                                        formatDuration(abEndMs)
                                    )
                                )
                            }
                        }
                    }
                    else -> {
                        abStartMs = -1L
                        abEndMs = -1L
                        playbackController.clearAbLoop()
                        loopMode = 0
                        showToast(R.string.audio_player_ab_not_set)
                    }
                }
                updateTransportModesUi()
                dialog.dismiss()
            }
            .show()
    }

    private fun showMusicSheet(content: View): BottomSheetDialog {
        val dialog = BottomSheetDialog(this)
        val scroll = ScrollView(this).apply {
            setBackgroundResource(R.drawable.fx_sheet_bg)
            addView(content)
        }
        dialog.setContentView(scroll)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        return dialog
    }

    private fun View.borderlessRippleBackground() {
        val typedValue = android.util.TypedValue()
        context.theme.resolveAttribute(
            android.R.attr.selectableItemBackgroundBorderless,
            typedValue,
            true
        )
        if (typedValue.resourceId != 0) setBackgroundResource(typedValue.resourceId)
    }

    private fun playerDp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun shareCurrent() {
        val legacyPath = legacyPathOrNull() ?: run {
            showToast(R.string.audio_player_unavailable)
            return
        }
        startActivitySafe(
            legacyPath.fileProviderUri
                .createSendStreamIntent(currentItem.mimeType)
                .withChooser(getString(R.string.audio_player_share))
        )
    }

    private fun openExternally() {
        val legacyPath = legacyPathOrNull() ?: run {
            showToast(R.string.audio_player_unavailable)
            return
        }
        playbackController.pause()
        startActivitySafe(
            legacyPath.fileProviderUri
                .createViewIntent(currentItem.mimeType)
                .withChooser(getString(R.string.audio_player_open_with))
        )
    }

    private fun showProperties() {
        val cached = currentItem.fileItem
        if (cached != null) {
            FilePropertiesDialogFragment.show(cached, this)
            return
        }
        val requestedIndex = currentIndex
        val requestedItem = currentItem
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                try {
                    requestedItem.path.loadFileItem()
                } catch (exception: CancellationException) {
                    throw exception
                } catch (_: IOException) {
                    null
                } catch (_: RuntimeException) {
                    null
                }
            }
            if (loaded == null) {
                if (currentIndex == requestedIndex) {
                    showToast(R.string.audio_player_properties_failed)
                }
            } else {
                items[requestedIndex] = requestedItem.copy(fileItem = loaded)
                if (
                    currentIndex == requestedIndex &&
                    !isFinishing &&
                    lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                ) {
                    FilePropertiesDialogFragment.show(loaded, this@AudioPlayerActivity)
                }
            }
        }
    }

    private fun legacyPathOrNull() =
        try {
            currentItem.path.toLegacyPathOrNull()
        } catch (_: RuntimeException) {
            null
        }

    private fun handleControllerError(error: Throwable) {
        if (!isFinishing && ::binding.isInitialized) {
            binding.statusText.setText(R.string.audio_player_failed)
            binding.statusText.isVisible = true
            showToast(R.string.audio_player_failed)
        }
    }

    private fun applySystemBarInsets() {
        val root = binding.root
        val initialLeft = root.paddingLeft
        val initialTop = root.paddingTop
        val initialRight = root.paddingRight
        val initialBottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.updatePadding(
                left = initialLeft + bars.left,
                top = initialTop + bars.top,
                right = initialRight + bars.right,
                bottom = initialBottom + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun formatDuration(durationMs: Long): String =
        DateUtils.formatElapsedTime((durationMs.coerceAtLeast(0L) / 1000))

    private companion object {
        const val STATE_INDEX = "audio_player.index"
        const val PROGRESS_UPDATE_INTERVAL_MS = 500L
    }
}
