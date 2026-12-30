// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.audioplayer
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.provider.MediaStore
import com.google.android.material.bottomsheet.BottomSheetDialog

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
        binding.dislikeButton.setOnClickListener { playbackController.next() }
        binding.sleepButton.setOnClickListener { showSleepTimerDialog() }
        binding.shuffleButton.setOnClickListener {
            playbackController.setShuffleEnabled(!playbackController.isShuffleEnabled())
            updateTransportModesUi()
        }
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
            },
            cell(
                R.drawable.ic_image_white_24dp,
                getString(R.string.audio_more_artwork)
            ) {
                dismissSheet()
                showArtworkDialog()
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
                R.drawable.ic_music_more_hide_24dp,
                getString(R.string.audio_more_hide)
            ) {
                dismissSheet()
                hideCurrentTrack()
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
        val shuffleLabel = getString(R.string.audio_player_shuffle) + ": " +
            getString(
                if (playbackController.isShuffleEnabled()) {
                    R.string.music_settings_on
                } else {
                    R.string.music_settings_off
                }
            )
        rowOf(
            cell(R.drawable.ic_audio_shuffle_24dp, shuffleLabel) {
                playbackController.setShuffleEnabled(
                    !playbackController.isShuffleEnabled()
                )
                updateTransportModesUi()
                dismissSheet()
            },
            cell(
                R.drawable.ic_player_wave_24dp,
                getString(R.string.audio_player_speed)
            ) {
                dismissSheet()
                showPlaybackSpeedDialog()
            },
            cell(
                R.drawable.ic_music_home_sleep_24dp,
                getString(R.string.audio_player_sleep_timer)
            ) {
                dismissSheet()
                showSleepTimerDialog()
            },
            cell(
                R.drawable.ic_music_more_loop_24dp,
                getString(R.string.audio_player_ab_loop)
            ) {
                dismissSheet()
                showAbLoopDialog()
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
            },
            cell(
                R.drawable.ic_audio_white_24dp,
                getString(R.string.music_library_title)
            ) {
                dismissSheet()
                startActivity(Intent(this, MusicLibraryActivity::class.java))
            },
            cell(
                R.drawable.ic_music_more_stop_24dp,
                getString(R.string.audio_player_stop)
            ) {
                dismissSheet()
                playbackController.stopPlayback(::handleControllerError)
                finish()
            }
        )

        val volumeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val volumeLabel = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.WHITE)
            minWidth = playerDp(44)
        }
        val volumeSlider = sheetSlider().apply {
            max = 100
            progress = Math.round(playbackController.volumeRatio() * 100f).toInt()
        }
        fun refreshVolumeLabel() {
            volumeLabel.text = volumeSlider.progress.toString() + "%"
        }
        refreshVolumeLabel()
        volumeSlider.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    seekBar: SeekBar?,
                    progress: Int,
                    fromUser: Boolean
                ) {
                    refreshVolumeLabel()
                    if (fromUser) {
                        playbackController.setVolumeRatio(progress / 100f)
                    }
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            }
        )
        val volumeIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_music_more_volume_24dp)
            setColorFilter(Color.WHITE)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
        }
        volumeRow.addView(
            volumeLabel,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        volumeRow.addView(
            volumeSlider,
            LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            ).apply {
                marginStart = playerDp(8)
                marginEnd = playerDp(8)
            }
        )
        volumeRow.addView(
            volumeIcon,
            LinearLayout.LayoutParams(playerDp(24), playerDp(24))
        )
        content.addView(
            volumeRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = playerDp(10) }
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

    private fun showArtworkDialog() {
        val image = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            adjustViewBounds = true
            setPadding(playerDp(16), playerDp(16), playerDp(16), playerDp(16))
        }
        val artworkData = runCatching { playbackController.currentMediaMetadata() }
            .getOrNull()?.artworkData
        val bitmap = artworkData?.let { data ->
            val options = android.graphics.BitmapFactory.Options()
                .apply { inSampleSize = 2 }
            runCatching {
                android.graphics.BitmapFactory.decodeByteArray(
                    data,
                    0,
                    data.size,
                    options
                )
            }.getOrNull()
        }
        if (bitmap != null) {
            image.setImageBitmap(bitmap)
        } else {
            image.setImageResource(R.drawable.ic_audio_artwork_placeholder_24dp)
            image.setColorFilter(Color.WHITE)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.audio_more_artwork)
            .setView(image)
            .show()
    }

    private fun currentTrackPathString(): String? =
        currentItem.path.toLegacyPathOrNull()?.toString()

    private fun hideCurrentTrack() {
        val path = currentTrackPathString() ?: run {
            showToast(R.string.audio_player_unavailable)
            return
        }
        HiddenTracksStore.hide(this, path)
        showToast(R.string.audio_more_hidden)
    }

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
        binding.shuffleButton.setColorFilter(
            if (controllerReady && playbackController.isShuffleEnabled()) white else dimWhite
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

    private fun sheetSlider(): SeekBar = SeekBar(this).apply {
        progressDrawable = getDrawable(R.drawable.fx_seek_progress)
        thumb = getDrawable(R.drawable.fx_seek_thumb)
        thumbOffset = 0
        splitTrack = false
    }

    private fun showPlaybackSpeedDialog() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(playerDp(22), playerDp(18), playerDp(22), playerDp(16))
        }

        var speed = playbackController.playbackSpeed().coerceIn(0.5f, 2f)
        var pitchSemi = Math.round(
            Math.log(playbackController.playbackPitch().coerceAtLeast(0.01f).toDouble()) /
                Math.log(2.0) * 12.0
        ).toInt().coerceIn(-12, 12)

        fun formatSpeed(value: Float): String {
            var text = String.format(java.util.Locale.US, "%.2f", value)
                .trimEnd('0').trimEnd('.')
            if (!text.contains('.')) text += ".0"
            return text
        }

        fun applyParams() {
            val pitch = Math.pow(2.0, pitchSemi / 12.0).toFloat()
            playbackController.setSpeedAndPitch(speed, pitch)
        }

        val pitchLabel = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }

        fun refreshPitchLabel() {
            pitchLabel.text = getString(R.string.audio_pitch_value, pitchSemi)
        }

        val pitchSlider = sheetSlider().apply {
            max = 24
            progress = pitchSemi + 12
        }
        val speedLabel = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }

        fun refreshSpeedLabel() {
            speedLabel.text = getString(R.string.audio_speed_value, formatSpeed(speed))
        }

        val speedSlider = sheetSlider().apply {
            min = 50
            max = 200
            progress = Math.round(speed * 100f).toInt()
        }
        refreshPitchLabel()
        refreshSpeedLabel()

        val pitchReset = ImageButton(this).apply {
            setImageResource(R.drawable.ic_music_more_reset_24dp)
            setColorFilter(Color.WHITE)
            background = null
            borderlessRippleBackground()
            contentDescription = getString(R.string.reset)
            setOnClickListener {
                pitchSemi = 0
                pitchSlider.progress = 12
                refreshPitchLabel()
                applyParams()
            }
        }
        val speedReset = ImageButton(this).apply {
            setImageResource(R.drawable.ic_music_more_reset_24dp)
            setColorFilter(Color.WHITE)
            background = null
            borderlessRippleBackground()
            contentDescription = getString(R.string.reset)
            setOnClickListener {
                speed = 1f
                speedSlider.progress = 100
                refreshSpeedLabel()
                applyParams()
            }
        }
        pitchSlider.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    seekBar: SeekBar?,
                    progress: Int,
                    fromUser: Boolean
                ) {
                    pitchSemi = progress - 12
                    refreshPitchLabel()
                    if (fromUser) applyParams()
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            }
        )
        speedSlider.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    seekBar: SeekBar?,
                    progress: Int,
                    fromUser: Boolean
                ) {
                    speed = progress / 100f
                    refreshSpeedLabel()
                    if (fromUser) applyParams()
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            }
        )

        fun headerRow(label: TextView, reset: ImageButton): LinearLayout {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(
                label,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            row.addView(
                reset,
                LinearLayout.LayoutParams(playerDp(40), playerDp(40))
            )
            return row
        }

        content.addView(headerRow(pitchLabel, pitchReset))
        content.addView(
            pitchSlider,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = playerDp(4) }
        )
        content.addView(
            headerRow(speedLabel, speedReset),
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = playerDp(18) }
        )
        content.addView(
            speedSlider,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = playerDp(4) }
        )

        val labelsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        fun speedCaption(text: String, gravityValue: Int): TextView = TextView(this).apply {
            this.text = text
            textSize = 13.5f
            setTextColor(Color.WHITE)
            gravity = gravityValue
        }
        labelsRow.addView(
            speedCaption(getString(R.string.audio_speed_slow), Gravity.END),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        labelsRow.addView(
            speedCaption(getString(R.string.audio_speed_normal), Gravity.CENTER),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        labelsRow.addView(
            speedCaption(getString(R.string.audio_speed_fast), Gravity.START),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        content.addView(
            labelsRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = playerDp(6) }
        )

        val cancel = TextView(this).apply {
            text = getString(android.R.string.cancel)
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, playerDp(14), 0, playerDp(4))
            isClickable = true
            borderlessRippleBackground()
        }
        content.addView(cancel)

        val dialog = showMusicSheet(content)
        cancel.setOnClickListener { dialog.dismiss() }
        dialog.show()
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
