// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.audioplayer

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import com.wisso.wizefiles.R
import com.wisso.wizefiles.core.app.BaseThemedActivity
import com.wisso.wizefiles.util.extraPath

/**
 * Drive mode (drawer item): keep-screen-on page with oversized transport
 * buttons and the current track title, for glanceable control while driving.
 */
class DriveModeActivity : BaseThemedActivity() {
    private lateinit var controller: AudioPlaybackController
    private var controllerReady = false
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var titleView: TextView
    private lateinit var artistView: TextView
    private lateinit var playPauseButton: ImageButton

    private val ticker = object : Runnable {
        override fun run() {
            refreshUi()
            handler.postDelayed(this, TICKER_INTERVAL_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(PAGE_BACKGROUND)
            setPadding(dp(24), dp(36), dp(24), dp(32))
        }

        root.addView(
            TextView(this).apply {
                text = getString(R.string.music_drive_title)
                textSize = 18f
                setTextColor(MUTED_TEXT)
                gravity = Gravity.CENTER
            }
        )

        titleView = TextView(this).apply {
            textSize = 30f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, dp(48), 0, 0)
            setOnClickListener { openPlayerOrLibrary() }
        }
        root.addView(titleView)

        artistView = TextView(this).apply {
            textSize = 18f
            setTextColor(ACCENT_TEXT)
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
            setOnClickListener { openPlayerOrLibrary() }
        }
        root.addView(artistView)

        fun bigButton(
            drawableRes: Int,
            descriptionRes: Int,
            action: () -> Unit
        ): ImageButton = ImageButton(this).apply {
            setImageResource(drawableRes)
            setColorFilter(Color.WHITE)
            background = null
            contentDescription = getString(descriptionRes)
            setOnClickListener { action() }
        }

        val buttonsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            // Transport controls stay previous-left / next-right in every
            // locale; without this, RTL mirrors the row in Persian.
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        buttonsRow.addView(
            bigButton(R.drawable.ic_audio_previous_24dp, R.string.audio_player_previous) {
                if (::controller.isInitialized) controller.previous()
            },
            LinearLayout.LayoutParams(dp(96), dp(96))
        )
        playPauseButton = bigButton(
            R.drawable.ic_audio_play_24dp,
            R.string.audio_player_play
        ) {
            if (::controller.isInitialized) controller.togglePlayPause()
        }
        buttonsRow.addView(
            playPauseButton,
            LinearLayout.LayoutParams(dp(128), dp(128)).apply {
                marginStart = dp(28)
                marginEnd = dp(28)
            }
        )
        buttonsRow.addView(
            bigButton(R.drawable.ic_audio_next_24dp, R.string.audio_player_next) {
                if (::controller.isInitialized) controller.next()
            },
            LinearLayout.LayoutParams(dp(96), dp(96))
        )
        root.addView(
            buttonsRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(56) }
        )

        root.addView(
            TextView(this).apply {
                text = getString(R.string.music_drive_hint)
                textSize = 14f
                setTextColor(MUTED_TEXT)
                gravity = Gravity.CENTER
            },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(44) }
        )

        setContentView(root)

        controller = AudioPlaybackController(this)
        controller.connect(
            onReady = {
                controllerReady = true
                refreshUi()
            },
            onError = {}
        )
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

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        if (::controller.isInitialized) controller.release()
        super.onDestroy()
    }

    private fun refreshUi() {
        if (!::controller.isInitialized || !controllerReady) return
        val hasSession = controller.mediaItemCount() > 0
        val metadata = runCatching { controller.currentMediaMetadata() }.getOrNull()
        val title = metadata?.title?.toString()?.takeIf { it.isNotBlank() }
            ?: metadata?.displayTitle?.toString()?.takeIf { it.isNotBlank() }
        val artist = metadata?.artist?.toString()?.takeIf { it.isNotBlank() }
        val album = metadata?.albumTitle?.toString()?.takeIf { it.isNotBlank() }
        if (hasSession) {
            titleView.text = listOfNotNull(artist, title)
                .joinToString(" - ")
                .ifBlank { getString(R.string.music_home_no_track) }
            artistView.text = listOfNotNull(album, artist)
                .joinToString(" - ")
                .ifBlank { album.orEmpty() }
        } else {
            titleView.text = getString(R.string.music_home_no_track)
            artistView.text = getString(R.string.music_home_title)
        }
        val playing = controller.isPlaying()
        playPauseButton.setImageResource(
            if (playing) R.drawable.ic_audio_pause_24dp else R.drawable.ic_audio_play_24dp
        )
        playPauseButton.contentDescription = getString(
            if (playing) R.string.audio_player_pause else R.string.audio_player_play
        )
        playPauseButton.alpha = if (hasSession) 1f else 0.45f
    }

    private fun openPlayerOrLibrary() {
        val sessionId = AudioPlaybackRuntimeStore.activeSessionId()
        val session = sessionId?.let { AudioPlaybackSessionStore.get(it) }
        if (session == null || session.items.isEmpty()) {
            startActivity(MusicLibraryIntents.create(this, "TRACKS"))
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

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val TICKER_INTERVAL_MS = 600L
        val PAGE_BACKGROUND: Int = 0xFF0B2B3D.toInt()
        val MUTED_TEXT: Int = 0xFF9FB6C9.toInt()
        val ACCENT_TEXT: Int = 0xFFD9C8EC.toInt()
    }
}
