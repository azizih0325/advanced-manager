// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.vault

import android.content.Context
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap

/**
 * Capability 5 (additive): biometric lock for user-chosen folders.
 *
 * Locked roots are stored as normalized absolute path strings. A folder is
 * considered locked when the target path equals a locked root or lives
 * underneath one. A successful unlock is remembered in memory for
 * [UNLOCK_TTL_MILLIS] so moving around inside the folder stays smooth.
 */
object FolderLockStore {
    private const val PREFS = "folder_locks"
    private const val KEY_LOCKED = "locked_paths"
    private const val UNLOCK_TTL_MILLIS = 5 * 60_000L

    private val sessionExpiry = ConcurrentHashMap<String, Long>()

    fun lockedPaths(context: Context): Set<String> =
        preferences(context).getStringSet(KEY_LOCKED, emptySet()).orEmpty()
            .mapTo(mutableSetOf()) { normalize(it) }

    fun lock(context: Context, path: Path) = setLocked(context, path.toString(), true)

    fun lock(context: Context, pathString: String) = setLocked(context, pathString, true)

    fun unlock(context: Context, pathString: String) = setLocked(context, pathString, false)

    fun isLocked(context: Context, path: Path): Boolean {
        val target = normalize(path.toString())
        return lockedPaths(context).any { root ->
            target == root || target.startsWith("$root/")
        }
    }

    fun markUnlocked(context: Context, path: Path) {
        val target = normalize(path.toString())
        val expiry = System.currentTimeMillis() + UNLOCK_TTL_MILLIS
        lockedPaths(context)
            .filter { root -> target == root || target.startsWith("$root/") }
            .forEach { sessionExpiry[it] = expiry }
    }

    fun isSessionUnlocked(context: Context, path: Path): Boolean {
        val target = normalize(path.toString())
        val now = System.currentTimeMillis()
        return lockedPaths(context)
            .filter { root -> target == root || target.startsWith("$root/") }
            .any { root -> (sessionExpiry[root] ?: 0L) > now }
    }

    private fun setLocked(context: Context, rawPath: String, locked: Boolean) {
        val path = normalize(rawPath)
        if (path.isBlank() || path == "/") return
        val updated = lockedPaths(context).toMutableSet()
        if (locked) updated += path else updated -= path
        preferences(context).edit().putStringSet(KEY_LOCKED, updated).apply()
        if (!locked) sessionExpiry.remove(path)
    }

    private fun preferences(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun normalize(path: String): String =
        if (path.length > 1) path.trimEnd('/') else path
}

/** Shows a strong-biometric (or device credential) prompt for [FolderLockStore] gates. */
object FolderLockAuthenticator {

    fun authenticate(activity: FragmentActivity, folderName: String, onSuccess: () -> Unit) {
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        val availability = BiometricManager.from(activity).canAuthenticate(authenticators)
        if (availability != BiometricManager.BIOMETRIC_SUCCESS) {
            Toast.makeText(
                activity,
                "برای باز کردن پوشهٔ قفل‌شده، اثرانگشت یا قفل صفحه تنظیم نشده است.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(
                    result: BiometricPrompt.AuthenticationResult
                ) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON &&
                        errorCode != BiometricPrompt.ERROR_CANCELED
                    ) {
                        Toast.makeText(activity, errString, Toast.LENGTH_LONG).show()
                    }
                }
            }
        )
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(
                    if (folderName.isBlank()) "باز کردن پوشهٔ قفل‌شده"
                    else "باز کردن «$folderName»"
                )
                .setSubtitle("برای ورود به این پوشه، هویت خود را تأیید کنید.")
                .setAllowedAuthenticators(authenticators)
                .build()
        )
    }
}
