// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.filebrowser

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.wisso.wizefiles.R
import com.wisso.wizefiles.storage.path.toAppPathOrNull
import com.wisso.wizefiles.util.extraPath
import java.io.File
import java.util.concurrent.Executors

/**
 * Lists, for one media category (images, movies, music, documents, archives), every folder
 * that contains files of that category. Tapping a folder opens it in the file manager,
 * still filtered to the category. This is what the home-screen category cards and the
 * drawer standard directories (Movies / Pictures / Music / Documents) open.
 */
class MediaFoldersActivity : AppCompatActivity() {

    private val executor = Executors.newSingleThreadExecutor()

    private lateinit var listAdapter: ArrayAdapter<String>

    /** Folders containing files of this category, with their matching-file counts. */
    private var folders: List<Pair<String, Int>> = emptyList()

    private var kind: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val categoryKind = intent.getStringExtra(MediaKinds.EXTRA_KIND)
            ?.takeIf { MediaKinds.extensionsFor(it) != null }
            ?: run {
                finish()
                return
            }
        kind = categoryKind
        val exts = MediaKinds.extensionsFor(categoryKind) ?: run {
            finish()
            return
        }

        supportActionBar?.title = getString(titleResFor(categoryKind))
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        listAdapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, mutableListOf())
        val listView = ListView(this).apply {
            adapter = listAdapter
            setOnItemClickListener { _, _, position, _ -> openFolder(position) }
        }
        val loadingView = TextView(this).apply {
            text = this@MediaFoldersActivity.getString(R.string.media_folders_searching)
            gravity = Gravity.CENTER
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(
                loadingView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
            addView(
                listView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }
        setContentView(container)

        executor.execute {
            val counts = runCatching {
                MediaFolderHelper.findMatchingFolderCounts(applicationContext, exts)
            }.getOrDefault(emptyMap())
            folders = counts.entries
                .sortedWith(
                    compareByDescending<Map.Entry<String, Int>> { it.value }
                        .thenBy { it.key.lowercase() }
                )
                .map { it.key to it.value }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                loadingView.visibility = View.GONE
                listAdapter.clear()
                if (folders.isEmpty()) {
                    listAdapter.add(getString(R.string.media_folders_empty))
                } else {
                    folders.forEach { (path, count) ->
                        val name = File(path).name.ifBlank { path }
                        listAdapter.add(
                            "$name\n$path • ${getString(R.string.media_folders_count, count)}"
                        )
                    }
                }
                listAdapter.notifyDataSetChanged()
            }
        }
    }

    private fun titleResFor(categoryKind: String): Int = when (categoryKind) {
        MediaKinds.KIND_IMAGES -> R.string.home_images
        MediaKinds.KIND_MOVIES -> R.string.home_movies
        MediaKinds.KIND_MUSIC -> R.string.home_music
        MediaKinds.KIND_DOCUMENTS -> R.string.home_documents
        MediaKinds.KIND_ARCHIVES -> R.string.home_compressed
        else -> R.string.app_name
    }

    private fun openFolder(position: Int) {
        val folder = folders.getOrNull(position)?.first ?: return
        val categoryKind = kind ?: return
        val appPath = folder.toAppPathOrNull() ?: return
        startActivity(
            Intent(this, FileListActivity::class.java)
                .putExtra(MediaKinds.EXTRA_KIND, categoryKind)
                .apply { extraPath = appPath }
        )
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }
}
