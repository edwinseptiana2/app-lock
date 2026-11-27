package com.edwinseptiana.applock.service

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import com.edwinseptiana.applock.data.AppLockPreferences
import com.edwinseptiana.applock.data.AppLockSession
import com.edwinseptiana.applock.util.AppLockHelper

/**
 * Layanan Aksesibilitas hemat daya untuk mendeteksi pembukaan aplikasi secara instan
 * dan mengunci ulang aplikasi berdasarkan batas waktu (misal: 30 menit).
 */
class AppLockAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "AppLockAccessibility"
        private val SYSTEM_PACKAGES = setOf(
            "com.android.systemui",
            "android",
            "com.google.android.inputmethod.latin",
            "com.touchtype.swiftkey",
            "com.samsung.android.honeyboard"
        )
    }

    private lateinit var preferences: AppLockPreferences
    private var lastPackage: String = ""
    private val periodicHandler = Handler(Looper.getMainLooper())

    private val periodicTimeoutChecker = object : Runnable {
        override fun run() {
            checkCurrentAppTimeout()
            periodicHandler.postDelayed(this, 15000L) // Cek setiap 15 detik jika user sedang aktif di dalam app
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    AppLockSession.lockAll()
                    lastPackage = ""
                    periodicHandler.removeCallbacks(periodicTimeoutChecker)
                }
                Intent.ACTION_USER_PRESENT, Intent.ACTION_SCREEN_ON -> {
                    periodicHandler.removeCallbacks(periodicTimeoutChecker)
                    periodicHandler.postDelayed(periodicTimeoutChecker, 15000L)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        preferences = AppLockPreferences(this)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        registerReceiver(screenReceiver, filter)
        periodicHandler.postDelayed(periodicTimeoutChecker, 15000L)
    }

    override fun onDestroy() {
        periodicHandler.removeCallbacks(periodicTimeoutChecker)
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        val eventType = event.eventType
        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            return
        }

        var packageNameStr = event.packageName?.toString()
        if (packageNameStr.isNullOrEmpty()) {
            packageNameStr = try {
                rootInActiveWindow?.packageName?.toString()
            } catch (_: Exception) {
                null
            }
        }

        if (packageNameStr.isNullOrEmpty()) return

        // Abaikan paket sistem (SystemUI, Keyboard, Android Framework) agar tidak mengacaukan sesi
        if (SYSTEM_PACKAGES.contains(packageNameStr) || packageNameStr.contains("inputmethod")) {
            return
        }

        // Jika user beralih dari aplikasi sebelumnya ke aplikasi lain
        if (lastPackage.isNotEmpty() && lastPackage != packageNameStr) {
            if (lastPackage == packageName) {
                // User beralih keluar dari AppLock (misal ke launcher/recent apps/aplikasi lain)
                AppLockSession.setSelfUnlocked(false)
            } else {
                val lastTimeout = preferences.getAppTimeout(lastPackage)
                AppLockSession.onAppSwitchedAway(lastPackage, lastTimeout)
            }
        }

        lastPackage = packageNameStr

        // Abaikan pengecekan lock screen untuk aplikasi AppLock sendiri (dikelola oleh MainActivity & selfVerifyLauncher)
        if (packageNameStr == packageName) return

        checkAndLockApp(packageNameStr)
    }

    private fun checkAndLockApp(targetPackage: String) {
        val hasPinOrPattern = preferences.isPinSet() || preferences.isPatternSet()
        if (!hasPinOrPattern) return

        val isLocked = preferences.isAppLocked(targetPackage)
        if (!isLocked) return

        val timeoutMinutes = preferences.getAppTimeout(targetPackage)
        val isUnlocked = AppLockSession.isAppUnlocked(targetPackage, timeoutMinutes)
        Log.d(TAG, "checkAndLockApp pkg=$targetPackage, isLocked=$isLocked, timeout=$timeoutMinutes, isUnlocked=$isUnlocked")

        if (!isUnlocked) {
            AppLockHelper.showLockScreen(this, targetPackage)
        }
    }

    private fun checkCurrentAppTimeout() {
        if (lastPackage.isNotEmpty() && lastPackage != packageName) {
            if (preferences.isAppLocked(lastPackage)) {
                val timeoutMinutes = preferences.getAppTimeout(lastPackage)
                if (timeoutMinutes > 0 && !AppLockSession.isAppUnlocked(lastPackage, timeoutMinutes)) {
                    AppLockHelper.showLockScreen(this, lastPackage)
                }
            }
        }
    }

    override fun onInterrupt() {}
}
