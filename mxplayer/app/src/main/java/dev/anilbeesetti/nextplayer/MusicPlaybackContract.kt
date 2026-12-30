// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package dev.anilbeesetti.nextplayer

import android.content.Context
import android.content.Intent

/**
 * Contract used by the host file manager to hand audio playback to the
 * MXPro music engine instead of the video player. The playlist is carried
 * as URI strings (file:// URIs from the host browser, content:// URIs from
 * external VIEW intents); [MainActivity] resolves them to tracks and starts
 * music playback on the MUSIC tab.
 */
object MusicPlaybackContract {

    const val EXTRA_MUSIC_URIS = "com.wisso.wizefiles.extra.MUSIC_URIS"
    const val EXTRA_MUSIC_START_URI = "com.wisso.wizefiles.extra.MUSIC_START_URI"

    data class Request(
        val uris: List<String>,
        val startUri: String,
    )

    fun createIntent(context: Context, uris: List<String>, startUri: String): Intent =
        Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            putStringArrayListExtra(EXTRA_MUSIC_URIS, ArrayList(uris))
            putExtra(EXTRA_MUSIC_START_URI, startUri)
        }

    fun parse(intent: Intent?): Request? {
        if (intent == null) return null
        val uris = intent.getStringArrayListExtra(EXTRA_MUSIC_URIS)
            ?.filter { it.isNotBlank() }
            ?: return null
        if (uris.isEmpty()) return null
        val startUri = intent.getStringExtra(EXTRA_MUSIC_START_URI)
            ?.takeIf { it.isNotBlank() }
            ?: uris.first()
        return Request(uris = uris, startUri = startUri)
    }
}
