// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.filebrowser

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Environment
import com.wisso.wizefiles.util.extraPath
import com.wisso.wizefiles.storage.path.toAppPathOrNull
import com.wisso.wizefiles.storage.path.toAppPath
import android.util.TypedValue
import android.view.View
import android.widget.Toast
import android.provider.MediaStore
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import com.wisso.wizefiles.core.files.mime.MimeType
import com.wisso.wizefiles.core.files.mime.guessFromPath
import com.wisso.wizefiles.core.files.mime.iconRes
import com.wisso.wizefiles.settings.Settings
import com.wisso.wizefiles.storage.path.toLegacyPathOrNull
import com.wisso.wizefiles.util.valueCompat
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.wisso.wizefiles.R
import com.wisso.wizefiles.feature.about.AboutActivity
import com.wisso.wizefiles.feature.appmanager.AppManagerActivity
import com.wisso.wizefiles.feature.nearby.NearbyTransferActivity
import com.wisso.wizefiles.feature.internalviewer.InternalOpenIntents
import com.wisso.wizefiles.feature.mediapreview.MediaPreviewItem
import com.wisso.wizefiles.feature.share.LocalShareActivity
import com.wisso.wizefiles.feature.transfer.TransferCenterActivity
import com.wisso.wizefiles.settings.SettingsActivity
import com.wisso.wizefiles.storage.AddLanSmbServerActivity
import com.wisso.wizefiles.storage.StorageListActivity
import com.wisso.wizefiles.storagecleaner.StorageCleanerActivity
import com.wisso.wizefiles.storagecleaner.StorageDiskMapActivity
import com.wisso.wizefiles.storagecleaner.StorageUsageHistory
import com.wisso.wizefiles.feature.tools.DeepCleanActivity
import com.wisso.wizefiles.feature.tools.FolderSizesActivity
import com.wisso.wizefiles.feature.tools.ImageToolsActivity
import com.wisso.wizefiles.feature.tools.LanScannerActivity
import com.wisso.wizefiles.feature.tools.OcrActivity
import com.wisso.wizefiles.feature.tools.ShizukuToolsActivity
import com.wisso.wizefiles.feature.tools.AccessCenterActivity
import com.wisso.wizefiles.feature.audioplayer.AudioPlaybackRuntimeStore
import com.wisso.wizefiles.feature.audioplayer.AudioPlaybackSessionStore
import com.wisso.wizefiles.feature.audioplayer.AudioPlayerActivity
import com.wisso.wizefiles.feature.audioplayer.AudioPlayerIntents
import com.wisso.wizefiles.feature.audioplayer.MusicLibraryActivity
import com.wisso.wizefiles.feature.audioplayer.MusicHomeActivity
import com.wisso.wizefiles.feature.tools.SimilarPhotosActivity
import com.wisso.wizefiles.feature.tools.VideoToolsActivity
import com.wisso.wizefiles.recyclebin.RecycleBinEntry
import com.wisso.wizefiles.recyclebin.RecycleBinManager
import java.io.File
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.Executors

class HomeDashboardActivity : AppCompatActivity() {
    private val ioExecutor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.layout_home_dashboard)

        val root = findViewById<View>(android.R.id.content)
        HomeDashboardBinder.bindStorageUsage(root)

        val openBrowser = View.OnClickListener {
            startActivity(Intent(this, FileListActivity::class.java))
        }

        findViewById<View>(R.id.homeMenuButton)?.setOnClickListener {
            startActivity(Intent(this, FileListActivity::class.java).putExtra("open_drawer", true))
        }
        findViewById<View>(R.id.homeSearchButton)?.setOnClickListener { showHomeSearchDialog() }
        findViewById<View>(R.id.cardInternalStorage)?.setOnClickListener(openBrowser)
        findViewById<View>(R.id.cardSpaceAnalyzer)?.setOnClickListener {
            startActivity(Intent(this, StorageDiskMapActivity::class.java))
        }
        findViewById<View>(R.id.catImages)?.setOnClickListener {
            openMediaFolders(MediaKinds.KIND_IMAGES)
        }
        findViewById<View>(R.id.catMovies)?.setOnClickListener {
            openMediaFolders(MediaKinds.KIND_MOVIES)
        }
        findViewById<View>(R.id.catDocuments)?.setOnClickListener {
            openMediaFolders(MediaKinds.KIND_DOCUMENTS)
        }
        findViewById<View>(R.id.catMusic)?.setOnClickListener {
            openMediaFolders(MediaKinds.KIND_MUSIC)
        }
        findViewById<View>(R.id.catApps)?.setOnClickListener {
            startActivity(Intent(this, AppManagerActivity::class.java))
        }
        findViewById<View>(R.id.toolCleaner)?.setOnClickListener {
            startActivity(Intent(this, StorageCleanerActivity::class.java))
        }
        findViewById<View>(R.id.toolCloud)?.setOnClickListener {
            startActivity(Intent(this, StorageListActivity::class.java))
        }
        findViewById<View>(R.id.toolCompressed)?.setOnClickListener {
            openMediaFolders(MediaKinds.KIND_ARCHIVES)
        }
        findViewById<View>(R.id.toolSender)?.setOnClickListener {
            startActivity(Intent(this, NearbyTransferActivity::class.java))
        }
        findViewById<View>(R.id.toolNoteEditor)?.setOnClickListener { showQuickNoteEditorDialog() }
        findViewById<View>(R.id.toolNetwork)?.setOnClickListener {
            startActivity(Intent(this, AddLanSmbServerActivity::class.java))
        }
        findViewById<View>(R.id.toolRecycleBin)?.setOnClickListener { showRecycleBinDialog() }
        findViewById<View>(R.id.toolDownloader)?.setOnClickListener {
            startActivity(Intent(this, TransferCenterActivity::class.java))
        }
        findViewById<View>(R.id.toolViewOnPc)?.setOnClickListener {
            startActivity(Intent(this, LocalShareActivity::class.java))
        }
        findViewById<View>(R.id.toolPdf)?.setOnClickListener {
            startActivity(Intent(this, PdfToolsActivity::class.java))
        }
        setupMoreTools()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                MaterialAlertDialogBuilder(this@HomeDashboardActivity)
                    .setTitle(R.string.file_list_exit_confirmation_title)
                    .setPositiveButton(android.R.string.ok) { _, _ -> finish() }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
        })
    }

    override fun onResume() {
        super.onResume()
        loadPinnedFolders()
        loadRecentFiles()
        recordStorageUsageHistory()
    }

    private fun recordStorageUsageHistory() {
        runCatching {
            HomeDashboardBinder.currentStorageUsage()?.let { usage ->
                StorageUsageHistory.record(this, usage)
            }
        }
    }

    private fun setupMoreTools() {
        val container = findViewById<LinearLayout>(R.id.homeMoreToolsContainer) ?: return
        container.removeAllViews()
        // More tools as a thumbnail grid (4 per row), like the quick-tools card.
        val palette = intArrayOf(
            R.drawable.bg_tool_cleaner,
            R.drawable.bg_tool_cloud,
            R.drawable.bg_tool_compressed,
            R.drawable.bg_tool_sender,
            R.drawable.bg_tool_note,
            R.drawable.bg_tool_network,
            R.drawable.bg_tool_recycle,
            R.drawable.bg_tool_downloader,
            R.drawable.bg_tool_pc
        )
        val tools: List<Triple<Int, Int, Class<*>>> = listOf(
            Triple(R.string.tool_ocr, R.drawable.ic_text_control_normal_24dp, OcrActivity::class.java),
            Triple(R.string.tool_similar_photos, R.drawable.ic_copy_control_normal_24dp, SimilarPhotosActivity::class.java),
            Triple(R.string.tool_image_tools, R.drawable.ic_image_white_24dp, ImageToolsActivity::class.java),
            Triple(R.string.tool_video_tools, R.drawable.ic_video_white_24dp, VideoToolsActivity::class.java),
            Triple(R.string.tool_deep_clean, R.drawable.ic_bs_trash_24dp, DeepCleanActivity::class.java),
            Triple(R.string.tool_folder_sizes, R.drawable.ic_folder_white_24dp, FolderSizesActivity::class.java),
            Triple(R.string.tool_lan_scan, R.drawable.ic_search_control_normal_24dp, LanScannerActivity::class.java),
            Triple(R.string.tool_shizuku, R.drawable.ic_terminal_control_normal_24dp, ShizukuToolsActivity::class.java),
            Triple(R.string.tool_access_center, R.drawable.ic_lock_white_24dp, AccessCenterActivity::class.java),
            Triple(R.string.tool_music_library, R.drawable.ic_audio_white_24dp, MusicHomeActivity::class.java)
        )
        val tiles = tools.mapIndexed { index, (labelRes, iconRes, activityClass) ->
            toolTile(iconRes, palette[index % palette.size], getString(labelRes)) {
                startActivity(Intent(this, activityClass))
            }
        }.toMutableList()
        // Player shortcut next to the music library tile: reopens the audio
        // player on the active playback session, or the library when nothing
        // is playing yet (picking a track there opens the player).
        val musicLibraryIndex = tools.indexOfFirst { it.first == R.string.tool_music_library }
        val playerIndex = if (musicLibraryIndex >= 0) musicLibraryIndex + 1 else tools.size
        tiles.add(
            playerIndex,
            toolTile(
                R.drawable.ic_audio_equalizer_24dp,
                palette[playerIndex % palette.size],
                getString(R.string.tool_music_player)
            ) { openMusicPlayer() }
        )
        // Four columns keep the 11 tiles in tidy 4+4+3 rows (the two music
        // tiles sit side by side in the last row) instead of leaving the
        // music player alone stretched across a third 5-column row.
        val moreToolsColumns = 4
        tiles.chunked(moreToolsColumns).forEach { rowTiles ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            rowTiles.forEach { row.addView(it) }
            // Pad a short last row with invisible cells so its tiles keep the
            // same width as the rows above instead of stretching full-width.
            repeat(moreToolsColumns - rowTiles.size) {
                row.addView(
                    View(this@HomeDashboardActivity).apply { visibility = View.INVISIBLE },
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                )
            }
            container.addView(row)
        }
    }

    /**
     * Opens the music player: resumes the active playback session when one
     * exists, otherwise opens the music library so a track can be picked
     * (choosing a track there opens the player on it).
     */
    private fun openMusicPlayer() {
        val activeSessionId = AudioPlaybackRuntimeStore.activeSessionId()
        val session = AudioPlaybackSessionStore.get(activeSessionId)
        if (activeSessionId == null || session == null || session.items.isEmpty()) {
            startActivity(Intent(this, MusicLibraryActivity::class.java))
            return
        }
        val current = session.items[session.initialIndex.coerceIn(session.items.indices)]
        startActivity(
            Intent(this, AudioPlayerActivity::class.java)
                .setType(current.mimeType.value)
                .putExtra(AudioPlayerIntents.EXTRA_SESSION_ID, activeSessionId)
                .apply { extraPath = current.path }
        )
    }

    /** One grid tile in the more-tools section: colored icon box + label below. */
    private fun toolTile(icon: Int, iconBg: Int, label: String, onClick: () -> Unit): LinearLayout {
        val density = resources.displayMetrics.density
        fun dp(value: Float) = (value * density).toInt()
        val iconBox = FrameLayout(this).apply {
            background = resources.getDrawable(iconBg, theme)
            addView(
                ImageView(this@HomeDashboardActivity).apply {
                    setImageResource(icon)
                    imageTintList = ColorStateList.valueOf(0xFFFFFFFF.toInt())
                },
                FrameLayout.LayoutParams(dp(22f), dp(22f), android.view.Gravity.CENTER)
            )
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(4f), dp(8f), dp(4f), dp(8f))
            addView(iconBox, LinearLayout.LayoutParams(dp(44f), dp(44f)))
            addView(
                TextView(this@HomeDashboardActivity).apply {
                    text = label
                    textSize = 11f
                    setTextColor(0xFF212121.toInt())
                    gravity = android.view.Gravity.CENTER
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(0, dp(4f), 0, 0)
                },
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
            setOnClickListener { onClick() }
        }
    }

    private fun updateQuickCardVisibility() {
        val card = findViewById<View>(R.id.homeQuickCard) ?: return
        val pinnedCount = findViewById<LinearLayout>(R.id.homePinnedContainer)?.childCount ?: 0
        val recentCount = findViewById<LinearLayout>(R.id.homeRecentContainer)?.childCount ?: 0
        card.visibility = if (pinnedCount > 0 || recentCount > 0) View.VISIBLE else View.GONE
    }

    /**
     * One tappable list row: leading icon (colored circle when [iconBg] is
     * given, standalone file-type icon otherwise), title, optional subtitle,
     * and a trailing chevron so the row reads as an actionable option.
     */
    private fun listRow(
        icon: Int,
        iconBg: Int?,
        title: String,
        subtitle: String?,
        onClick: () -> Unit
    ): LinearLayout {
        val density = resources.displayMetrics.density
        fun dp(value: Float) = (value * density).toInt()
        val iconView = ImageView(this).apply {
            setImageResource(icon)
            if (iconBg != null) {
                imageTintList = ColorStateList.valueOf(0xFFFFFFFF.toInt())
            }
        }
        val iconBox: View = if (iconBg != null) {
            FrameLayout(this).apply {
                background = resources.getDrawable(iconBg, theme)
                addView(
                    iconView,
                    FrameLayout.LayoutParams(dp(22f), dp(22f), android.view.Gravity.CENTER)
                )
            }
        } else {
            iconView
        }
        val iconSize = if (iconBg != null) 40 else 36
        iconBox.layoutParams = LinearLayout.LayoutParams(dp(iconSize.toFloat()), dp(iconSize.toFloat())).apply {
            marginEnd = dp(10f)
        }
        val textColumn = LinearLayout(this@HomeDashboardActivity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(this@HomeDashboardActivity).apply {
                text = title
                textSize = 13f
                setTextColor(0xFF212121.toInt())
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            if (!subtitle.isNullOrBlank()) {
                addView(TextView(this@HomeDashboardActivity).apply {
                    text = subtitle
                    textSize = 11f
                    setTextColor(0xFF757575.toInt())
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
            }
        }
        val chevron = ImageView(this).apply {
            setImageResource(R.drawable.ic_chevron_right_24dp)
            layoutParams = LinearLayout.LayoutParams(dp(18f), dp(18f)).apply {
                marginStart = dp(6f)
            }
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            minimumHeight = dp(52f)
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
            background = rippleBackground()
            addView(iconBox)
            addView(textColumn)
            addView(chevron)
            setOnClickListener { onClick() }
        }
    }

    private fun rippleBackground(): android.graphics.drawable.Drawable? {
        val typed = TypedValue()
        if (!theme.resolveAttribute(android.R.attr.selectableItemBackground, typed, true) || typed.resourceId == 0) return null
        return resources.getDrawable(typed.resourceId, theme)
    }

    private fun folderLabelFor(path: String): String {
        val parent = File(path).parent ?: return ""
        val storageRoot = Environment.getExternalStorageDirectory().absolutePath
        return if (parent.startsWith(storageRoot)) {
            "حافظه داخلی" + parent.removePrefix(storageRoot)
        } else {
            parent
        }
    }

    /** Bookmarked folders act as the pinned folders on the home screen. */
    private fun loadPinnedFolders() {
        val container = findViewById<LinearLayout>(R.id.homePinnedContainer) ?: return
        val title = findViewById<TextView>(R.id.homePinnedTitle) ?: return
        val bookmarks = runCatching { Settings.BOOKMARK_DIRECTORIES.valueCompat }
            .getOrDefault(emptyList())
            .filter { bookmark ->
                bookmark.path.toLegacyPathOrNull()?.toFile()?.isDirectory == true
            }
            .take(6)
        container.removeAllViews()
        bookmarks.forEach { bookmark ->
            container.addView(
                listRow(
                    R.drawable.ic_file_type_directory, null, bookmark.name,
                    bookmark.path.toLegacyPathOrNull()?.let { folderLabelFor(it.toString()) }
                ) {
                    startActivity(
                        Intent(this, FileListActivity::class.java).apply {
                            extraPath = bookmark.path
                        }
                    )
                }
            )
        }
        val show = bookmarks.isNotEmpty()
        title.visibility = if (show) View.VISIBLE else View.GONE
        container.visibility = if (show) View.VISIBLE else View.GONE
        updateQuickCardVisibility()
    }

    private fun loadRecentFiles() {
        ioExecutor.execute {
            val recents = mutableListOf<CategoryFileItem>()
            runCatching {
                contentResolver.query(
                    MediaStore.Files.getContentUri("external"),
                    arrayOf(MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.DISPLAY_NAME),
                    null,
                    null,
                    "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
                )?.use { cursor ->
                    val dataColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATA)
                    val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                    while (cursor.moveToNext() && recents.size < 8) {
                        val path = cursor.getString(dataColumn) ?: continue
                        if (!File(path).isFile) continue
                        val name = cursor.getString(nameColumn) ?: File(path).name
                        recents.add(CategoryFileItem(path, name, MimeType.guessFromPath(name).value))
                    }
                }
            }
            runOnUiThread {
                if (!isFinishing && !isDestroyed) populateRecentFiles(recents)
            }
        }
    }

    private fun populateRecentFiles(recents: List<CategoryFileItem>) {
        val container = findViewById<LinearLayout>(R.id.homeRecentContainer) ?: return
        val title = findViewById<TextView>(R.id.homeRecentTitle) ?: return
        container.removeAllViews()
        recents.forEach { file ->
            container.addView(
                listRow(MimeType(file.mimeType).iconRes, null, file.name, folderLabelFor(file.path)) {
                    openFileWithViewer(file.path, file.mimeType)
                }
            )
        }
        val show = recents.isNotEmpty()
        title.visibility = if (show) View.VISIBLE else View.GONE
        container.visibility = if (show) View.VISIBLE else View.GONE
        updateQuickCardVisibility()
    }

    fun openPdfTools() {
        startActivity(Intent(this, PdfToolsActivity::class.java))
    }

    private fun showQuickNoteEditorDialog() {
        val notesDir = File(Environment.getExternalStorageDirectory(), "AdvancedManager/Notes")
        notesDir.mkdirs()
        val input = android.widget.EditText(this).apply {
            hint = "متن یادداشت خود را بنویسید…"
            minLines = 4
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
            setPadding(48, 32, 48, 32)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("ویرایشگر یادداشت")
            .setView(input)
            .setPositiveButton("ذخیره یادداشت") { _, _ ->
                val text = input.text?.toString().orEmpty()
                if (text.isBlank()) {
                    Toast.makeText(this, "یادداشت خالی است", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val fileName = "note_${System.currentTimeMillis()}.txt"
                val noteFile = File(notesDir, fileName)
                try {
                    noteFile.writeText(text)
                    Toast.makeText(this, "ذخیره شد: $fileName", Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {
                    Toast.makeText(this, "خطا در ذخیره یادداشت", Toast.LENGTH_SHORT).show()
                }
            }
            .setNeutralButton("یادداشت‌های ذخیره‌شده") { _, _ ->
                showCategoryList("یادداشت‌های ذخیره‌شده") {
                    notesDir.listFiles()
                        ?.filter { it.isFile && it.extension.lowercase() == "txt" }
                        ?.sortedByDescending { it.lastModified() }
                        ?.map { CategoryFileItem(it.absolutePath, it.name, "text/plain") }
                        ?: emptyList()
                }
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun showRecycleBinDialog() {
        ioExecutor.execute {
            // The real recycle bin lives in RecycleBinManager's roots
            // (.wizefiles_trash_bin, legacy .wizefiles_recycle_bin) — the old
            // .trash/.recycle folders never contained trashed files.
            val roots = listOf(
                RecycleBinManager.recycleBinRootPath,
                RecycleBinManager.legacyRecycleBinRootPath
            )
            val entries = roots
                .flatMap { root ->
                    runCatching { RecycleBinManager.listEntries(root) }
                        .getOrDefault(emptyList())
                        .map { entry -> entry to root }
                }
                .sortedByDescending { it.first.metadata.deletedAtMillis }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (entries.isEmpty()) {
                    MaterialAlertDialogBuilder(this)
                        .setTitle("سطل بازیافت")
                        .setMessage("سطل بازیافت خالی است.")
                        .setPositiveButton("پاک‌سازی فضا") { _, _ ->
                            startActivity(Intent(this, StorageCleanerActivity::class.java))
                        }
                        .setNegativeButton(R.string.close, null)
                        .show()
                    return@runOnUiThread
                }
                val labels = entries.map { (entry, _) ->
                    val folder = File(entry.metadata.originalPath).parent
                        ?: entry.metadata.originalPath
                    "${entry.metadata.displayName}\n📁 $folder"
                }.toTypedArray()
                MaterialAlertDialogBuilder(this)
                    .setTitle("سطل بازیافت (${entries.size})")
                    .setItems(labels) { _, which ->
                        val (entry, root) = entries[which]
                        showRecycleBinEntryActions(entry, root)
                    }
                    .setPositiveButton("بازگردانی همه") { _, _ ->
                        ioExecutor.execute {
                            val restored = roots.sumOf { root ->
                                runCatching { RecycleBinManager.restoreAll(root).successCount }
                                    .getOrDefault(0)
                            }
                            runOnUiThread {
                                if (!isFinishing && !isDestroyed) {
                                    Toast.makeText(
                                        this,
                                        "بازگردانی شد: $restored مورد",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        }
                    }
                    .setNeutralButton("حذف همه") { _, _ ->
                        MaterialAlertDialogBuilder(this)
                            .setTitle("سطل بازیافت")
                            .setMessage("همه موارد برای همیشه حذف شوند؟")
                            .setPositiveButton(android.R.string.ok) { _, _ ->
                                ioExecutor.execute {
                                    roots.forEach { root ->
                                        runCatching { RecycleBinManager.deleteAllPermanently(root) }
                                    }
                                    runOnUiThread {
                                        if (!isFinishing && !isDestroyed) {
                                            Toast.makeText(
                                                this,
                                                "همه موارد حذف شدند",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                }
                            }
                            .setNegativeButton(android.R.string.cancel, null)
                            .show()
                    }
                    .setNegativeButton(R.string.close, null)
                    .show()
            }
        }
    }

    private fun showRecycleBinEntryActions(entry: RecycleBinEntry, root: Path) {
        MaterialAlertDialogBuilder(this)
            .setTitle(entry.metadata.displayName)
            .setMessage(entry.metadata.originalPath)
            .setPositiveButton("بازگردانی") { _, _ ->
                ioExecutor.execute {
                    val ok = runCatching { RecycleBinManager.restore(entry.path, root) }.isSuccess
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        Toast.makeText(
                            this,
                            if (ok) {
                                "بازگردانی شد: ${entry.metadata.displayName}"
                            } else {
                                "خطا در بازگردانی ${entry.metadata.displayName}"
                            },
                            Toast.LENGTH_SHORT
                        ).show()
                        if (ok) showRecycleBinDialog()
                    }
                }
            }
            .setNeutralButton("حذف دائمی") { _, _ ->
                ioExecutor.execute {
                    val ok = runCatching {
                        RecycleBinManager.deletePermanently(entry.path, root)
                    }.isSuccess
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        Toast.makeText(
                            this,
                            if (ok) {
                                "حذف شد: ${entry.metadata.displayName}"
                            } else {
                                "خطا در حذف ${entry.metadata.displayName}"
                            },
                            Toast.LENGTH_SHORT
                        ).show()
                        if (ok) showRecycleBinDialog()
                    }
                }
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun showHomeSearchDialog() {
        val density = resources.displayMetrics.density
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                (20 * density).toInt(), (8 * density).toInt(),
                (20 * density).toInt(), 0
            )
        }
        val input = android.widget.EditText(this).apply {
            hint = getString(R.string.search)
            setSingleLine(true)
        }
        fun filterSpinner(labels: List<String>): Spinner = Spinner(this).apply {
            adapter = ArrayAdapter<String>(
                this@HomeDashboardActivity,
                android.R.layout.simple_spinner_item,
                labels
            ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        }
        val typeLabels = listOf("همه انواع", "تصاویر", "فیلم‌ها", "موسیقی", "اسناد", "فشرده‌ها")
        val typeExts: List<Set<String>?> = listOf(
            null, MediaKinds.imageExts, MediaKinds.videoExts,
            MediaKinds.audioExts, MediaKinds.docExts, MediaKinds.archiveExts
        )
        val sizeLabels = listOf("هر اندازه", "بیشتر از ۱ مگابایت", "بیشتر از ۱۰ مگابایت", "بیشتر از ۱۰۰ مگابایت")
        val sizeValues = listOf(0L, 1L shl 20, 10L shl 20, 100L shl 20)
        val dateLabels = listOf("همه زمان‌ها", "امروز", "۷ روز اخیر", "۳۰ روز اخیر")
        val dateDays = listOf(0L, 1L, 7L, 30L)
        val typeSpinner = filterSpinner(typeLabels)
        val sizeSpinner = filterSpinner(sizeLabels)
        val dateSpinner = filterSpinner(dateLabels)
        layout.addView(input)
        layout.addView(typeSpinner)
        layout.addView(sizeSpinner)
        layout.addView(dateSpinner)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.search)
            .setView(layout)
            .setPositiveButton(R.string.search) { _, _ ->
                val query = input.text?.toString()?.trim().orEmpty()
                val exts = typeExts[typeSpinner.selectedItemPosition.coerceIn(0, typeExts.lastIndex)]
                val minBytes = sizeValues[sizeSpinner.selectedItemPosition.coerceIn(0, sizeValues.lastIndex)]
                val days = dateDays[dateSpinner.selectedItemPosition.coerceIn(0, dateDays.lastIndex)]
                val modifiedAfter = if (days <= 0L) {
                    0L
                } else {
                    System.currentTimeMillis() - days * 24L * 60L * 60L * 1000L
                }
                showCategoryList("${getString(R.string.search)}: $query") {
                    val matches = mutableListOf<CategoryFileItem>()
                    searchFilesRecursive(
                        Environment.getExternalStorageDirectory(), query.lowercase(),
                        exts, minBytes, modifiedAfter, matches, 5, 0
                    )
                    matches
                }
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun searchFilesRecursive(
        dir: File,
        queryLower: String,
        exts: Set<String>?,
        minBytes: Long,
        modifiedAfter: Long,
        out: MutableList<CategoryFileItem>,
        maxDepth: Int,
        depth: Int
    ) {
        if (depth > maxDepth || out.size >= 100) return
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (out.size >= 100) return
            if (child.isDirectory) {
                if (!(child.name == "Android" && depth == 0)) {
                    searchFilesRecursive(
                        child, queryLower, exts, minBytes, modifiedAfter,
                        out, maxDepth, depth + 1
                    )
                }
            } else if (child.isFile &&
                child.name.lowercase().contains(queryLower) &&
                (exts == null || child.extension.lowercase() in exts) &&
                child.length() >= minBytes &&
                child.lastModified() >= modifiedAfter
            ) {
                out.add(
                    CategoryFileItem(
                        child.absolutePath, child.name,
                        MimeType.guessFromPath(child.name).value
                    )
                )
            }
        }
    }

    private fun formatEntryWithFolder(name: String, path: String): String {
        val parent = File(path).parent ?: return name
        val storageRoot = Environment.getExternalStorageDirectory().absolutePath
        val displayDir = if (parent.startsWith(storageRoot)) {
            "حافظه داخلی" + parent.removePrefix(storageRoot)
        } else {
            parent
        }
        return "$name\n📁 $displayDir"
    }

    private fun openMediaFolders(kind: String) {
        startActivity(MediaKinds.browserIntent(this, kind))
    }

    private fun showCategoryList(title: String, loader: () -> List<CategoryFileItem>) {
        ioExecutor.execute {
            val files = loader()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (files.isEmpty()) {
                    MaterialAlertDialogBuilder(this)
                        .setTitle(title)
                        .setMessage(R.string.empty_placeholder)
                        .setPositiveButton(android.R.string.ok, null)
                        .show()
                } else {
                    val labels = files.map { formatEntryWithFolder(it.name, it.path) }.toTypedArray()
                    MaterialAlertDialogBuilder(this)
                        .setTitle("$title (${files.size})")
                        .setItems(labels) { _, which -> openFileWithViewer(files[which].path, files[which].mimeType) }
                        .setNegativeButton(R.string.close, null)
                        .show()
                }
            }
        }
    }

    private fun openFileWithViewer(path: String, mimeType: String) {
        // Tapping a file displays it right away: use the built-in viewers
        // first (image/video preview, audio player, PDF/ebook/font viewers)
        // and only fall back to OpenFileActivity for archives/external apps.
        // (The app's provider is a custom DocumentsProvider-style provider,
        // so androidx FileProvider.getUriForFile cannot mint URIs for it.)
        val mime = MimeType(mimeType)
        val appPath = runCatching { Paths.get(path).toAppPath() }.getOrNull()
        val shownInternally = appPath != null && runCatching {
            val viewerIntent = InternalOpenIntents.create(this, MediaPreviewItem(appPath, mime))
            if (viewerIntent != null) {
                startActivity(viewerIntent)
                true
            } else {
                false
            }
        }.getOrDefault(false)
        if (shownInternally) return
        val result = runCatching {
            startActivity(OpenFileActivity.createIntent(Paths.get(path), mime))
        }
        if (result.isFailure) {
            Toast.makeText(this, "برنامه‌ای برای باز کردن این فایل یافت نشد", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        ioExecutor.shutdownNow()
    }
}
