// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.fontviewer

import android.content.Context
import android.content.Intent
import com.wisso.wizefiles.core.files.model.FileItem
import com.wisso.wizefiles.feature.internalviewer.FontOpenPolicy
import com.wisso.wizefiles.core.files.mime.MimeType
import com.wisso.wizefiles.storage.path.AppPath
import com.wisso.wizefiles.util.extraPath

object FontViewerIntents {
    fun create(context: Context, item: FileItem) = create(context, item.path, item.mimeType)
    fun create(context: Context, path: AppPath, mimeType: MimeType): Intent? {
        if (!FontOpenPolicy.supports(path.name, mimeType.value)) return null
        return Intent(context, FontViewerActivity::class.java).setType(mimeType.value).apply { extraPath = path }
    }
}
