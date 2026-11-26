package com.edwinseptiana.applock.service

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.view.accessibility.AccessibilityEvent
import com.edwinseptiana.applock.data.AppLockPreferences
import com.edwinseptiana.applock.data.AppLockSession
import com.edwinseptiana.applock.util.AppLockHelper

/**
 * Layanan Aksesibilitas untuk mendeteksi pembukaan aplikasi secara instan (0ms latency).
 * Android memanggil onAccessibilityEvent dengan TYPE_WINDOW_STATE_CHANGED sebelum jendela
 * aplikasi digambar di layar, memungkinkan LockScreenActivity langsung tampil.
 */
class AppLockAccessibilityService : AccessibilityService() {

    private lateinit var preferences: AppLockPreferences
    private var lastPackage: String = ""

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                AppLockSession.lockAll()
                lastPackage = ""
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        preferences = AppLockPreferences(this)
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        registerReceiver(screenReceiver, filter)
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return
        }

        val packageNameStr = event.packageName?.toString() ?: return

        // Abaikan diri sendiri
        if (packageNameStr == packageName) return

        // Jika user beralih dari aplikasi sebelumnya ke aplikasi lain, kunci kembali aplikasi sebelumnya
        if (lastPackage.isNotEmpty() && lastPackage != packageName && lastPackage != packageNameStr) {
            AppLockSession.lockApp(lastPackage)
        }

        lastPackage = packageNameStr

        // Jika proteksi tidak aktif atau PIN/pola belum diatur, abaikan
        if (!preferences.isServiceEnabled() || (!preferences.isPinSet() && !preferences.isPatternSet())) {
            return
        }

        // Cek apakah aplikasi ini dikunci dan belum di-unlock pada sesi ini
        if (preferences.isAppLocked(packageNameStr) && !AppLockSession.isAppUnlocked(packageNameStr)) {
            AppLockHelper.showLockScreen(this, packageNameStr)
        }
    }

    override fun onInterrupt() {}
}
