// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.internalviewer

import android.Manifest
import android.os.Build

/** Pure mapping from a playback kind + API level to the runtime permission that gates it. */
object MediaPermissionPolicy {

    fun requiredPermission(isAudio: Boolean, sdkInt: Int): String = when {
        sdkInt >= Build.VERSION_CODES.TIRAMISU -> if (isAudio) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_MEDIA_VIDEO
        }

        else -> Manifest.permission.READ_EXTERNAL_STORAGE
    }
}
