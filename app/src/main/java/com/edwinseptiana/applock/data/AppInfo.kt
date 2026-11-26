package com.edwinseptiana.applock.data

import android.graphics.drawable.Drawable

/**
 * Data class yang merepresentasikan informasi aplikasi yang terinstal.
 */
data class AppInfo(
    val appName: String,
    val packageName: String,
    val icon: Drawable,
    var isLocked: Boolean = false,
    var timeoutMinutes: Int = 0 // 0 = Kunci saat keluar (default), >0 = batas menit (misal 30)
)
