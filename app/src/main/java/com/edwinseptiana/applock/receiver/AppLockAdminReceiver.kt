package com.edwinseptiana.applock.receiver

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast

/**
 * DeviceAdminReceiver untuk mencegah pencopotan pemasangan (uninstall)
 * aplikasi AppLock tanpa izin orang tua / PIN.
 */
class AppLockAdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Toast.makeText(context, "Proteksi Anti-Copot Pemasangan Aktif", Toast.LENGTH_SHORT).show()
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        Toast.makeText(context, "Proteksi Anti-Copot Pemasangan Dinonaktifkan", Toast.LENGTH_SHORT).show()
    }
}
