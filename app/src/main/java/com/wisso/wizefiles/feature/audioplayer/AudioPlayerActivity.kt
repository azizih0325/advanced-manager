// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.audioplayer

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
    private val progressHandler = Handler(Looper.getMainLooper())
    private val sleepTimerRunnable = Runnable {
        playbackController.pause()
        if (!isFinishing) showToast(R.string.audio_player_sleep_done)
    }
    private var sleepTimerEndAtMillis = 0L
    private var abStartMs = -1L
    private var abEndMs = -1L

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

        binding.backButton.setOnClickListener { finish() }
        binding.moreButton.setOnClickListener { showMoreDialog() }
        binding.headphonesButton.setOnClickListener { showAudioFx() }
        binding.speedButton.setOnClickListener { showPlaybackSpeedDialog() }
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
        binding.repeatButton.setOnClickListener {
            val nextMode = when (playbackController.repeatMode()) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
            playbackController.setRepeatMode(nextMode)
            updateTransportModesUi()
            showToast(
                getString(
                    when (nextMode) {
                        Player.REPEAT_MODE_ALL -> R.string.audio_player_repeat_all
                        Player.REPEAT_MODE_ONE -> R.string.audio_player_repeat_one
                        else -> R.string.audio_player_repeat_off
                    }
                )
            )
        }
        binding.effectsButton.setOnClickListener { showAudioFx() }
        binding.queueButton.setOnClickListener { showQueueDialog() }
        binding.favoriteButton.setOnClickListener { toggleFavorite() }
        binding.seekBar.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    if (fromUser) binding.elapsedText.text = formatDuration(progress.toLong() * 1000)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) {
                    userSeeking = true
                }

                override fun onStopTrackingTouch(seekBar: SeekBar) {
                    userSeeking = false
                    playbackController.seekTo(seekBar.progress.toLong() * 1000)
                    updateProgress()
                }
            }
        )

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
        if (::binding.isInitialized) binding.artworkPager.adapter = null
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(STATE_INDEX, currentIndex)
        super.onSaveInstanceState(outState)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_audio_player, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        when (item.itemId) {
            android.R.id.home -> {
                finish()
                true
            }
            R.id.action_audio_share -> {
                shareCurrent()
                true
            }
            R.id.action_audio_speed -> {
                showPlaybackSpeedDialog()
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
            R.id.action_audio_sleep_timer -> {
                showSleepTimerDialog()
                true
            }
            R.id.action_audio_ab_loop -> {
                showAbLoopDialog()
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

    private fun updateMetadata(metadata: MediaMetadata?) {
        val title = (
            metadata?.title?.toString()?.takeIf(String::isNotBlank)
                ?: metadata?.displayTitle?.toString()?.takeIf(String::isNotBlank)
            )
            ?: currentItem.userFacingName
        val artist = metadata?.artist?.toString()?.takeIf(String::isNotBlank)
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
    }

    private fun updateProgress() {
        if (!controllerReady) return
        val duration = playbackController.duration()
        val position = playbackController.position().coerceIn(0L, duration.coerceAtLeast(0L))
        val durationSeconds = (duration / 1000).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        binding.seekBar.max = durationSeconds
        binding.seekBar.isEnabled = durationSeconds > 0
        if (!userSeeking) {
            binding.seekBar.progress =
                (position / 1000).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            binding.elapsedText.text = formatDuration(position) + lockClockSuffix()
        }
        binding.durationText.text = formatDuration(duration)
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

    private fun showAudioFx() {
        AudioFxDialog.show(
            activity = this,
            getVolume = { playbackController.volumeRatio() },
            setVolume = { volume -> playbackController.setVolumeRatio(volume) },
            onSettingsChanged = { playbackController.applyAudioFx() }
        )
    }

    private fun showMoreDialog() {
        val shuffleState = if (playbackController.isShuffleEnabled()) {
            getString(R.string.music_settings_on)
        } else {
            getString(R.string.music_settings_off)
        }
        val items = arrayOf(
            getString(R.string.audio_player_shuffle) + ": " + shuffleState,
            getString(R.string.audio_player_share),
            getString(R.string.audio_player_speed),
            getString(R.string.audio_player_set_ringtone),
            getString(R.string.audio_player_properties),
            getString(R.string.audio_player_open_with),
            getString(R.string.audio_player_stop),
            getString(R.string.music_library_title),
            getString(R.string.audio_player_sleep_timer),
            getString(R.string.audio_player_ab_loop)
        )
        MaterialAlertDialogBuilder(this)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        playbackController.setShuffleEnabled(
                            !playbackController.isShuffleEnabled()
                        )
                        updateTransportModesUi()
                    }

                    1 -> shareCurrent()
                    2 -> showPlaybackSpeedDialog()
                    3 -> startActivity(
                        SetRingtoneActivity.createIntent(
                            this,
                            currentItem.path,
                            currentItem.mimeType,
                            currentItem.userFacingName
                        )
                    )

                    4 -> showProperties()
                    5 -> openExternally()
                    6 -> {
                        playbackController.stopPlayback(::handleControllerError)
                        finish()
                    }

                    7 -> startActivity(Intent(this, MusicLibraryActivity::class.java))
                    8 -> showSleepTimerDialog()
                    else -> showAbLoopDialog()
                }
            }
            .show()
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
        val metrics = resources.displayMetrics
        val horizontalMarginsPx = (56 * metrics.density).toInt()
        val widthSize = metrics.widthPixels - horizontalMarginsPx
        val maxHeight = (metrics.heightPixels * 0.42f).toInt()
        val size = minOf(widthSize, maxHeight)
            .coerceAtLeast((160 * metrics.density).toInt())
        binding.artworkContainer.layoutParams =
            binding.artworkContainer.layoutParams.apply { height = size }
    }

    private fun updateTransportModesUi() {
        if (!::binding.isInitialized) return
        val white = android.graphics.Color.WHITE
        val dimWhite = 0x61FFFFFF.toInt()
        val repeatMode = if (controllerReady) {
            playbackController.repeatMode()
        } else {
            Player.REPEAT_MODE_OFF
        }
        binding.repeatButton.setColorFilter(
            if (repeatMode == Player.REPEAT_MODE_OFF) dimWhite else white
        )
        binding.effectsButton.setColorFilter(white)
        binding.queueButton.setColorFilter(white)
        binding.headphonesButton.setColorFilter(white)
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

    private fun showQueueDialog() {
        val labels = items.mapIndexed { index, item ->
            val marker = if (index == currentIndex) "▶ " else ""
            marker + item.userFacingName
        }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.audio_player_queue)
            .setItems(labels) { dialog, which ->
                if (which in items.indices) playbackController.playSourceIndex(which)
                dialog.dismiss()
            }
            .show()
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
                        showToast(R.string.audio_player_ab_not_set)
                    }
                }
                dialog.dismiss()
            }
            .show()
    }

    private fun showPlaybackSpeedDialog() {
        val speeds = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        val labels = speeds.map {
            getString(R.string.media_preview_speed_value, it.toString().removeSuffix(".0"))
        }.toTypedArray()
        val currentSpeed = playbackController.playbackSpeed()
        val checked = speeds.indices.minByOrNull { abs(speeds[it] - currentSpeed) } ?: 2
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.audio_player_speed)
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                playbackController.setPlaybackSpeed(speeds[which])
                dialog.dismiss()
            }
            .show()
    }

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
