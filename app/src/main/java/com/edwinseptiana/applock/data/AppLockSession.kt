package com.edwinseptiana.applock.data

import java.util.Collections

/**
 * Menyimpan status sesi aplikasi yang sedang di-unlock sementara beserta batas waktu (timeout).
 */
object AppLockSession {

    // Map: packageName -> timestamp (milidetik) saat berhasil di-unlock
    private val unlockTimestamps: MutableMap<String, Long> = Collections.synchronizedMap(mutableMapOf())

    fun isAppUnlocked(packageName: String, timeoutMinutes: Int): Boolean {
        val unlockTime = unlockTimestamps[packageName] ?: return false
        if (timeoutMinutes <= 0) {
            // 0 = sesi aktif saat ini
            return true
        }

        val elapsedMillis = System.currentTimeMillis() - unlockTime
        val limitMillis = timeoutMinutes * 60 * 1000L
        if (elapsedMillis >= limitMillis) {
            // Waktu habis (misal sudah lewat 30 menit)! Kunci ulang kembali
            unlockTimestamps.remove(packageName)
            return false
        }
        return true
    }

    fun isAppUnlocked(packageName: String): Boolean {
        return unlockTimestamps.containsKey(packageName)
    }

    fun unlockApp(packageName: String) {
        unlockTimestamps[packageName] = System.currentTimeMillis()
    }

    fun lockApp(packageName: String) {
        unlockTimestamps.remove(packageName)
    }

    fun onAppSwitchedAway(packageName: String, timeoutMinutes: Int) {
        // Jika timeout <= 0 (kunci saat keluar), kunci langsung.
        // Jika timeout > 0 (misal 30 menit), biarkan tetap terbuka hingga 30 menit habis.
        if (timeoutMinutes <= 0) {
            unlockTimestamps.remove(packageName)
        }
    }

    // Status autentikasi mandiri AppLock (ketika user membuka aplikasi AppLock)
    @Volatile
    private var isAppLockSelfUnlocked: Boolean = false

    fun isSelfUnlocked(): Boolean = isAppLockSelfUnlocked

    fun setSelfUnlocked(unlocked: Boolean) {
        isAppLockSelfUnlocked = unlocked
    }

    fun lockAll() {
        unlockTimestamps.clear()
        isAppLockSelfUnlocked = false
    }
}
