// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.filebrowser

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.wisso.wizefiles.R
import com.wisso.wizefiles.core.app.BaseThemedActivity
import com.wisso.wizefiles.feature.internalviewer.MediaPermissionPolicy
import androidx.core.content.IntentCompat
import dev.anilbeesetti.nextplayer.core.common.Logger
import com.wisso.wizefiles.util.getParcelableExtraSafe

/**
 * Translucent gate in front of internal/external audio and video playback.
 *
 * On first install no media permission has been granted yet, so tapping a
 * song or video in a folder (or on the home page) must ask for file access
 * first and only then start playback. When access was already granted —
 * all-files access or the media permission for this kind — playback starts
 * immediately with no prompt.
 */
class MediaPlaybackGateActivity : BaseThemedActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Logger.init(this)
        val target = intent.getParcelableExtraSafe<Intent>(EXTRA_TARGET)
            ?: IntentCompat.getParcelableExtra(intent, EXTRA_TARGET, Intent::class.java)
        Logger.logInfo(
            "OpenIntent",
            "gate created targetPresent=${target != null} " +
                "component=${target?.component} data=${target?.data}",
        )
        if (target == null) {
            Logger.logError("OpenIntent", "gate finished: target extra missing")
            finish()
            return
        }
        val isAudio = intent.getBooleanExtra(EXTRA_IS_AUDIO, false)
        Logger.logInfo(
            "OpenIntent",
            "gate isAudio=$isAudio hasAccess=${hasMediaAccess(isAudio)} " +
                "target=${target.component} data=${target.data}",
        )
        if (hasMediaAccess(isAudio)) {
            startPlayback(target)
            return
        }
        requestPermissions(
            arrayOf(MediaPermissionPolicy.requiredPermission(isAudio, Build.VERSION.SDK_INT)),
            REQUEST_MEDIA_PERMISSION,
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        Logger.logInfo(
            "OpenIntent",
            "gate permission result request=$requestCode " +
                "granted=${grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED} " +
                "results=${grantResults.toList()}",
        )
        val target = intent.getParcelableExtraSafe<Intent>(EXTRA_TARGET)
            ?: IntentCompat.getParcelableExtra(intent, EXTRA_TARGET, Intent::class.java)
        if (requestCode == REQUEST_MEDIA_PERMISSION &&
            target != null &&
            grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        ) {
            startPlayback(target)
            return
        }
        Toast.makeText(this, R.string.media_permission_denied_message, Toast.LENGTH_LONG).show()
        finish()
    }

    private fun startPlayback(target: Intent) {
        Logger.logInfo(
            "OpenIntent",
            "gate startPlayback component=${target.component} data=${target.data}",
        )
        runCatching { startActivity(target) }.onFailure { error ->
            Logger.logError("OpenIntent", "gate startPlayback failed: ${error.message}")
        }
        finish()
    }

    private fun hasMediaAccess(isAudio: Boolean): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            Environment.isExternalStorageManager()
        ) {
            return true
        }
        val permission = MediaPermissionPolicy.requiredPermission(isAudio, Build.VERSION.SDK_INT)
        return ContextCompat.checkSelfPermission(this, permission) ==
            PackageManager.PERMISSION_GRANTED
    }

    companion object {
        private const val REQUEST_MEDIA_PERMISSION = 4711
        private const val EXTRA_TARGET = "media_playback_gate.extra.TARGET"
        private const val EXTRA_IS_AUDIO = "media_playback_gate.extra.IS_AUDIO"

        fun createIntent(context: Context, target: Intent, isAudio: Boolean): Intent =
            Intent(context, MediaPlaybackGateActivity::class.java).apply {
                putExtra(EXTRA_TARGET, target)
                putExtra(EXTRA_IS_AUDIO, isAudio)
            }
    }
}
