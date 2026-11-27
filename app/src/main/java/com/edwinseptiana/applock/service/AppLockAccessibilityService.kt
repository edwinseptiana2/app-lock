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
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import com.edwinseptiana.applock.data.AppLockPreferences
import com.edwinseptiana.applock.data.AppLockSession
import com.edwinseptiana.applock.util.AppLockHelper

/**
 * Layanan Aksesibilitas hemat daya untuk mendeteksi pembukaan aplikasi secara instan,
 * mencegah pencopotan pemasangan (Anti-Uninstall), dan mengunci ulang aplikasi.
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

        private val PACKAGE_INSTALLERS = setOf(
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.samsung.android.packageinstaller",
            "com.miui.packageinstaller",
            "com.coloros.packageinstaller",
            "com.oppo.packageinstaller",
            "com.vivo.packageinstaller"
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

        // 1. CEK UPAYA PENGHAPUSAN / PENCIPOTAN APPLOCK (ANTI-UNINSTALL)
        val isInstaller = PACKAGE_INSTALLERS.contains(packageNameStr) || packageNameStr.contains("packageinstaller")
        val isSettings = packageNameStr == "com.android.settings"

        if (isInstaller || isSettings) {
            if (checkAndBlockUninstallAttempt(packageNameStr)) {
                return
            }
        }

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

    /**
     * Memeriksa apakah jendela saat ini merupakan dialog pencopotan (uninstall) AppLock
     * atau percobaan menonaktifkan Device Admin. Jika ya, langsung batalkan ke HOME dan kunci layar!
     */
    private fun checkAndBlockUninstallAttempt(pkgName: String): Boolean {
        val root = try {
            rootInActiveWindow
        } catch (_: Exception) {
            null
        } ?: return false

        val texts = mutableListOf<String>()
        collectNodeTexts(root, texts)
        val content = texts.joinToString(" ").lowercase()

        val targetsAppLock = content.contains("applock") ||
                content.contains("app lock") ||
                content.contains(packageName.lowercase())

        val isUninstallAction = content.contains("uninstall") ||
                content.contains("copot") ||
                content.contains("hapus instalasi") ||
                content.contains("hapus pemasangan") ||
                content.contains("deactivate") ||
                content.contains("nonaktifkan")

        // Jika ada dialog konfirmasi pencopotan pemasangan AppLock
        if (targetsAppLock && isUninstallAction) {
            Log.w(TAG, "Upaya pencopotan AppLock terdeteksi! Membatalkan ke layar utama.")
            performGlobalAction(GLOBAL_ACTION_HOME)
            AppLockHelper.showLockScreen(this, packageName)
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(
                    this,
                    "🛡️ Proteksi Anti-Copot Aktif: Aplikasi AppLock dilindungi dari pencopotan pemasangan!",
                    Toast.LENGTH_LONG
                ).show()
            }
            return true
        }

        // Jika user mencoba mematikan Pengelola Perangkat (Device Admin) AppLock di pengaturan
        if (pkgName == "com.android.settings" &&
            (content.contains("device admin") || content.contains("pengelola perangkat") || content.contains("admin perangkat")) &&
            targetsAppLock) {
            Log.w(TAG, "Upaya penonaktifan Device Admin AppLock terdeteksi!")
            performGlobalAction(GLOBAL_ACTION_HOME)
            AppLockHelper.showLockScreen(this, packageName)
            return true
        }

        return false
    }

    private fun collectNodeTexts(node: AccessibilityNodeInfo?, list: MutableList<String>) {
        if (node == null || list.size > 80) return
        node.text?.let { list.add(it.toString()) }
        node.contentDescription?.let { list.add(it.toString()) }
        for (i in 0 until node.childCount) {
            collectNodeTexts(node.getChild(i), list)
        }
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
