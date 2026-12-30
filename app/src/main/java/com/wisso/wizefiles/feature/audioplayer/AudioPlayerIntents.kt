// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.audioplayer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.media3.common.MimeTypes
import com.wisso.wizefiles.BuildConfig
import com.wisso.wizefiles.core.files.mime.MimeType
import com.wisso.wizefiles.core.files.mime.asMimeTypeOrNull
import com.wisso.wizefiles.core.files.model.FileItem
import com.wisso.wizefiles.feature.internalviewer.InternalOpenPolicy
import com.wisso.wizefiles.feature.mediapreview.MediaPreviewItem
import com.wisso.wizefiles.provider.archive.isArchivePath
import com.wisso.wizefiles.storage.path.AppPath
import com.wisso.wizefiles.storage.path.RawAppPath
import com.wisso.wizefiles.storage.path.toLegacyPathOrNull
import com.wisso.wizefiles.util.extraPath

object AudioPlayerIntents {
    internal const val EXTRA_SESSION_ID =
        "${BuildConfig.APPLICATION_ID}.extra.AUDIO_PLAYBACK_SESSION_ID"

    fun create(
        context: Context,
        current: FileItem,
        siblings: List<FileItem>
    ): Intent? = create(
        context,
        MediaPreviewItem(current.path, current.mimeType, current),
        siblings.map { MediaPreviewItem(it.path, it.mimeType, it) }
    )

    fun create(
        context: Context,
        current: MediaPreviewItem,
        siblings: List<MediaPreviewItem> = listOf(current)
    ): Intent? {
        val legacyPath = try {
            current.path.toLegacyPathOrNull()
        } catch (_: RuntimeException) {
            null
        } ?: return null
        if (
            InternalOpenPolicy.targetFor(current.mimeType, legacyPath.isArchivePath) !=
            InternalOpenPolicy.Target.AUDIO_PLAYER
        ) {
            return null
        }
        val audioCurrent = current.toAudioPlaybackItem()
        val sessionId = AudioPlaybackSessionStore.create(
            siblings.map { it.toAudioPlaybackItem() },
            audioCurrent
        )
        return Intent(context, AudioPlayerActivity::class.java)
            .setType(current.mimeType.value)
            .putExtra(EXTRA_SESSION_ID, sessionId)
            .apply { extraPath = current.path }
    }

    /**
     * VLC-style "Play as audio": opens any playable media (including video
     * files) in the audio player so only its audio track keeps playing.
     * Bypasses the audio-only target policy on purpose; the audio service
     * resolves the stream URI for the player.
     */
    fun createPlayAsAudio(context: Context, current: MediaPreviewItem): Intent? {
        val legacyPath = try {
            current.path.toLegacyPathOrNull()
        } catch (_: RuntimeException) {
            null
        }
        val scheme = (current.path as? RawAppPath)?.rawPath
            ?.substringBefore("://", "")?.lowercase()
        val isStream = scheme in setOf("http", "https", "rtsp", "rtmp", "smb", "ftp", "ftps", "sftp")
        if (legacyPath == null && !isStream) return null
        val item = current.toAudioPlaybackItem()
        val sessionId = AudioPlaybackSessionStore.create(listOf(item), item)
        return Intent(context, AudioPlayerActivity::class.java)
            .setType("audio/*")
            .putExtra(EXTRA_SESSION_ID, sessionId)
            .apply { extraPath = current.path }
    }

    /**
     * Opens a user-typed stream URL (http/https/rtsp/rtmp or SMB/FTP shares)
     * in the audio player. The URL is kept as a [RawAppPath] so playback
     * resolves it directly instead of going through the local file provider.
     */
    fun createForUrl(context: Context, rawUrl: String): Intent? {
        val url = normalizeStreamUrl(rawUrl) ?: return null
        val item = AudioPlaybackItem(RawAppPath(url), streamMimeTypeForUrl(url, "audio/mpeg"))
        val sessionId = AudioPlaybackSessionStore.create(listOf(item), item)
        return Intent(context, AudioPlayerActivity::class.java)
            .setType(item.mimeType.value)
            .putExtra(EXTRA_SESSION_ID, sessionId)
            .apply { extraPath = item.path }
    }

    internal fun fallbackItem(
        path: AppPath?,
        mimeType: String?,
        displayName: String? = null
    ): AudioPlaybackItem? {
        if (path == null || mimeType == null) return null
        val parsedMimeType = mimeType.asMimeTypeOrNull() ?: return null
        val userFacingName = displayName?.takeIf(String::isNotBlank) ?: path.name
        if (
            InternalOpenPolicy.targetAfterExtraction(parsedMimeType, userFacingName) !=
            InternalOpenPolicy.Target.AUDIO_PLAYER
        ) {
            return null
        }
        return AudioPlaybackItem(path, parsedMimeType, displayName = displayName)
    }

    private fun MediaPreviewItem.toAudioPlaybackItem(): AudioPlaybackItem =
        AudioPlaybackItem(path, mimeType, fileItem, displayName)
}

/** URL schemes the players can open directly (network playback). */
internal val STREAM_URL_SCHEMES = setOf(
    "http", "https", "rtsp", "rtmp", "smb", "ftp", "ftps", "sftp"
)

/**
 * Normalizes a user-typed address into a playable stream URL: adds https://
 * when the scheme was omitted and validates scheme/host. Returns null for
 * anything that cannot be a network stream.
 */
internal fun normalizeStreamUrl(rawUrl: String): String? {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty() || trimmed.any(Char::isWhitespace)) return null
    val withScheme = if (trimmed.contains("://")) trimmed else "https://$trimmed"
    val uri = runCatching { Uri.parse(withScheme) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase() ?: return null
    if (scheme !in STREAM_URL_SCHEMES) return null
    if (uri.host.isNullOrBlank()) return null
    return withScheme
}

/** Best-effort MIME type for a stream URL; [fallback] wins when unknown. */
internal fun streamMimeTypeForUrl(url: String, fallback: String): MimeType {
    val clean = url.substringBefore('?').substringBefore('#')
    val extension = clean.substringAfterLast('.', "")
        .lowercase()
        .filter(Char::isLetterOrDigit)
    val mime = when (extension) {
        "m3u8" -> MimeTypes.APPLICATION_M3U8
        "mpd" -> MimeTypes.APPLICATION_MPD
        else -> runCatching {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
        }.getOrNull()
    }
    return mime?.asMimeTypeOrNull() ?: MimeType(fallback)
}
