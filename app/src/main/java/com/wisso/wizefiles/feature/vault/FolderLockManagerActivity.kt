// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.vault

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.wisso.wizefiles.R
import com.wisso.wizefiles.feature.filebrowser.FileListActivity
import com.wisso.wizefiles.storage.path.LocalAppPath
import com.wisso.wizefiles.storage.path.toLegacyPathOrNull
import com.wisso.wizefiles.ui.MaterialFeatureScreen
import com.wisso.wizefiles.ui.MaterialFeatureScreen.ButtonKind
import com.wisso.wizefiles.util.extraPath
import java.io.File

/**
 * Capability 5 (additive): manage biometric folder locks. Locked folders ask
 * for fingerprint/device-credential unlock when opened from the file browser
 * (see the guard in FileListFragment.navigateTo).
 */
class FolderLockManagerActivity : AppCompatActivity() {
    private lateinit var screen: MaterialFeatureScreen
    private var pendingPath: String? = null

    private val picker = registerForActivityResult(FileListActivity.OpenDirectoryContract()) { path ->
        val legacyPath = path?.toLegacyPathOrNull()
        if (legacyPath == null) {
            if (path != null) {
                Toast.makeText(
                    this,
                    "این پوشه قابل قفل‌کردن نیست (فقط پوشه‌های روی حافظهٔ گوشی).",
                    Toast.LENGTH_LONG
                ).show()
            }
            return@registerForActivityResult
        }
        pendingPath = legacyPath.toString()
        showConfirmDialog()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        screen = MaterialFeatureScreen(this, R.string.folder_lock_title)
        screen.install()
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onSupportNavigateUp(): Boolean {
        onBackPressedDispatcher.onBackPressed()
        return true
    }

    private fun render() {
        screen.clear()
        screen.intro(
            "پوشه‌هایی که انتخاب می‌کنید هنگام باز شدن با اثرانگشت یا قفل صفحه محافظت می‌شوند. " +
                "پس از هر بار باز کردن، تا پنج دقیقه بدون پرسش دوباره وارد آن‌ها می‌شوید.",
            R.drawable.ic_lock_control_normal_24dp
        )
        val locked = FolderLockStore.lockedPaths(this).sorted()
        if (locked.isEmpty()) {
            screen.card { text("هنوز پوشه‌ای قفل نشده است.") }
        } else {
            locked.forEach { pathString -> folderCard(pathString) }
        }
        screen.card {
            button("افزودن پوشه برای قفل") { picker.launch(null) }
        }
    }

    private fun folderCard(pathString: String) {
        screen.card {
            heading(File(pathString).name.ifBlank { pathString })
            text(pathString)
            button("باز کردن") { openFolder(pathString) }
            button("حذف قفل", ButtonKind.OUTLINED) {
                FolderLockStore.unlock(this@FolderLockManagerActivity, pathString)
                render()
            }
        }
    }

    private fun openFolder(pathString: String) {
        val file = File(pathString)
        fun openNow() {
            if (isFinishing) return
            startActivity(
                Intent(this, FileListActivity::class.java).apply {
                    extraPath = LocalAppPath(file)
                }
            )
        }
        val path = runCatching { java.nio.file.Paths.get(pathString) }.getOrNull()
        if (path != null && !FolderLockStore.isSessionUnlocked(this, path)) {
            FolderLockAuthenticator.authenticate(this, file.name) {
                FolderLockStore.markUnlocked(this, path)
                openNow()
            }
        } else {
            openNow()
        }
    }

    private fun showConfirmDialog() {
        val pathString = pendingPath ?: return
        pendingPath = null
        MaterialAlertDialogBuilder(this)
            .setTitle("قفل‌کردن پوشه")
            .setMessage(
                "«${File(pathString).name}» قفل شود؟\n$pathString\n\n" +
                    "از این به بعد برای باز کردن آن اثرانگشت یا قفل صفحه خواسته می‌شود."
            )
            .setPositiveButton("قفل کن") { _, _ ->
                FolderLockStore.lock(this, pathString)
                render()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun heading(value: String) = screen.heading(value)
    private fun text(value: String) = screen.text(value)
    private fun selectable(value: String) = screen.selectable(value)
    private fun button(label: String, kind: ButtonKind = ButtonKind.PRIMARY, action: () -> Unit) =
        screen.button(label, kind, action)
}
