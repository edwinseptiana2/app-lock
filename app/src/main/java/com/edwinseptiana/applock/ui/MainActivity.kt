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
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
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
 * - Memilih aplikasi yang akan dikunci (termasuk WhatsApp, YouTube, Chrome, dll)
 * - Mengaktifkan/menonaktifkan service dan mengelola izin hemat daya
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var preferences: AppLockPreferences
    private lateinit var adapter: AppListAdapter
    private var allApps: List<AppInfo> = emptyList()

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
        adapter = AppListAdapter(
            onLockToggle = { appInfo, isLocked ->
                if (isLocked) {
                    preferences.addLockedApp(appInfo.packageName)
                } else {
                    preferences.removeLockedApp(appInfo.packageName)
                }
                allApps.find { it.packageName == appInfo.packageName }?.isLocked = isLocked
            },
            onTimeoutClick = { appInfo ->
                showTimeoutDialog(appInfo)
            }
        )
        binding.recyclerViewApps.layoutManager = LinearLayoutManager(this)
        binding.recyclerViewApps.adapter = adapter

        // Search text watcher
        binding.etSearchApp.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                filterApps(s?.toString() ?: "")
            }
            override fun afterTextChanged(s: Editable?) {}
        })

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
                if (!hasUsageStatsPermission() && !isAccessibilityServiceEnabled()) {
                    Toast.makeText(this, "Wajib mengaktifkan izin 'Akses Penggunaan' atau 'Layanan Aksesibilitas'", Toast.LENGTH_LONG).show()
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

    private fun filterApps(query: String) {
        val trimmed = query.trim()
        val filtered = if (trimmed.isEmpty()) {
            allApps
        } else {
            allApps.filter {
                it.appName.contains(trimmed, ignoreCase = true) ||
                it.packageName.contains(trimmed, ignoreCase = true)
            }
        }
        adapter.submitList(filtered)
        binding.tvAppCount.text = "Menampilkan ${filtered.size} dari ${allApps.size} aplikasi"
    }

    private fun loadInstalledApps() {
        binding.progressBar.visibility = View.VISIBLE
        binding.tvAppCount.text = "Memuat semua aplikasi..."

        Thread {
            val pm = packageManager
            val lockedApps = preferences.getLockedApps()
            val appsMap = mutableMapOf<String, AppInfo>()

            // 1. Query semua aplikasi dengan Launcher Intent (YouTube, WhatsApp, Chrome, dsb)
            val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(
                    launcherIntent,
                    PackageManager.ResolveInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(launcherIntent, 0)
            }

            for (resolveInfo in resolveInfos) {
                val pkgName = resolveInfo.activityInfo.packageName
                if (pkgName == packageName) continue

                try {
                    val label = resolveInfo.loadLabel(pm).toString()
                    val icon = resolveInfo.loadIcon(pm)
                    val timeout = preferences.getAppTimeout(pkgName)
                    appsMap[pkgName] = AppInfo(
                        appName = label,
                        packageName = pkgName,
                        icon = icon,
                        isLocked = lockedApps.contains(pkgName),
                        timeoutMinutes = timeout
                    )
                } catch (_: Exception) {}
            }

            // 2. Query dari getInstalledApplications (fallback tambahan agar tidak ada aplikasi yang tertinggal)
            try {
                val installedApps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
                for (app in installedApps) {
                    val pkgName = app.packageName
                    if (pkgName == packageName || appsMap.containsKey(pkgName)) continue

                    val launchIntent = pm.getLaunchIntentForPackage(pkgName)
                    if (launchIntent != null) {
                        try {
                            val label = pm.getApplicationLabel(app).toString()
                            val icon = pm.getApplicationIcon(app)
                            val timeout = preferences.getAppTimeout(pkgName)
                            appsMap[pkgName] = AppInfo(
                                appName = label,
                                packageName = pkgName,
                                icon = icon,
                                isLocked = lockedApps.contains(pkgName),
                                timeoutMinutes = timeout
                            )
                        } catch (_: Exception) {}
                    }
                }
            } catch (_: Exception) {}

            val appList = appsMap.values
                .sortedWith(compareByDescending<AppInfo> { it.isLocked }.thenBy { it.appName.lowercase() })

            runOnUiThread {
                allApps = appList
                binding.progressBar.visibility = View.GONE
                filterApps(binding.etSearchApp.text?.toString() ?: "")
            }
        }.start()
    }

    private fun updateServiceStatus() {
        val isRunning = preferences.isServiceEnabled()
        binding.switchService.isChecked = isRunning
        val isAccActive = isAccessibilityServiceEnabled()
        binding.tvServiceStatus.text = when {
            isRunning && isAccActive -> "🟢 Perlindungan Aktif (Hemat Daya & Instan 0ms)"
            isRunning -> "🟢 Perlindungan Aktif (Mode Standar)"
            else -> "🔴 Perlindungan Nonaktif"
        }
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
            binding.tvUsageStatus.text = "❌ 2. Izin Akses Penggunaan (Wajib jika tanpa Aksesibilitas)"
            binding.btnGrantUsageAccess.visibility = View.VISIBLE
        }

        // 3. Accessibility
        if (hasAccessibility) {
            binding.tvAccessibilityStatus.text = "✅ 3. Layanan Aksesibilitas (Aktif - Hemat Daya & Instan)"
            binding.btnGrantAccessibility.visibility = View.GONE
        } else {
            binding.tvAccessibilityStatus.text = "💡 3. Layanan Aksesibilitas (Disarankan - Hemat Daya)"
            binding.btnGrantAccessibility.visibility = View.VISIBLE
        }

        // Card visibility
        if (hasOverlay && (hasUsage || hasAccessibility)) {
            if (hasAccessibility) {
                binding.cardPermission.visibility = View.GONE
            } else {
                binding.cardPermission.visibility = View.VISIBLE
                binding.tvPermissionTitle.text = "💡 Tips: Aktifkan Aksesibilitas untuk Hemat Daya"
                binding.tvPermissionTitle.setTextColor(ContextCompat.getColor(this, R.color.primary))
            }
        } else {
            binding.cardPermission.visibility = View.VISIBLE
            binding.tvPermissionTitle.text = "⚠️ Izin Wajib Diperlukan"
            binding.tvPermissionTitle.setTextColor(ContextCompat.getColor(this, R.color.warning))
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

    private fun showTimeoutDialog(appInfo: AppInfo) {
        val options = arrayOf(
            "⏱️ Segera (Kunci saat keluar aplikasi)",
            "⏱️ Setiap 5 Menit",
            "⏱️ Setiap 15 Menit",
            "⏱️ Setiap 30 Menit",
            "⏱️ Setiap 1 Jam (60 Menit)",
            "⏱️ Setiap 2 Jam (120 Menit)"
        )
        val minuteValues = intArrayOf(0, 5, 15, 30, 60, 120)

        val currentTimeout = appInfo.timeoutMinutes
        val selectedIndex = minuteValues.indexOf(currentTimeout).let { if (it >= 0) it else 0 }

        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Batas Waktu: ${appInfo.appName}")
            .setSingleChoiceItems(options, selectedIndex) { dialog, which ->
                val chosenMinutes = minuteValues[which]
                preferences.setAppTimeout(appInfo.packageName, chosenMinutes)
                appInfo.timeoutMinutes = chosenMinutes
                allApps.find { it.packageName == appInfo.packageName }?.timeoutMinutes = chosenMinutes
                filterApps(binding.etSearchApp.text?.toString() ?: "")
                Toast.makeText(
                    this,
                    if (chosenMinutes == 0) "${appInfo.appName} dikunci langsung saat keluar" else "${appInfo.appName} akan terkunci setiap $chosenMinutes menit",
                    Toast.LENGTH_SHORT
                ).show()
                dialog.dismiss()
            }
            .setNegativeButton("Batal", null)
            .show()
    }
}
