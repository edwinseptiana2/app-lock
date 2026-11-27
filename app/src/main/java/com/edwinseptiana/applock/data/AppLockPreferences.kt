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
        private const val KEY_APP_TIMEOUT_PREFIX = "app_timeout_"
        private const val KEY_DEFAULT_TIMEOUT = "default_timeout"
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

    // ==================== App Timeout / Limits ====================

    fun setAppTimeout(packageName: String, minutes: Int) {
        prefs.edit().putInt(KEY_APP_TIMEOUT_PREFIX + packageName, minutes).apply()
    }

    fun getAppTimeout(packageName: String): Int {
        return prefs.getInt(KEY_APP_TIMEOUT_PREFIX + packageName, getDefaultTimeout())
    }

    fun setDefaultTimeout(minutes: Int) {
        prefs.edit().putInt(KEY_DEFAULT_TIMEOUT, minutes).apply()
    }

    fun getDefaultTimeout(): Int = prefs.getInt(KEY_DEFAULT_TIMEOUT, 0)

    // ==================== Parent Viewer ====================

    fun saveParentTargetIp(ip: String) {
        prefs.edit().putString("parent_target_ip", ip).apply()
    }

    fun getParentTargetIp(): String = prefs.getString("parent_target_ip", "") ?: ""

    fun saveParentTargetPin(pin: String) {
        prefs.edit().putString("parent_target_pin", pin).apply()
    }

    fun getParentTargetPin(): String = prefs.getString("parent_target_pin", "") ?: ""

    // ==================== Pertanyaan Keamanan (Recovery) ====================

    fun saveSecurityQuestion(question: String, answer: String) {
        prefs.edit()
            .putString("security_question", question)
            .putString("security_answer", answer.trim().lowercase())
            .apply()
    }

    fun getSecurityQuestion(): String? = prefs.getString("security_question", null)

    fun checkSecurityAnswer(inputAnswer: String): Boolean {
        val saved = prefs.getString("security_answer", null) ?: return false
        return saved.equals(inputAnswer.trim().lowercase(), ignoreCase = true)
    }

    fun isSecurityQuestionSet(): Boolean = getSecurityQuestion() != null

    // ==================== Biometric (Sidik Jari) ====================

    fun setBiometricEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("biometric_enabled", enabled).apply()
    }

    fun isBiometricEnabled(): Boolean = prefs.getBoolean("biometric_enabled", false)

    // ==================== Kamera Penyusup (Intruder Selfie) ====================

    fun setIntruderSelfieEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("intruder_selfie_enabled", enabled).apply()
    }

    fun isIntruderSelfieEnabled(): Boolean = prefs.getBoolean("intruder_selfie_enabled", false)
}
