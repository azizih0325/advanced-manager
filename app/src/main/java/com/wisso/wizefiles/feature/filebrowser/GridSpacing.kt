// Copyright (C) 2026 Wize Soft (Wissam Shehadeh)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.filebrowser

import android.graphics.Rect
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import com.wisso.wizefiles.settings.Settings

/** Gap between grid items, in dp. The gap is split evenly on each side of an item. */
object GridSpacingPolicy {
    const val COMPACT = "compact"
    const val NORMAL = "normal"
    const val SPACIOUS = "spacious"

    fun gapDp(value: String?): Int = when (value) {
        COMPACT -> 4
        SPACIOUS -> 32
        else -> 16
    }
}

/** Applies the user-chosen grid spacing. Only used when the file list is in grid mode. */
class GridSpacingItemDecoration(
    private val adapter: FileListAdapter
) : RecyclerView.ItemDecoration() {

    override fun getItemOffsets(
        outRect: Rect,
        view: View,
        parent: RecyclerView,
        state: RecyclerView.State
    ) {
        if (adapter.viewType != FileViewType.GRID) {
            outRect.setEmpty()
            return
        }
        val gapPx = (GridSpacingPolicy.gapDp(Settings.FILE_LIST_GRID_SPACING.value) *
            parent.resources.displayMetrics.density / 2f).toInt()
        outRect.set(gapPx, gapPx, gapPx, gapPx)
    }
}

/** Scale applied to folder icons in grid mode, chosen from the folder icon zoom setting. */
object FolderIconZoomPolicy {
    const val SMALL = "small"
    const val NORMAL = "normal"
    const val LARGE = "large"

    fun scaleFor(value: String?): Float = when (value) {
        SMALL -> 0.8f
        LARGE -> 1.2f
        else -> 1f
    }
}
