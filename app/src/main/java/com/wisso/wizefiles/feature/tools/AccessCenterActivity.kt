// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.tools

import android.app.AppOpsManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.lifecycleScope
import com.wisso.wizefiles.feature.vault.FolderLockManagerActivity
import com.wisso.wizefiles.feature.vault.FolderLockStore
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

/**
 * Capability 5 (additive): access center. Shows, for every privilege level,
 * whether it is granted and exactly which app features need it, with direct
 * shortcuts to the matching system settings. Nothing else is changed.
 */
class AccessCenterActivity : AppCompatActivity() {

    private lateinit var root: LinearLayout
    private var rootStatusView: TextView? = null

    private val permissionListener = object : Shizuku.OnRequestPermissionResultListener {
        override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
            runOnUiThread { render() }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val density = resources.displayMetrics.density
        val padding = (16 * density).toInt()
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }
        setContentView(ScrollView(this).apply { addView(root) })
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "مرکز دسترسی و مجوزها"
        runCatching { Shizuku.addRequestPermissionResultListener(permissionListener) }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onDestroy() {
        runCatching { Shizuku.removeRequestPermissionResultListener(permissionListener) }
        super.onDestroy()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private data class AccessState(val ok: Boolean, val text: String)

    private fun render() {
        root.removeAllViews()
        heading("مرکز دسترسی و مجوزها")
        intro(
            "این‌جا مشخص است هر قابلیت برنامه به چه سطح دسترسی نیاز دارد. " +
                "وضعیت‌ها هر بار که به این صفحه برگردید تازه‌سازی می‌شوند."
        )

        // --------------------------------------------------------------- Shizuku
        val shizuku = shizukuState()
        section(
            "Shizuku",
            shizuku.ok,
            shizuku.text,
            "لازم برای: بکاپ کامل دیتای برنامه‌ها (APK + دیتا)، فریز/آنفریز برنامه‌ها، " +
                "پاک‌کردن دیتای برنامه، مشاهدهٔ دیتای برنامه و نصب بی‌صدای APK."
        )
        buttonRow("ابزارهای Shizuku") {
            startActivity(Intent(this, ShizukuToolsActivity::class.java))
        }
        if (!shizuku.ok) {
            buttonRow("درخواست مجوز Shizuku") { requestShizukuPermission() }
        }

        // ------------------------------------------------------------------ root
        heading("روت (Root)")
        rootStatusView = TextView(this).apply {
            textSize = 15f
            text = "در حال بررسی…"
        }
        root.addView(rootStatusView)
        body(
            "اگر گوشی روت باشد، سرویس Shizuku می‌تواند مستقیم به /data/data همهٔ برنامه‌ها " +
                "دسترسی داشته باشد و بکاپ کامل بدون محدودیت انجام می‌شود. " +
                "بدون روت و بدون Shizuku هیچ برنامه‌ای نمی‌تواند وارد پوشهٔ خصوصی برنامه‌های دیگر شود."
        )
        lifecycleScope.launch(Dispatchers.IO) {
            val rooted = suAvailable()
            withContext(Dispatchers.Main) {
                rootStatusView?.apply {
                    text = if (rooted) "● روت یافت شد (su موجود است)" else "○ روت یافت نشد"
                    setTextColor(Color.parseColor(if (rooted) "#2E7D32" else "#757575"))
                }
            }
        }

        // -------------------------------------------------------- all files access
        val allFiles = Environment.isExternalStorageManager()
        section(
            "دسترسی به همهٔ فایل‌ها",
            allFiles,
            if (allFiles) "● داده شده است" else "○ داده نشده است",
            "لازم برای ذخیره‌کردن و ویرایش فایل‌ها در پوشه‌های محافظت‌شدهٔ حافظه و " +
                "کامل‌کردن عملیات‌هایی که اندروید بدون آن اجازه نمی‌دهد."
        )
        if (!allFiles) {
            buttonRow("دادن دسترسی به همهٔ فایل‌ها") { openAllFilesSettings() }
        }

        // ------------------------------------------------------------ usage access
        val usage = usageAccessGranted()
        section(
            "دسترسی به آمار مصرف",
            usage,
            if (usage) "● داده شده است" else "○ داده نشده است",
            "لازم برای آمار دقیق حجم مصرفی هر برنامه در بخش تحلیل فضای ذخیره‌سازی."
        )
        if (!usage) {
            buttonRow("تنظیم دسترسی آمار مصرف") { openSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS) }
        }

        // ------------------------------------------------------------- notifications
        val notifications = NotificationManagerCompat.from(this).areNotificationsEnabled()
        section(
            "اعلان‌ها",
            notifications,
            if (notifications) "● روشن است" else "○ خاموش است",
            "لازم برای اعلان اشتراک‌گذاری محلی روی شبکه و اعلام درخواست‌های تأیید در مرورگر."
        )
        if (!notifications) {
            buttonRow("روشن‌کردن اعلان‌ها") {
                openSettings(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                })
            }
        }

        // ------------------------------------------------------------ battery exempt
        val batteryExempt = isIgnoringBatteryOptimizations()
        section(
            "معافیت از بهینه‌سازی باتری",
            batteryExempt,
            if (batteryExempt) "● معاف است" else "○ معاف نیست",
            "بدون این معافیت، سرویس اشتراک‌گذاری محلی و اسکن‌های پس‌زمینه ممکن است " +
                "توسط سیستم متوقف شوند."
        )
        if (!batteryExempt) {
            buttonRow("معافیت از بهینه‌سازی باتری") {
                openSettings(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            }
        }

        // -------------------------------------------------------------- folder locks
        val lockedCount = FolderLockStore.lockedPaths(this).size
        section(
            "قفل پوشه‌ها با اثرانگشت",
            lockedCount > 0,
            if (lockedCount > 0) "● $lockedCount پوشه قفل شده است" else "○ پوشه‌ای قفل نشده است",
            "پوشه‌هایی که انتخاب می‌کنید هنگام باز شدن با اثرانگشت یا قفل صفحه محافظت می‌شوند."
        )
        buttonRow("مدیریت پوشه‌های قفل‌شده") {
            startActivity(Intent(this, FolderLockManagerActivity::class.java))
        }
    }

    // ------------------------------------------------------------------ UI helpers

    private fun heading(text: String) {
        val density = resources.displayMetrics.density
        root.addView(TextView(this).apply {
            this.text = text
            textSize = 18f
            setPadding(0, (18 * density).toInt(), 0, (6 * density).toInt())
        })
    }

    private fun intro(text: String) {
        root.addView(TextView(this).apply {
            this.text = text
            textSize = 13f
        })
    }

    private fun body(text: String) {
        val density = resources.displayMetrics.density
        root.addView(TextView(this).apply {
            this.text = text
            textSize = 13f
            setPadding(0, (4 * density).toInt(), 0, 0)
        })
    }

    private fun section(title: String, ok: Boolean, status: String, description: String) {
        heading(title)
        root.addView(TextView(this).apply {
            textSize = 15f
            text = status
            setTextColor(Color.parseColor(if (ok) "#2E7D32" else "#EF6C00"))
        })
        body(description)
    }

    private fun buttonRow(label: String, onClick: () -> Unit) {
        val density = resources.displayMetrics.density
        root.addView(Button(this).apply {
            text = label
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (10 * density).toInt() }
            setOnClickListener { onClick() }
        })
    }

    // ------------------------------------------------------------------ checks

    private fun shizukuState(): AccessState {
        val installed = runCatching {
            packageManager.getPackageInfo("moe.shizuku.privileged.api", 0)
            true
        }.getOrDefault(false)
        if (!installed) return AccessState(false, "○ Shizuku نصب نیست")
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!alive) return AccessState(false, "○ نصب است ولی در حال اجرا نیست")
        val granted = runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        return if (granted) {
            AccessState(true, "● Shizuku فعال و مجاز است")
        } else {
            AccessState(false, "○ در حال اجراست ولی مجوز داده نشده است")
        }
    }

    private fun suAvailable(): Boolean {
        val candidates = listOf(
            "/system/bin/su", "/system/xbin/su", "/sbin/su", "/system/su",
            "/debug_ramdisk/su", "/data/adb/magisk", "/data/adb/ksu"
        )
        if (candidates.any { path -> runCatching { File(path).exists() }.getOrDefault(false) }) {
            return true
        }
        return runCatching {
            val process = ProcessBuilder("which", "su").redirectErrorStream(true).start()
            val found = process.waitFor() == 0
            process.destroy()
            found
        }.getOrDefault(false)
    }

    private fun usageAccessGranted(): Boolean = runCatching {
        val ops = getSystemService(AppOpsManager::class.java)
        ops.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            packageName
        ) == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    private fun isIgnoringBatteryOptimizations(): Boolean = runCatching {
        val power = getSystemService(PowerManager::class.java)
        power.isIgnoringBatteryOptimizations(packageName)
    }.getOrDefault(false)

    // ------------------------------------------------------------------ actions

    private fun requestShizukuPermission() {
        val installed = runCatching {
            packageManager.getPackageInfo("moe.shizuku.privileged.api", 0)
            true
        }.getOrDefault(false)
        val alive = installed && runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!alive) {
            Toast.makeText(this, "ابتدا Shizuku را نصب و فعال کنید.", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching { Shizuku.requestPermission(1002) }
            .onFailure { error ->
                Toast.makeText(this, "خطا: ${error.message}", Toast.LENGTH_SHORT).show()
            }
    }

    private fun openAllFilesSettings() {
        openSettings(
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                data = Uri.parse("package:$packageName")
            }
        )
    }

    private fun openSettings(action: String) = openSettings(Intent(action))

    private fun openSettings(intent: Intent) {
        runCatching { startActivity(intent) }.onFailure {
            Toast.makeText(this, "باز کردن تنظیمات ممکن نشد.", Toast.LENGTH_SHORT).show()
        }
    }
}
