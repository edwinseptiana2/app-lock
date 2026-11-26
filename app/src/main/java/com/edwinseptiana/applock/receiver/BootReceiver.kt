package com.edwinseptiana.applock.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.edwinseptiana.applock.data.AppLockPreferences
import com.edwinseptiana.applock.service.AppLockService

/**
 * Receiver untuk memulai AppLockService secara otomatis setelah device boot.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == "android.intent.action.QUICKBOOT_POWERON"
        ) {
            val prefs = AppLockPreferences(context)
            if (prefs.isServiceEnabled() && (prefs.isPinSet() || prefs.isPatternSet())) {
                val serviceIntent = Intent(context, AppLockService::class.java)
                context.startForegroundService(serviceIntent)
            }
        }
    }
}
