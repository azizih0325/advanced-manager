// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.tools

import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Local-network device discovery: best-effort sweep of the current /24
 * subnet combined with the kernel ARP table. Results depend on the router
 * and network; some clients (with client isolation or sleeping radios) may
 * not appear.
 */
class LanScannerActivity : AppCompatActivity() {

    private lateinit var statusView: TextView
    private lateinit var container: LinearLayout
    private var scanning = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val density = resources.displayMetrics.density
        val padding = (16 * density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }
        root.addView(TextView(this).apply {
            text = "دستگاه‌های وای‌فای"
            textSize = 20f
        })
        root.addView(TextView(this).apply {
            text = "دستگاه‌های متصل به شبکهٔ محلی فعلی نمایش داده می‌شوند. نتیجه به روتر و تنظیمات شبکه بستگی دارد و ممکن است بعضی دستگاه‌ها دیده نشوند."
            textSize = 13f
            setPadding(0, (6 * density).toInt(), 0, 0)
        })
        root.addView(Button(this).apply {
            text = "اسکن شبکه"
            textAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (12 * density).toInt() }
            setOnClickListener { scan() }
        })
        statusView = TextView(this).apply {
            textSize = 14f
            setPadding(0, padding, 0, 0)
        }
        root.addView(statusView)
        container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, padding, 0, 0)
        }
        root.addView(container)
        setContentView(ScrollView(this).apply { addView(root) })
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    override fun onDestroy() {
        super.onDestroy()
    }

    private fun localIpv4(): Inet4Address? {
        val candidateNames = listOf("wlan0", "ap0", "eth0")
        var fallback: Inet4Address? = null
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces()?.toList().orEmpty() }
            .getOrDefault(emptyList())
        for (iface in interfaces.preferring(candidateNames)) {
            if (!iface.isUp || iface.isLoopback) continue
            for (addr in iface.inetAddresses) {
                if (addr is Inet4Address && !addr.isLoopbackAddress) {
                    if (addr.isSiteLocalAddress) {
                        if (iface.name in candidateNames) return addr
                        if (fallback == null) fallback = addr
                    }
                }
            }
        }
        return fallback
    }

    private fun List<NetworkInterface>.preferring(preferred: List<String>): List<NetworkInterface> =
        sortedBy { iface ->
            val idx = preferred.indexOf(iface.name)
            if (idx < 0) preferred.size else idx
        }

    private fun arpTable(): Map<String, String> {
        val map = HashMap<String, String>()
        runCatching {
            java.io.File("/proc/net/arp").readLines().drop(1).forEach { line ->
                val parts = line.trim().split(Regex("\\s+"))
                if (parts.size >= 4) {
                    val ip = parts[0]
                    val mac = parts[3]
                    if (mac != "00:00:00:00:00:00") map[ip] = mac
                }
            }
        }
        return map
    }

    private fun scan() {
        if (scanning) return
        scanning = true
        container.removeAllViews()
        val local = localIpv4()
        if (local == null) {
            scanning = false
            statusView.text = "شبکهٔ محلی پیدا نشد. به وای‌فای وصل شوید."
            return
        }
        statusView.text = "در حال اسکن شبکهٔ ${local.hostAddress}…"
        lifecycleScope.launch(Dispatchers.IO) {
            val localIp = local.hostAddress ?: ""
            val prefix = localIp.substringBeforeLast('.')
            val selfOctet = localIp.substringAfterLast('.').toIntOrNull() ?: -1
            val arp = arpTable()
            val candidates = sortedSetOf<String>()
            arp.keys.filter { it.startsWith("$prefix.") }.forEach { candidates.add(it) }
            val probePool = Executors.newFixedThreadPool(48)
            val done = AtomicInteger(0)
            val futures = mutableListOf<Future<Boolean>>()
            val hostIps = mutableListOf<Pair<String, Future<Boolean>>>()
            for (octet in 1..254) {
                if (octet == selfOctet) continue
                val ip = "$prefix.$octet"
                val future = probePool.submit<Boolean> {
                    val reachable = runCatching {
                        InetAddress.getByName(ip).isReachable(650)
                    }.getOrDefault(false)
                    val count = done.incrementAndGet()
                    if (count % 32 == 0 && !isFinishing && !isDestroyed) {
                        runOnUiThread { statusView.text = "در حال اسکن… $count میزبان بررسی شد." }
                    }
                    reachable
                }
                hostIps.add(ip to future)
                futures.add(future)
            }
            hostIps.forEach { (ip, future) ->
                val reachable = runCatching { future.get(10, TimeUnit.SECONDS) }.getOrDefault(false)
                if (reachable) candidates.add(ip)
            }
            probePool.shutdownNow()
            candidates.remove(localIp)
            val namePool = Executors.newFixedThreadPool(16)
            val results = candidates.sortedBy { it.substringAfterLast('.').toIntOrNull() ?: 999 }
                .map { ip ->
                    val nameFuture = namePool.submit<String> {
                        runCatching { InetAddress.getByName(ip).canonicalHostName }
                            .getOrDefault(ip)
                    }
                    val hostname = runCatching { nameFuture.get(1200, TimeUnit.MILLISECONDS) }
                        .getOrDefault(ip)
                    Triple(ip, hostname, arp[ip].orEmpty())
                }
            namePool.shutdownNow()
            withContext(Dispatchers.Main) {
                scanning = false
                render(localIp, results)
            }
        }
    }

    private fun render(localIp: String, results: List<Triple<String, String, String>>) {
        container.removeAllViews()
        statusView.text = if (results.isEmpty()) {
            "دستگاه دیگری در شبکه پیدا نشد."
        } else {
            "${results.size} دستگاه پیدا شد (آدرس شما: $localIp):"
        }
        val density = resources.displayMetrics.density
        results.forEach { (ip, hostname, mac) ->
            val label = hostname.takeIf { it.isNotBlank() && it != ip } ?: "دستگاه ناشناس"
            val text = buildString {
                append("$label\n$ip")
                if (mac.isNotBlank()) append(" • $mac")
            }
            container.addView(TextView(this).apply {
                this.text = text
                textSize = 14f
                setPadding(0, (10 * density).toInt(), 0, (10 * density).toInt())
            })
        }
    }
}
