// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.tools

import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.addTextChangedListener
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.wisso.wizefiles.feature.filebrowser.FileListActivity
import com.wisso.wizefiles.storage.path.LocalAppPath
import com.wisso.wizefiles.util.extraPath
import rikka.shizuku.Shizuku

/**
 * Optional Shizuku-powered tools: full app backups (APK + data), freezing
 * (disable/enable) apps, clearing app data and silent APK installs.
 * Everything here runs shell commands inside a Shizuku user service and is
 * fully gated on Shizuku being installed, running and authorized.
 */
class ShizukuToolsActivity : AppCompatActivity() {

    private data class AppEntry(val label: String, val packageName: String, val enabled: Boolean)

    private lateinit var statusView: TextView
    private lateinit var container: LinearLayout
    private lateinit var searchField: EditText
    private val apps = mutableListOf<AppEntry>()
    private var busy = false
    private var shellBinder: IBinder? = null
    private val shellConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            shellBinder = service
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            shellBinder = null
        }
    }
    private val shellArgs: Shizuku.UserServiceArgs by lazy {
        Shizuku.UserServiceArgs(ComponentName(this, AdvShellService::class.java))
    }

    private val permissionListener = object : Shizuku.OnRequestPermissionResultListener {
        override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
            runOnUiThread {
                refreshStatus()
                if (grantResult == PackageManager.PERMISSION_GRANTED) { loadApps(); bindShellService() }
            }
        }
    }

    private val silentInstallLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) silentInstall(uri)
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
            text = "ابزار Shizuku"
            textSize = 20f
        })
        root.addView(TextView(this).apply {
            text = "این ابزار برای بکاپ کامل دیتای برنامه‌ها، غیرفعال‌کردن برنامه‌ها و نصب بی‌صدا به Shizuku نیاز دارد. اگر Shizuku نصب و فعال نیست، فقط وضعیت نمایش داده می‌شود."
            textSize = 13f
            setPadding(0, (6 * density).toInt(), 0, 0)
        })
        statusView = TextView(this).apply {
            textSize = 14f
            setPadding(0, padding, 0, 0)
        }
        root.addView(statusView)
        root.addView(actionButton("درخواست مجوز Shizuku") { requestPermission() })
        root.addView(actionButton("نصب بی‌صدای APK (با Shizuku)") {
            if (requireReady()) silentInstallLauncher.launch("application/vnd.android.package-archive")
        })
        root.addView(actionButton("راهنمای فعال‌سازی") { showGuide() })
        root.addView(actionButton("مرکز دسترسی و مجوزها") {
            startActivity(Intent(this, AccessCenterActivity::class.java))
        })
        searchField = EditText(this).apply {
            hint = "جست‌وجوی برنامه…"
            setSingleLine(true)
            setPadding(0, (12 * density).toInt(), 0, 0)
        }
        searchField.addTextChangedListener { renderApps() }
        root.addView(searchField)
        container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, padding, 0, 0)
        }
        root.addView(container)
        setContentView(ScrollView(this).apply { addView(root) })
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        runCatching { Shizuku.addRequestPermissionResultListener(permissionListener) }
        refreshStatus()
        bindShellService()
        loadApps()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    override fun onDestroy() {
        runCatching { Shizuku.removeRequestPermissionResultListener(permissionListener) }
        runCatching { Shizuku.unbindUserService(shellArgs, shellConnection, false) }
        super.onDestroy()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun actionButton(label: String, onClick: () -> Unit): Button {
        val density = resources.displayMetrics.density
        return Button(this).apply {
            text = label
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (10 * density).toInt() }
            setOnClickListener { onClick() }
        }
    }

    private fun shizukuInstalled(): Boolean = runCatching {
        packageManager.getPackageInfo("moe.shizuku.privileged.api", 0)
        true
    }.getOrDefault(false)

    private fun shizukuAlive(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    private fun shizukuGranted(): Boolean = runCatching {
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    private fun refreshStatus() {
        if (!::statusView.isInitialized) return
        val installed = shizukuInstalled()
        val alive = installed && shizukuAlive()
        val granted = alive && shizukuGranted()
        statusView.text = when {
            granted -> "Shizuku فعال و مجاز است. ابزارها آماده‌اند."
            alive -> "Shizuku در حال اجراست ولی هنوز مجوز داده نشده است. «درخواست مجوز» را بزنید."
            installed -> "Shizuku نصب است ولی در حال اجرا نیست. آن را از داخل خودش فعال کنید (معمولاً با اتصال ADB یا در گوشی روت‌شده با اپ Shizuku)."
            else -> "Shizuku نصب نیست. برای استفاده از بکاپ کامل دیتا و فریز برنامه‌ها باید برنامهٔ Shizuku را نصب و فعال کنید."
        }
    }

    private fun requireReady(): Boolean {
        refreshStatus()
        if (!shizukuInstalled()) {
            Toast.makeText(this, "Shizuku نصب نیست.", Toast.LENGTH_SHORT).show()
            return false
        }
        if (!shizukuAlive()) {
            Toast.makeText(this, "Shizuku در حال اجرا نیست.", Toast.LENGTH_SHORT).show()
            return false
        }
        if (!shizukuGranted()) {
            Toast.makeText(this, "مجوز Shizuku داده نشده است.", Toast.LENGTH_SHORT).show()
            return false
        }
        bindShellService()
        return true
    }

    private fun requestPermission() {
        if (!shizukuInstalled() || !shizukuAlive()) {
            refreshStatus()
            Toast.makeText(this, "ابتدا Shizuku را نصب و فعال کنید.", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching { Shizuku.requestPermission(1001) }
            .onFailure { error ->
                Toast.makeText(this, "خطا: ${error.message}", Toast.LENGTH_SHORT).show()
            }
    }

    private fun showGuide() {
        MaterialAlertDialogBuilder(this)
            .setTitle("فعال‌سازی Shizuku")
            .setMessage(
                "۱) برنامهٔ Shizuku را نصب کنید.\n" +
                    "۲) داخل Shizuku روی «Start» بزنید؛ در گوشی روت‌شده مستقیم شروع می‌شود.\n" +
                    "۳) در گوشی بدون روت، Shizuku نیاز به یک بار اتصال از کامپیوتر با دستور adb دارد (داخل خود برنامه Shizuku راهنمای قدم‌به‌قدم هست).\n" +
                    "۴) بعد به این‌جا برگردید و «درخواست مجوز» را بزنید.\n\n" +
                    "بدون Shizuku هیچ‌کدام از ابزارهای این صفحه اجرا نمی‌شوند و برنامه طبق روال عادی اندروید کار می‌کند."
            )
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    // ------------------------------------------------------------ shell runner

    private fun bindShellService() {
        if (shellBinder != null) return
        if (!shizukuGranted()) return
        runCatching { Shizuku.bindUserService(shellArgs, shellConnection) }
    }

    /** Runs a shell script inside the Shizuku user service process. Call from IO. */
    private fun runShell(script: String): Pair<Int, String> {
        val binder = shellBinder
            ?: throw IllegalStateException("سرویس Shizuku هنوز وصل نشده است؛ چند ثانیه بعد دوباره تلاش کنید")
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeString(script)
            val handled = binder.transact(AdvShellService.TRANSACTION_EXEC, data, reply, 0)
            if (!handled) throw IllegalStateException("سرویس Shizuku پاسخ نداد")
            reply.readException()
            return reply.readInt() to reply.readString().orEmpty()
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun runGuarded(label: String, script: String, onDone: () -> Unit = {}) {
        if (busy) return
        busy = true
        statusView.text = "در حال انجام: $label…"
        lifecycleScope.launch(Dispatchers.IO) {
            val (code, output) = runCatching { runShell(script) }
                .getOrElse { error -> -1 to (error.message ?: "اجرا نشد") }
            withContext(Dispatchers.Main) {
                busy = false
                statusView.text = if (code == 0) {
                    "انجام شد: $label"
                } else {
                    "خطا در «$label» (کد $code):\n${output.takeLast(800)}"
                }
                onDone()
            }
        }
    }

    // --------------------------------------------------------------------- apps

    private fun loadApps() {
        lifecycleScope.launch(Dispatchers.IO) {
            val pm = packageManager
            val loaded = runCatching {
                pm.getInstalledApplications(0)
                    .filter { (it.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0 }
                    .map { app ->
                        AppEntry(
                            label = pm.getApplicationLabel(app).toString(),
                            packageName = app.packageName,
                            enabled = runCatching {
                                pm.getApplicationEnabledSetting(app.packageName) !=
                                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                            }.getOrDefault(true)
                        )
                    }
                    .sortedBy { it.label.lowercase() }
            }.getOrDefault(emptyList())
            withContext(Dispatchers.Main) {
                apps.clear()
                apps.addAll(loaded)
                renderApps()
            }
        }
    }

    private fun renderApps() {
        if (!::container.isInitialized) return
        container.removeAllViews()
        val query = runCatching { searchField.text?.toString()?.trim()?.lowercase().orEmpty() }
            .getOrDefault("")
        val density = resources.displayMetrics.density
        val filtered = if (query.isEmpty()) {
            apps
        } else {
            apps.filter {
                it.label.lowercase().contains(query) || it.packageName.lowercase().contains(query)
            }
        }
        filtered.take(300).forEach { app ->
            val state = if (app.enabled) "" else " (غیرفعال)"
            container.addView(TextView(this).apply {
                text = "${app.label}$state\n${app.packageName}"
                textSize = 14f
                setPadding(0, (10 * density).toInt(), 0, (10 * density).toInt())
                setOnClickListener { showAppActions(app) }
            })
        }
    }

    private fun showAppActions(app: AppEntry) {
        val toggleLabel = if (app.enabled) "غیرفعال کردن (فریز)" else "فعال کردن"
        val items = arrayOf(
            "بکاپ کامل (APK + دیتا)",
            toggleLabel,
            "پاک‌کردن دیتای برنامه",
            "مشاهده فایل‌های دیتای برنامه",
            "لغو"
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(app.label)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> backupApp(app)
                    1 -> toggleApp(app)
                    2 -> confirmClearData(app)
                    3 -> openAppData(app)
                }
            }
            .show()
    }

    private fun backupDir(): File = File(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
        "AdvancedManager/ShizukuBackup"
    )

    private fun backupApp(app: AppEntry) {
        if (!requireReady()) return
        MaterialAlertDialogBuilder(this)
            .setTitle("بکاپ کامل ${app.label}")
            .setMessage(
                "برنامه متوقف می‌شود، فایل APK و پوشهٔ دیتای آن در مسیر زیر کپی می‌شود:\n" +
                    "${backupDir().absolutePath}\n\nادامه می‌دهید؟"
            )
            .setPositiveButton("بکاپ بگیر") { _, _ ->
                val dest = File(backupDir(), "${app.packageName}_${System.currentTimeMillis()}")
                val script = buildString {
                    append("am force-stop ${app.packageName}; ")
                    append("mkdir -p '${dest.absolutePath}/data'; ")
                    append("cp -r /data/data/${app.packageName}/. '${dest.absolutePath}/data/'; ")
                    append("APK_DIR=\$(pm path ${app.packageName} | head -n 1 | cut -d: -f2); ")
                    append("cp \"\$APK_DIR\" '${dest.absolutePath}/base.apk'; ")
                    append("echo BACKUP_OK")
                }
                runGuarded("بکاپ ${app.label}", script) { loadApps() }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun toggleApp(app: AppEntry) {
        if (!requireReady()) return
        val verb = if (app.enabled) "disable" else "enable"
        val label = "${if (app.enabled) "غیرفعال‌کردن" else "فعال‌کردن"} ${app.label}"
        runGuarded(label, "pm $verb ${app.packageName}") { loadApps() }
    }

    private fun confirmClearData(app: AppEntry) {
        if (!requireReady()) return
        MaterialAlertDialogBuilder(this)
            .setTitle("پاک‌کردن دیتا")
            .setMessage("تمام دیتای «${app.label}» پاک شود؟ این کار قابل برگشت نیست (مگر این‌که بکاپ داشته باشید).")
            .setPositiveButton("پاک کن") { _, _ ->
                runGuarded("پاک‌کردن دیتای ${app.label}", "pm clear ${app.packageName}") { loadApps() }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /**
     * Opens another app's private data folder (/data/data/<pkg>) as far as
     * Android allows: packed with `run-as` for debuggable apps, or directly
     * with tar when the Shizuku user service itself runs as root (Shizuku
     * started from root). The tar lands in Download/AdvancedManager/
     * ShizukuBackup/AppData and is opened in the file browser. Release apps
     * without root stay sealed by the Android sandbox — there is no public
     * API around per-app private directories.
     */
    private fun openAppData(app: AppEntry) {
        if (!requireReady()) return
        val exportDir = File(backupDir(), "AppData")
        val destFile = File(exportDir, "${app.packageName}_data.tar")
        val script = buildString {
            append("rm -f /data/local/tmp/appdata_dump.tar; ")
            append("if run-as ${app.packageName} /system/bin/sh -c 'tar -cf /data/local/tmp/appdata_dump.tar .' 2>/dev/null; then echo RUNAS_OK; ")
            append("elif tar -cf /data/local/tmp/appdata_dump.tar -C /data/data/${app.packageName} . 2>/dev/null; then echo ROOT_OK; ")
            append("else echo FAILED; fi; ")
            append("mkdir -p '${exportDir.absolutePath}'; ")
            append("cp /data/local/tmp/appdata_dump.tar '${destFile.absolutePath}' 2>/dev/null && echo COPIED_OK")
        }
        statusView.text = "در حال خواندن دیتای ${app.label}…"
        lifecycleScope.launch(Dispatchers.IO) {
            val (code, output) = runCatching { runShell(script) }
                .getOrElse { error -> -1 to (error.message ?: "اجرا نشد") }
            withContext(Dispatchers.Main) {
                if (code != 0 || "COPIED_OK" !in output) {
                    statusView.text = "خطا: دیتای «${app.label}» خوانده نشد. این برنامه debuggable نیست و سرویس Shizuku هم روت نیست؛ پوشه‌های /data/data بدون روت باز نمی‌شوند."
                    Toast.makeText(this@ShizukuToolsActivity, "خواندن دیتا ممکن نشد", Toast.LENGTH_SHORT).show()
                    return@withContext
                }
                statusView.text = "دیتای برنامه ذخیره شد:\n${destFile.absolutePath}"
                Toast.makeText(
                    this@ShizukuToolsActivity,
                    "فایل دیتای ${app.label} آماده شد",
                    Toast.LENGTH_SHORT
                ).show()
                startActivity(
                    Intent(this@ShizukuToolsActivity, FileListActivity::class.java)
                        .apply { extraPath = LocalAppPath(exportDir) }
                )
            }
        }
    }

    private fun silentInstall(uri: Uri) {
        if (!requireReady()) return
        statusView.text = "در حال آماده‌سازی نصب بی‌صدا…"
        lifecycleScope.launch(Dispatchers.IO) {
            val copied = runCatching {
                val dir = backupDir().apply { mkdirs() }
                val target = File(dir, "install_tmp.apk")
                contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(target).use { out -> input.copyTo(out) }
                } ?: error("خواندن فایل ممکن نشد")
                target
            }.getOrNull()
            withContext(Dispatchers.Main) {
                if (copied == null) {
                    statusView.text = "خطا در خواندن فایل APK."
                    return@withContext
                }
                runGuarded(
                    "نصب بی‌صدای APK",
                    "pm install -r -t '${copied.absolutePath}'"
                ) { loadApps() }
            }
        }
    }
}

 /**
  * Shizuku user service running inside the privileged (shell) process.
  * Shizuku instantiates it reflectively; the single-Binder constructor is
  * the documented entry point (the no-arg one is a harmless fallback).
  * Protocol: transaction [TRANSACTION_EXEC] with a String command in,
  * (exitCode, output) written back to the reply parcel.
  */
class AdvShellService : Binder {
    constructor() : super()
    constructor(binder: Binder) : super()

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code != TRANSACTION_EXEC) {
            return super.onTransact(code, data, reply, flags)
        }
        val script = data.readString().orEmpty()
        val (exitCode, output) = runScript(script)
        reply?.writeNoException()
        reply?.writeInt(exitCode)
        reply?.writeString(output)
        return true
    }

    private fun runScript(script: String): Pair<Int, String> {
        val process = ProcessBuilder("sh", "-c", script)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText()
        val exitCode = process.waitFor()
        // Keep the reply well below the Binder transaction size limit.
        return exitCode to output.takeLast(8000)
    }

    companion object {
        const val TRANSACTION_EXEC = 1
    }
}
