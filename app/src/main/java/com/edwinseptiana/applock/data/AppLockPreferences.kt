package com.edwinseptiana.applock.data

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

/**
 * Manager untuk menyimpan dan mengelola preferensi AppLock.
 * - PIN pengguna
 * - Daftar package aplikasi yang dikunci
 * - Status service aktif/tidak
 */
class AppLockPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()

    companion object {
        private const val PREFS_NAME = "app_lock_prefs"
        private const val KEY_PIN = "pin_code"
        private const val KEY_LOCKED_APPS = "locked_apps"
        private const val KEY_SERVICE_ENABLED = "service_enabled"
        private const val KEY_USE_PATTERN = "use_pattern"
        private const val KEY_PATTERN = "pattern_code"
        private const val KEY_LOCK_TYPE = "lock_type" // "pin" or "pattern"
    }

    // ==================== PIN ====================

    fun savePin(pin: String) {
        prefs.edit().putString(KEY_PIN, pin).apply()
    }

    fun getPin(): String? = prefs.getString(KEY_PIN, null)

    fun isPinSet(): Boolean = getPin() != null

    // ==================== Pattern ====================

    fun savePattern(pattern: String) {
        prefs.edit().putString(KEY_PATTERN, pattern).apply()
    }

    fun getPattern(): String? = prefs.getString(KEY_PATTERN, null)

    fun isPatternSet(): Boolean = getPattern() != null

    // ==================== Lock Type ====================

    fun setLockType(type: String) {
        prefs.edit().putString(KEY_LOCK_TYPE, type).apply()
    }

    fun getLockType(): String = prefs.getString(KEY_LOCK_TYPE, "pin") ?: "pin"

    // ==================== Locked Apps ====================

    fun getLockedApps(): MutableSet<String> {
        val json = prefs.getString(KEY_LOCKED_APPS, null) ?: return mutableSetOf()
        val type = object : TypeToken<MutableSet<String>>() {}.type
        return gson.fromJson(json, type)
    }

    fun setLockedApps(apps: Set<String>) {
        val json = gson.toJson(apps)
        prefs.edit().putString(KEY_LOCKED_APPS, json).apply()
    }

    fun addLockedApp(packageName: String) {
        val apps = getLockedApps()
        apps.add(packageName)
        setLockedApps(apps)
    }

    fun removeLockedApp(packageName: String) {
        val apps = getLockedApps()
        apps.remove(packageName)
        setLockedApps(apps)
    }

    fun isAppLocked(packageName: String): Boolean {
        return getLockedApps().contains(packageName)
    }

    // ==================== Service Status ====================

    fun setServiceEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SERVICE_ENABLED, enabled).apply()
    }

    fun isServiceEnabled(): Boolean = prefs.getBoolean(KEY_SERVICE_ENABLED, false)
}
