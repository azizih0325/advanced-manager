// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.internalviewer

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.wisso.wizefiles.core.files.mime.MimeType
import com.wisso.wizefiles.core.files.model.FileItem
import com.wisso.wizefiles.feature.ebook.EbookViewerIntents
import com.wisso.wizefiles.feature.fontviewer.FontViewerIntents
import com.wisso.wizefiles.feature.pdfviewer.PdfViewerIntents
import com.wisso.wizefiles.feature.webdocument.WebDocumentViewerIntents
import com.wisso.wizefiles.provider.archive.isArchivePath
import com.wisso.wizefiles.storage.path.AppPath
import com.wisso.wizefiles.storage.path.toLegacyPathOrNull
import dev.anilbeesetti.nextplayer.feature.player.PlayerActivity
import java.io.File

/**
 * Central router for all WizeFiles-owned file viewing surfaces.
 *
 * Audio and video playback is delegated to the integrated MXPro player
 * (MXPro's own VIEW-intent contract: ACTION_VIEW + data uri + the
 * "video_list" playlist extra). Images have no internal viewer anymore and
 * return null so callers fall back to an external gallery app.
 */
object InternalOpenIntents {
    fun create(context: Context, current: FileItem, siblings: List<FileItem>): Intent? =
        when (InternalOpenPolicy.targetAfterExtraction(current.mimeType, current.path.name)) {
            InternalOpenPolicy.Target.VIDEO_PREVIEW,
            InternalOpenPolicy.Target.AUDIO_PLAYER ->
                mxProIntent(context, current.path, current.mimeType, siblings.map { it.path })
            InternalOpenPolicy.Target.IMAGE_PREVIEW -> null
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

    fun createForMedia(context: Context, path: AppPath, mimeType: MimeType): Intent? {
        val target = InternalOpenPolicy.targetAfterExtraction(mimeType, path.name)
        return if (
            target == InternalOpenPolicy.Target.VIDEO_PREVIEW ||
            target == InternalOpenPolicy.Target.AUDIO_PLAYER
        ) {
            mxProIntent(context, path, mimeType, listOf(path))
        } else {
            null
        }
    }

    private fun mxProIntent(
        context: Context,
        path: AppPath,
        mimeType: MimeType,
        siblings: List<AppPath>
    ): Intent? {
        val uri = localFileUriOrNull(path) ?: return null
        val playlist = siblings.mapNotNull { localFileUriOrNull(it) }
        return Intent(context, PlayerActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = uri
            if (mimeType.value.isNotBlank()) {
                type = mimeType.value
            }
            // MXPro PlayerActivity playlist contract (PlayerApi.API_PLAYLIST).
            putExtra(EXTRA_VIDEO_LIST_IS_EXPLICIT, true)
            putParcelableArrayListExtra(
                EXTRA_VIDEO_LIST,
                ArrayList(if (playlist.isEmpty()) listOf(uri) else playlist)
            )
        }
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

    private const val EXTRA_VIDEO_LIST = "video_list"
    private const val EXTRA_VIDEO_LIST_IS_EXPLICIT = "video_list_is_explicit"
}
