package com.edwinseptiana.applock.data

import android.graphics.drawable.Drawable

/**
 * Data class yang merepresentasikan informasi aplikasi yang terinstal.
 */
data class AppInfo(
    val appName: String,
    val packageName: String,
    val icon: Drawable,
    var isLocked: Boolean = false
)
