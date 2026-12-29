// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.filebrowser

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.text.format.Formatter
import android.widget.RemoteViews
import com.wisso.wizefiles.R

/**
 * Home-screen storage widget. Always reads usage through
 * [HomeDashboardBinder.currentStorageUsage] so the widget percentage uses
 * exactly the same single rounding rule as the in-app badges.
 */
class StorageWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (widgetId in appWidgetIds) {
            appWidgetManager.updateAppWidget(widgetId, buildViews(context))
        }
    }

    private fun buildViews(context: Context): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.storage_widget)
        val usage = HomeDashboardBinder.currentStorageUsage()
        val percent = usage?.percent ?: 0
        views.setTextViewText(R.id.widgetPercent, "$percent%")
        views.setProgressBar(R.id.widgetProgress, 100, percent, false)
        if (usage != null) {
            val used = Formatter.formatFileSize(context, usage.usedBytes)
            val total = Formatter.formatFileSize(context, usage.totalBytes)
            views.setTextViewText(R.id.widgetDetail, "$used / $total")
        } else {
            views.setTextViewText(R.id.widgetDetail, "")
        }
        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, HomeDashboardActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widgetRoot, openApp)
        return views
    }
}
