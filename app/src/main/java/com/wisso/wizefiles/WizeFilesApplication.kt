// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles

import android.app.Application
import android.content.Context
import coil3.SingletonImageLoader
import com.wisso.wizefiles.feature.crashreport.CrashReportNotification
import com.wisso.wizefiles.feature.crashreport.CrashReportStore
import org.acra.ACRA.init
import org.acra.ACRA.isACRASenderServiceProcess
import dev.anilbeesetti.nextplayer.NextPlayerApplication
import org.acra.config.CoreConfigurationBuilder

class WizeFilesApplication : Application() {
    override fun attachBaseContext(base: Context?) {
        super.attachBaseContext(base)
        if (isACRASenderServiceProcess()) return

        val acraConfiguration = CoreConfigurationBuilder()
            .withBuildConfigClass(BuildConfig::class.java)
        init(this, acraConfiguration)
    }

    override fun onCreate() {
        super.onCreate()
        CrashReportNotification.createChannel(this)
        CrashReportStore.pruneExpired(this)
        // The integrated MXPro player (dev.anilbeesetti.nextplayer) starts its
        // own Koin graph and Coil image loader from its Application subclass.
        // This host Application remains the process entry point, so MXPro is
        // initialized alongside it; failures must never take the file manager down.
        runCatching {
            val mxProApplication = AttachedMxProApplication(this)
            mxProApplication.onCreate()
            SingletonImageLoader.setUnsafe(mxProApplication)
        }
    }
}

/** MXPro Application instance attached to the host application context. */
private class AttachedMxProApplication(context: Context) : NextPlayerApplication() {
    init {
        attachBaseContext(context)
    }
}
