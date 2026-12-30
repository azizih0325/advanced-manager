// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.pdfviewer

import android.content.Context
import android.content.Intent
import com.wisso.wizefiles.core.files.model.FileItem
import com.wisso.wizefiles.feature.internalviewer.InternalOpenPolicy
import com.wisso.wizefiles.core.files.mime.MimeType
import com.wisso.wizefiles.provider.archive.isArchivePath
import com.wisso.wizefiles.storage.path.AppPath
import com.wisso.wizefiles.storage.path.toLegacyPathOrNull
import com.wisso.wizefiles.util.extraPath

object PdfViewerIntents {
    fun create(context: Context, current: FileItem): Intent? =
        create(context, current.path, current.mimeType)

    fun create(context: Context, path: AppPath, mimeType: MimeType): Intent? {
        val legacyPath = try {
            path.toLegacyPathOrNull()
        } catch (_: RuntimeException) {
            null
        } ?: return null
        if (
            InternalOpenPolicy.targetFor(
                mimeType,
                legacyPath.isArchivePath,
                path.name
            ) != InternalOpenPolicy.Target.PDF_VIEWER
        ) {
            return null
        }
        return Intent(context, PdfViewerActivity::class.java)
            .setType(PDF_MIME_TYPE)
            .apply { extraPath = path }
    }

    private const val PDF_MIME_TYPE = "application/pdf"
}
