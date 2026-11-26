package com.edwinseptiana.applock.ui

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.edwinseptiana.applock.R
import com.edwinseptiana.applock.data.AppInfo
import com.edwinseptiana.applock.data.AppLockPreferences
import com.edwinseptiana.applock.databinding.ActivityMainBinding
import com.edwinseptiana.applock.service.AppLockService

/**
 * Activity utama untuk mengelola penguncian aplikasi.
 * - Mengatur PIN/Pattern
 * - Memilih aplikasi yang akan dikunci
 * - Mengaktifkan/menonaktifkan service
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
        checkPermissions()
    }

    override fun onResume() {
        super.onResume()
        updateServiceStatus()
        updatePinStatus()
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
                if (!hasUsageStatsPermission()) {
                    requestUsageStatsPermission()
                    binding.switchService.isChecked = false
                    return@setOnCheckedChangeListener
                }
                startAppLockService()
            } else {
                stopAppLockService()
            }
        }

        // Tombol izin Usage Stats
        binding.btnGrantUsageAccess.setOnClickListener {
            requestUsageStatsPermission()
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
                    // Hanya tampilkan app yang punya launcher intent (bukan system app tersembunyi)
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
        // Cek Usage Stats permission
        if (!hasUsageStatsPermission()) {
            binding.cardPermission.visibility = View.VISIBLE
        } else {
            binding.cardPermission.visibility = View.GONE
        }

        // Cek Notification permission (Android 13+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) {
                requestPermissions(
                    arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                    1001
                )
            }
        }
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
        AppLockService.clearAllUnlocked()
        updateServiceStatus()
        Toast.makeText(this, "Perlindungan dinonaktifkan", Toast.LENGTH_SHORT).show()
    }
}
