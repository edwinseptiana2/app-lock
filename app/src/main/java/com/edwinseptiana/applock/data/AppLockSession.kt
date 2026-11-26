package com.edwinseptiana.applock.data

import java.util.Collections

/**
 * Menyimpan status sesi aplikasi yang sedang di-unlock sementara.
 * Bersifat thread-safe dan dibagikan antara Foreground Service dan Accessibility Service.
 */
object AppLockSession {

    private val unlockedApps: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())

    fun isAppUnlocked(packageName: String): Boolean {
        return unlockedApps.contains(packageName)
    }

    fun unlockApp(packageName: String) {
        unlockedApps.add(packageName)
    }

    fun lockApp(packageName: String) {
        unlockedApps.remove(packageName)
    }

    fun lockAll() {
        unlockedApps.clear()
    }
}
