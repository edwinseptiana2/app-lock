package com.edwinseptiana.applock.receiver

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.edwinseptiana.applock.util.AppLockHelper

/**
 * DeviceAdminReceiver untuk mencegah pencopotan pemasangan (uninstall)
 * aplikasi AppLock tanpa izin orang tua / PIN.
 */
class AppLockAdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Toast.makeText(context, "🛡️ Proteksi Anti-Copot Pemasangan Aktif", Toast.LENGTH_SHORT).show()
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        // Ketika ada upaya menonaktifkan Device Admin dari pengaturan sistem
        AppLockHelper.showLockScreen(context, context.packageName)
        return "⚠️ PERINGATAN KEAMANAN: Menonaktifkan Pengelola Perangkat akan mematikan proteksi anti-copot AppLock!"
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        Toast.makeText(context, "Proteksi Anti-Copot Pemasangan Dinonaktifkan", Toast.LENGTH_SHORT).show()
    }
}
