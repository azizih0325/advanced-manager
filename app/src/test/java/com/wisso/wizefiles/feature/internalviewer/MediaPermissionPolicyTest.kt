// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.internalviewer

import android.Manifest
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaPermissionPolicyTest {

    @Test
    fun `api 33 and above gates audio and video separately`() {
        assertEquals(
            Manifest.permission.READ_MEDIA_AUDIO,
            MediaPermissionPolicy.requiredPermission(isAudio = true, sdkInt = 33)
        )
        assertEquals(
            Manifest.permission.READ_MEDIA_VIDEO,
            MediaPermissionPolicy.requiredPermission(isAudio = false, sdkInt = 33)
        )
        assertEquals(
            Manifest.permission.READ_MEDIA_AUDIO,
            MediaPermissionPolicy.requiredPermission(isAudio = true, sdkInt = 36)
        )
        assertEquals(
            Manifest.permission.READ_MEDIA_VIDEO,
            MediaPermissionPolicy.requiredPermission(isAudio = false, sdkInt = 37)
        )
    }

    @Test
    fun `below api 33 both kinds use legacy storage permission`() {
        assertEquals(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            MediaPermissionPolicy.requiredPermission(isAudio = true, sdkInt = 32)
        )
        assertEquals(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            MediaPermissionPolicy.requiredPermission(isAudio = false, sdkInt = 30)
        )
    }
}
