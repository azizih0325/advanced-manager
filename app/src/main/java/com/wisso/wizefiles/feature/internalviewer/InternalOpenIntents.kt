// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.internalviewer

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.wisso.wizefiles.core.files.mime.MimeType
import com.wisso.wizefiles.core.files.model.FileItem
import com.wisso.wizefiles.feature.ebook.EbookViewerIntents
import com.wisso.wizefiles.feature.filebrowser.MediaPlaybackGateActivity
import com.wisso.wizefiles.feature.fontviewer.FontViewerIntents
import com.wisso.wizefiles.feature.pdfviewer.PdfViewerIntents
import com.wisso.wizefiles.feature.webdocument.WebDocumentViewerIntents
import com.wisso.wizefiles.provider.archive.isArchivePath
import com.wisso.wizefiles.storage.path.AppPath
import com.wisso.wizefiles.storage.path.toLegacyPathOrNull
import dev.anilbeesetti.nextplayer.MusicPlaybackContract
import dev.anilbeesetti.nextplayer.core.common.Logger
import dev.anilbeesetti.nextplayer.feature.player.PlayerActivity
import java.io.File

/**
 * Central router for all WizeFiles-owned file viewing surfaces.
 *
 * Video playback is delegated to the integrated MXPro player (MXPro's own
 * VIEW-intent contract: ACTION_VIEW + data uri + the "video_list" playlist
 * extra). Audio goes to the MXPro music engine on its own tab instead of
 * the video surface. Both are wrapped in [MediaPlaybackGateActivity] so a
 * first install asks for media access before playing, while an already
 * granted permission plays immediately. Images open in the internal
 * gallery viewer, paging through the image siblings in the folder.
 */
object InternalOpenIntents {
    fun create(context: Context, current: FileItem, siblings: List<FileItem>): Intent? =
        when (InternalOpenPolicy.targetAfterExtraction(current.mimeType, current.path.name)) {
            InternalOpenPolicy.Target.VIDEO_PREVIEW ->
                videoIntent(context, current.path, current.mimeType, siblings.map { it.path })
            InternalOpenPolicy.Target.AUDIO_PLAYER -> {
                val audioSiblings = siblings.filter { sibling ->
                    InternalOpenPolicy.targetAfterExtraction(
                        sibling.mimeType,
                        sibling.path.name,
                    ) == InternalOpenPolicy.Target.AUDIO_PLAYER
                }
                musicIntent(
                    context,
                    current.path,
                    current.mimeType,
                    audioSiblings.map { it.path },
                )
            }
            InternalOpenPolicy.Target.IMAGE_PREVIEW -> {
                val imageSiblings = siblings.filter { sibling ->
                    InternalOpenPolicy.targetAfterExtraction(
                        sibling.mimeType,
                        sibling.path.name,
                    ) == InternalOpenPolicy.Target.IMAGE_PREVIEW
                }
                imageIntent(
                    context,
                    current.path,
                    imageSiblings.map { it.path },
                )
            }
            InternalOpenPolicy.Target.PDF_VIEWER ->
                PdfViewerIntents.create(context, current)
            InternalOpenPolicy.Target.EBOOK_VIEWER ->
                EbookViewerIntents.create(context, current)
            InternalOpenPolicy.Target.WEB_DOCUMENT_VIEWER ->
                WebDocumentViewerIntents.create(context, current)
            InternalOpenPolicy.Target.FONT_VIEWER ->
                FontViewerIntents.create(context, current)
            InternalOpenPolicy.Target.CONTAINER_BROWSER,
            InternalOpenPolicy.Target.EXTERNAL_APP -> null
        }

    fun createForMedia(context: Context, path: AppPath, mimeType: MimeType): Intent? =
        when (InternalOpenPolicy.targetAfterExtraction(mimeType, path.name)) {
            InternalOpenPolicy.Target.VIDEO_PREVIEW ->
                videoIntent(context, path, mimeType, listOf(path))

            InternalOpenPolicy.Target.AUDIO_PLAYER ->
                musicIntent(context, path, mimeType, listOf(path))

            InternalOpenPolicy.Target.IMAGE_PREVIEW ->
                imageIntent(context, path, listOf(path))

            else -> null
        }

    private fun videoIntent(
        context: Context,
        path: AppPath,
        mimeType: MimeType,
        siblings: List<AppPath>
    ): Intent? {
        Logger.init(context)
        val uri = localFileUriOrNull(path)
        if (uri == null) {
            Logger.logError(
                "OpenIntent",
                "videoIntent: no local file uri for path=${path.name} mime=${mimeType.value}",
            )
            return null
        }
        Logger.logInfo(
            "OpenIntent",
            "videoIntent uri=$uri siblings=${siblings.size} mime=${mimeType.value}",
        )
        val playlist = siblings.mapNotNull { localFileUriOrNull(it) }
        // Huge folders would blow the binder transaction limit with every
        // sibling URI nested inside the gate intent. Beyond the cap, omit
        // the explicit playlist and let the player derive the folder queue
        // from MediaStore (or play the single file).
        val intentPlaylist = playlist.takeIf { it.size <= MAX_INTENT_PLAYLIST_SIZE }
        if (intentPlaylist == null) {
            Logger.logInfo(
                "OpenIntent",
                "videoIntent playlist omitted size=${playlist.size} " +
                    "(>$MAX_INTENT_PLAYLIST_SIZE siblings)",
            )
        }
        val target = Intent(context, PlayerActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            // setDataAndType is required: calling setType() after
            // setData() clears the data URI, and PlayerActivity
            // then receives a null intent.data and silently keeps
            // playing the previous (music) session.
            setDataAndType(uri, mimeType.value.takeIf { it.isNotBlank() })
            // MXPro PlayerActivity playlist contract (PlayerApi.API_PLAYLIST).
            if (intentPlaylist != null) {
                putExtra(EXTRA_VIDEO_LIST_IS_EXPLICIT, true)
                putParcelableArrayListExtra(
                    EXTRA_VIDEO_LIST,
                    ArrayList(if (intentPlaylist.isEmpty()) listOf(uri) else intentPlaylist),
                )
            }
        }
        return MediaPlaybackGateActivity.createIntent(context, target, isAudio = false)
    }

    private fun imageIntent(
        context: Context,
        path: AppPath,
        siblings: List<AppPath>
    ): Intent? {
        Logger.init(context)
        val currentUri = localFileUriOrNull(path) ?: return null
        val uris = siblings.mapNotNull { localFileUriOrNull(it) }.distinct()
        val allUris = if (currentUri in uris) uris else uris + currentUri
        val index = allUris.indexOf(currentUri)
        Logger.logInfo(
            "OpenIntent",
            "imageIntent uris=${allUris.size} index=$index path=${path.name}",
        )
        return ImageViewerActivity.createIntent(context, allUris, index)
    }

    private fun musicIntent(
        context: Context,
        path: AppPath,
        mimeType: MimeType,
        siblings: List<AppPath>
    ): Intent? {
        val uri = localFileUriOrNull(path) ?: return null
        val playlistUris = siblings.mapNotNull { localFileUriOrNull(it) }
            .map(Uri::toString)
        val target = MusicPlaybackContract.createIntent(
            context,
            if (playlistUris.isEmpty()) listOf(uri.toString()) else playlistUris,
            uri.toString(),
        ).apply {
            setDataAndType(uri, mimeType.value.takeIf { it.isNotBlank() })
        }
        return MediaPlaybackGateActivity.createIntent(context, target, isAudio = true)
    }

    private fun localFileUriOrNull(path: AppPath): Uri? {
        val legacyPath = runCatching { path.toLegacyPathOrNull() }.getOrNull() ?: return null
        if (legacyPath.isArchivePath) {
            return null
        }
        val filePath = legacyPath.toString()
        if (!filePath.startsWith("/")) {
            return null
        }
        return Uri.fromFile(File(filePath))
    }

    private const val MAX_INTENT_PLAYLIST_SIZE = 200
    private const val EXTRA_VIDEO_LIST = "video_list"
    private const val EXTRA_VIDEO_LIST_IS_EXPLICIT = "video_list_is_explicit"
}
