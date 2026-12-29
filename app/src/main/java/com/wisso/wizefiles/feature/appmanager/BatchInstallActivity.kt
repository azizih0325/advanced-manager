// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.appmanager

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.util.ArrayDeque

/**
 * Sequential batch APK installer: the user picks several APK files, then
 * each one is handed to the system installer in turn. Returning from one
 * installer screen automatically advances the queue to the next file.
 */
class BatchInstallActivity : AppCompatActivity() {

    private val queue = ArrayDeque<Uri>()
    private var totalCount = 0
    private var doneCount = 0
    private lateinit var statusView: TextView
    private lateinit var installButton: Button

    private val pickLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isEmpty()) return@registerForActivityResult
        queue.clear()
        queue.addAll(uris)
        totalCount = uris.size
        doneCount = 0
        installButton.isEnabled = true
        updateStatus()
    }

    private val installOneLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        // The system installer has been dismissed (installed or cancelled);
        // either way the queue moves on to the next APK.
        queue.pollFirst()
        doneCount++
        updateStatus()
        installNext()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val density = resources.displayMetrics.density
        val padding = (16 * density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }
        root.addView(TextView(this).apply {
            text = "نصب دسته‌ای APK"
            textSize = 20f
        })
        val pickButton = Button(this).apply {
            text = "انتخاب فایل‌های APK"
            textAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (12 * density).toInt() }
            setOnClickListener {
                pickLauncher.launch(arrayOf("application/vnd.android.package-archive"))
            }
        }
        root.addView(pickButton)
        installButton = Button(this).apply {
            text = "شروع نصب"
            textAllCaps = false
            isEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (8 * density).toInt() }
            setOnClickListener { installNext() }
        }
        root.addView(installButton)
        statusView = TextView(this).apply {
            textSize = 14f
            setPadding(0, padding, 0, 0)
        }
        root.addView(statusView)
        updateStatus()
        setContentView(ScrollView(this).apply { addView(root) })
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun updateStatus() {
        if (!::statusView.isInitialized) return
        statusView.text = when {
            queue.isEmpty() && totalCount == 0 ->
                "هنوز فایلی انتخاب نشده است."
            queue.isEmpty() ->
                "نصب همه فایل‌ها تمام شد ($totalCount فایل)."
            else -> buildString {
                append("در صف نصب: ${queue.size} فایل از $totalCount\n\n")
                queue.forEach { uri -> append("• ${displayName(uri)}\n") }
            }
        }
        if (::installButton.isInitialized) {
            installButton.isEnabled = queue.isNotEmpty()
        }
    }

    private fun displayName(uri: Uri): String {
        return runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        cursor.getString(0) ?: uri.lastPathSegment
                    } else {
                        uri.lastPathSegment
                    }
                }
        }.getOrNull() ?: uri.lastPathSegment ?: uri.toString()
    }

    private fun installNext() {
        val uri = queue.peekFirst() ?: run {
            updateStatus()
            return
        }
        updateStatus()
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            installOneLauncher.launch(intent)
        } catch (error: ActivityNotFoundException) {
            queue.pollFirst()
            doneCount++
            Toast.makeText(
                this,
                "نصب‌کننده پیدا نشد: ${displayName(uri)}",
                Toast.LENGTH_SHORT
            ).show()
            updateStatus()
            installNext()
        }
    }
}
