// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.webdocument

import android.content.Context
import android.content.Intent
import com.wisso.wizefiles.core.files.model.FileItem
import com.wisso.wizefiles.feature.advancedformats.FileFormat
import com.wisso.wizefiles.core.files.mime.MimeType
import com.wisso.wizefiles.provider.archive.isArchivePath
import com.wisso.wizefiles.storage.path.AppPath
import com.wisso.wizefiles.storage.path.toLegacyPathOrNull
import com.wisso.wizefiles.util.extraPath

object WebDocumentViewerIntents {
    fun create(context: Context, current: FileItem): Intent? = create(context, current.path, current.mimeType)

    fun create(context: Context, path: AppPath, mimeType: MimeType): Intent? {
        val legacyPath = runCatching { path.toLegacyPathOrNull() }.getOrNull() ?: return null
        if (legacyPath.isArchivePath) return null
        val format = FileFormat.fromFileName(path.name) ?: FileFormat.fromMimeType(mimeType)
        if (format?.family != FileFormat.Family.WEB_DOCUMENT) return null
        return Intent(context, WebDocumentViewerActivity::class.java)
            .setType(mimeType.value)
            .apply { extraPath = path }
    }
}

