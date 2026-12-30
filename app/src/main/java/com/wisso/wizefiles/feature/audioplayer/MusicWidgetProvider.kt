// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.audioplayer

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.wisso.wizefiles.R

/**
 * Home-screen music widget (drawer "Widgets" item): track title/artist plus
 * previous / play-pause / next transport. Button taps are forwarded to the
 * playback service through a short-lived [AudioPlaybackController]; the
 * playback service refreshes the widget on track and play-state changes.
 */
class MusicWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        appWidgetIds.forEach { widgetId ->
            updateWidget(context, appWidgetManager, widgetId, playing = null)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (
            action != ACTION_PLAY_PAUSE &&
            action != ACTION_NEXT &&
            action != ACTION_PREVIOUS
        ) {
            return
        }
        val appContext = context.applicationContext
        val controller = AudioPlaybackController(appContext)
        controller.connect(
            onReady = {
                when (action) {
                    ACTION_PLAY_PAUSE -> controller.togglePlayPause()
                    ACTION_NEXT -> controller.next()
                    else -> controller.previous()
                }
                updateAll(appContext, playing = controller.isPlaying())
                controller.release()
            },
            onError = { runCatching { controller.release() } }
        )
    }

    companion object {
        const val ACTION_PLAY_PAUSE = "com.wisso.wizefiles.action.WIDGET_PLAY_PAUSE"
        const val ACTION_NEXT = "com.wisso.wizefiles.action.WIDGET_NEXT"
        const val ACTION_PREVIOUS = "com.wisso.wizefiles.action.WIDGET_PREVIOUS"

        fun updateAll(context: Context, playing: Boolean? = null) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, MusicWidgetProvider::class.java)
            )
            ids.forEach { widgetId -> updateWidget(context, manager, widgetId, playing) }
        }

        private fun updateWidget(
            context: Context,
            manager: AppWidgetManager,
            widgetId: Int,
            playing: Boolean?
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_music)
            val session = AudioPlaybackRuntimeStore.activeSessionId()
                ?.let { sessionId -> AudioPlaybackSessionStore.get(sessionId) }
            val item = session?.items?.getOrNull(session.initialIndex)
            views.setTextViewText(
                R.id.widgetTitle,
                item?.userFacingName?.takeIf { it.isNotBlank() }
                    ?: context.getString(R.string.music_home_title)
            )
            views.setTextViewText(
                R.id.widgetArtist,
                item?.mimeType?.value?.orEmpty().orEmpty()
            )
            views.setImageViewResource(
                R.id.widgetPlayPause,
                if (playing == true) {
                    R.drawable.ic_audio_pause_24dp
                } else {
                    R.drawable.ic_audio_play_24dp
                }
            )
            views.setOnClickPendingIntent(
                R.id.widgetPrevious,
                broadcastIntent(context, ACTION_PREVIOUS, 7201)
            )
            views.setOnClickPendingIntent(
                R.id.widgetPlayPause,
                broadcastIntent(context, ACTION_PLAY_PAUSE, 7202)
            )
            views.setOnClickPendingIntent(
                R.id.widgetNext,
                broadcastIntent(context, ACTION_NEXT, 7203)
            )
            manager.updateAppWidget(widgetId, views)
        }

        private fun broadcastIntent(
            context: Context,
            action: String,
            requestCode: Int
        ): PendingIntent {
            val intent = Intent(context, MusicWidgetProvider::class.java).setAction(action)
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
