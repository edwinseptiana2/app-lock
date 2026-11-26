package com.edwinseptiana.applock.ui

import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.text.TextUtils
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.edwinseptiana.applock.R
import com.edwinseptiana.applock.data.AppInfo
import com.edwinseptiana.applock.data.AppLockPreferences
import com.edwinseptiana.applock.data.AppLockSession
import com.edwinseptiana.applock.databinding.ActivityMainBinding
import com.edwinseptiana.applock.service.AppLockAccessibilityService
import com.edwinseptiana.applock.service.AppLockService

/**
 * Activity utama untuk mengelola penguncian aplikasi.
 * - Mengatur PIN/Pattern
 * - Memilih aplikasi yang akan dikunci
 * - Mengaktifkan/menonaktifkan service dan mengelola izin
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var preferences: AppLockPreferences
    private lateinit var adapter: AppListAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        preferences = AppLockPreferences(this)

        setupUI()
    }

    override fun onResume() {
        super.onResume()
        updateServiceStatus()
        updatePinStatus()
        checkPermissions()
    }

    private fun setupUI() {
        // Setup RecyclerView
        adapter = AppListAdapter { appInfo, isLocked ->
            if (isLocked) {
                preferences.addLockedApp(appInfo.packageName)
            } else {
                preferences.removeLockedApp(appInfo.packageName)
            }
        }
        binding.recyclerViewApps.layoutManager = LinearLayoutManager(this)
        binding.recyclerViewApps.adapter = adapter

        // Tombol Atur PIN
        binding.btnSetupPin.setOnClickListener {
            startActivity(Intent(this, SetupPinActivity::class.java))
        }

        // Toggle Service
        binding.switchService.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                if (!preferences.isPinSet() && !preferences.isPatternSet()) {
                    Toast.makeText(this, "Silakan atur PIN atau Pola terlebih dahulu", Toast.LENGTH_SHORT).show()
                    binding.switchService.isChecked = false
                    return@setOnCheckedChangeListener
                }
                if (!hasOverlayPermission()) {
                    Toast.makeText(this, "Wajib mengaktifkan izin 'Tampilkan di atas aplikasi lain'", Toast.LENGTH_LONG).show()
                    requestOverlayPermission()
                    binding.switchService.isChecked = false
                    return@setOnCheckedChangeListener
                }
                if (!hasUsageStatsPermission()) {
                    Toast.makeText(this, "Wajib mengaktifkan izin 'Akses Penggunaan'", Toast.LENGTH_LONG).show()
                    requestUsageStatsPermission()
                    binding.switchService.isChecked = false
                    return@setOnCheckedChangeListener
                }
                startAppLockService()
            } else {
                stopAppLockService()
            }
        }

        // Tombol-tombol izin
        binding.btnGrantOverlay.setOnClickListener {
            requestOverlayPermission()
        }

        binding.btnGrantUsageAccess.setOnClickListener {
            requestUsageStatsPermission()
        }

        binding.btnGrantAccessibility.setOnClickListener {
            requestAccessibilityPermission()
        }

        // Load daftar aplikasi
        loadInstalledApps()
    }

    private fun loadInstalledApps() {
        binding.progressBar.visibility = View.VISIBLE

        Thread {
            val pm = packageManager
            val installedApps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
            val lockedApps = preferences.getLockedApps()

            val appList = installedApps
                .filter { app ->
                    pm.getLaunchIntentForPackage(app.packageName) != null &&
                            app.packageName != packageName // Jangan tampilkan diri sendiri
                }
                .map { app ->
                    AppInfo(
                        appName = pm.getApplicationLabel(app).toString(),
                        packageName = app.packageName,
                        icon = pm.getApplicationIcon(app),
                        isLocked = lockedApps.contains(app.packageName)
                    )
                }
                .sortedWith(compareByDescending<AppInfo> { it.isLocked }.thenBy { it.appName })

            runOnUiThread {
                binding.progressBar.visibility = View.GONE
                adapter.submitList(appList)
            }
        }.start()
    }

    private fun updateServiceStatus() {
        val isRunning = preferences.isServiceEnabled()
        binding.switchService.isChecked = isRunning
        binding.tvServiceStatus.text = if (isRunning) "🟢 Perlindungan Aktif" else "🔴 Perlindungan Nonaktif"
    }

    private fun updatePinStatus() {
        val lockType = preferences.getLockType()
        val isSet = when (lockType) {
            "pattern" -> preferences.isPatternSet()
            else -> preferences.isPinSet()
        }
        binding.tvPinStatus.text = if (isSet) {
            "✅ ${if (lockType == "pattern") "Pola" else "PIN"} sudah diatur"
        } else {
            "⚠️ PIN/Pola belum diatur"
        }
    }

    private fun checkPermissions() {
        val hasOverlay = hasOverlayPermission()
        val hasUsage = hasUsageStatsPermission()
        val hasAccessibility = isAccessibilityServiceEnabled()

        // 1. Overlay
        if (hasOverlay) {
            binding.tvOverlayStatus.text = "✅ 1. Izin Tampilan di Atas Aplikasi (Aktif)"
            binding.btnGrantOverlay.visibility = View.GONE
        } else {
            binding.tvOverlayStatus.text = "❌ 1. Izin Tampilan di Atas Aplikasi (Wajib)"
            binding.btnGrantOverlay.visibility = View.VISIBLE
        }

        // 2. Usage Stats
        if (hasUsage) {
            binding.tvUsageStatus.text = "✅ 2. Izin Akses Penggunaan (Aktif)"
            binding.btnGrantUsageAccess.visibility = View.GONE
        } else {
            binding.tvUsageStatus.text = "❌ 2. Izin Akses Penggunaan (Wajib)"
            binding.btnGrantUsageAccess.visibility = View.VISIBLE
        }

        // 3. Accessibility
        if (hasAccessibility) {
            binding.tvAccessibilityStatus.text = "✅ 3. Layanan Aksesibilitas (Aktif - 0ms instan)"
            binding.btnGrantAccessibility.visibility = View.GONE
        } else {
            binding.tvAccessibilityStatus.text = "⚠️ 3. Layanan Aksesibilitas (Disarankan untuk respon instan)"
            binding.btnGrantAccessibility.visibility = View.VISIBLE
        }

        // Card visibility
        if (hasOverlay && hasUsage && hasAccessibility) {
            binding.cardPermission.visibility = View.GONE
        } else {
            binding.cardPermission.visibility = View.VISIBLE
            if (hasOverlay && hasUsage) {
                binding.tvPermissionTitle.text = "💡 Optimasi Kunci Instan (Opsional)"
                binding.tvPermissionTitle.setTextColor(ContextCompat.getColor(this, R.color.primary))
            } else {
                binding.tvPermissionTitle.text = "⚠️ Izin Wajib Diperlukan"
                binding.tvPermissionTitle.setTextColor(ContextCompat.getColor(this, R.color.warning))
            }
        }

        // Notifikasi (Android 13+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) {
                requestPermissions(
                    arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                    1001
                )
            }
        }
    }

    private fun hasOverlayPermission(): Boolean {
        return Settings.canDrawOverlays(this)
    }

    private fun requestOverlayPermission() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        startActivity(intent)
    }

    private fun hasUsageStatsPermission(): Boolean {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun requestUsageStatsPermission() {
        startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val expectedComponentName = ComponentName(this, AppLockAccessibilityService::class.java)
        val enabledServicesSetting = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false

        val colonSplitter = TextUtils.SimpleStringSplitter(':')
        colonSplitter.setString(enabledServicesSetting)

        while (colonSplitter.hasNext()) {
            val componentNameString = colonSplitter.next()
            val enabledComponent = ComponentName.unflattenFromString(componentNameString)
            if (enabledComponent != null && enabledComponent == expectedComponentName) {
                return true
            }
        }
        return false
    }

    private fun requestAccessibilityPermission() {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun startAppLockService() {
        preferences.setServiceEnabled(true)
        val intent = Intent(this, AppLockService::class.java)
        startForegroundService(intent)
        updateServiceStatus()
        Toast.makeText(this, "Perlindungan diaktifkan", Toast.LENGTH_SHORT).show()
    }

    private fun stopAppLockService() {
        preferences.setServiceEnabled(false)
        val intent = Intent(this, AppLockService::class.java)
        stopService(intent)
        AppLockSession.lockAll()
        updateServiceStatus()
        Toast.makeText(this, "Perlindungan dinonaktifkan", Toast.LENGTH_SHORT).show()
    }
}
