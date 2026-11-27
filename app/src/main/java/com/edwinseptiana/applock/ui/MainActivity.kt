package com.edwinseptiana.applock.ui

import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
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
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.edwinseptiana.applock.R
import com.edwinseptiana.applock.data.AppInfo
import com.edwinseptiana.applock.data.AppLockPreferences
import com.edwinseptiana.applock.data.AppLockSession
import com.edwinseptiana.applock.databinding.ActivityMainBinding
import com.edwinseptiana.applock.receiver.AppLockAdminReceiver
import com.edwinseptiana.applock.service.AppLockAccessibilityService
import com.edwinseptiana.applock.service.AppLockService
import com.edwinseptiana.applock.service.RemoteScreenService
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Activity utama untuk mengelola penguncian aplikasi, keamanan mandiri,
 * anti-copot pemasangan (Device Admin), dan pantauan layar orang tua.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var preferences: AppLockPreferences
    private lateinit var adapter: AppListAdapter
    private var allApps: List<AppInfo> = emptyList()

    private var isSelfAuthenticated = false
    private var isNavigatingToInternalActivity = false
    private lateinit var adminComponent: ComponentName

    // Launcher untuk verifikasi PIN mandiri saat membuka AppLock
    private val selfVerifyLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            isSelfAuthenticated = true
        } else {
            finish()
        }
    }

    // Launcher untuk izin perekaman layar (MediaProjection) untuk Remote Screen
    private val mediaProjectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            startRemoteScreenService(result.resultCode, result.data!!)
        } else {
            binding.switchRemoteScreen.isChecked = false
            Toast.makeText(this, "Izin perekaman layar dibatalkan", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        preferences = AppLockPreferences(this)
        adminComponent = ComponentName(this, AppLockAdminReceiver::class.java)

        setupUI()
    }

    override fun onStart() {
        super.onStart()
        // Kunci aplikasi AppLock sendiri jika PIN/Pola sudah diatur dan belum diautentikasi
        checkSelfAuthentication()
    }

    override fun onStop() {
        super.onStop()
        // Jika pengguna keluar dari AppLock (ke recent apps, home, atau beralih aplikasi),
        // reset status autentikasi agar saat dibuka kembali dari recent apps wajib memasukkan PIN lagi.
        if (!isNavigatingToInternalActivity) {
            isSelfAuthenticated = false
        }
        isNavigatingToInternalActivity = false
    }

    private fun checkSelfAuthentication() {
        if (!isSelfAuthenticated && (preferences.isPinSet() || preferences.isPatternSet())) {
            val intent = Intent(this, LockScreenActivity::class.java).apply {
                putExtra(LockScreenActivity.EXTRA_PACKAGE_NAME, packageName)
                putExtra(LockScreenActivity.EXTRA_IS_SELF_VERIFY, true)
            }
            selfVerifyLauncher.launch(intent)
        } else if (!preferences.isPinSet() && !preferences.isPatternSet()) {
            isSelfAuthenticated = true
        }
    }

    override fun onResume() {
        super.onResume()
        updateServiceStatus()
        updatePinStatus()
        checkPermissions()
        updateDeviceAdminStatus()
        updateRemoteScreenStatus()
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
            isNavigatingToInternalActivity = true
            startActivity(Intent(this, SetupPinActivity::class.java))
        }

        // Setup switch service listener
        setupSwitchServiceListener()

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

        // Tombol-tombol Keamanan Ekstra (Device Admin & Kunci Pengaturan)
        binding.btnDeviceAdmin.setOnClickListener {
            toggleDeviceAdmin()
        }

        binding.btnLockSettings.setOnClickListener {
            lockSettingsAndPlayStore()
        }

        binding.btnSpecialAccess.setOnClickListener {
            openSpecialAccessSettings()
        }

        // Pantauan Layar Orang Tua
        binding.switchRemoteScreen.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                if (RemoteScreenService.isRunning) return@setOnCheckedChangeListener
                val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                mediaProjectionLauncher.launch(projectionManager.createScreenCaptureIntent())
            } else {
                if (RemoteScreenService.isRunning) {
                    stopRemoteScreenService()
                }
            }
        }

        binding.btnCopyRemoteUrl.setOnClickListener {
            val ip = RemoteScreenService.getDeviceIpAddress(this)
            val url = "http://$ip:${RemoteScreenService.PORT}"
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("URL Pantauan Layar", url))
            Toast.makeText(this, "Tautan berhasil disalin: $url", Toast.LENGTH_SHORT).show()
        }

        binding.btnOpenParentViewer.setOnClickListener {
            isNavigatingToInternalActivity = true
            startActivity(Intent(this, ParentViewerActivity::class.java))
        }

        // Load daftar aplikasi
        loadInstalledApps()
    }

    private fun setupSwitchServiceListener() {
        binding.switchService.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                if (!preferences.isPinSet() && !preferences.isPatternSet()) {
                    Toast.makeText(this, "Silakan atur PIN atau Pola terlebih dahulu", Toast.LENGTH_SHORT).show()
                    binding.switchService.isChecked = false
                    return@setOnCheckedChangeListener
                }
                if (!hasOverlayPermission()) {
                    binding.switchService.isChecked = false
                    showPermissionNoticeDialog(
                        "Izin Tampilan Diperlukan",
                        "Untuk dapat mengunci aplikasi, aktifkan izin 'Tampilkan di atas aplikasi lain'. Klik Lanjutkan untuk membuka pengaturan."
                    ) {
                        requestOverlayPermission()
                    }
                    return@setOnCheckedChangeListener
                }
                if (!hasUsageStatsPermission() && !isAccessibilityServiceEnabled()) {
                    binding.switchService.isChecked = false
                    showPermissionNoticeDialog(
                        "Izin Akses Diperlukan",
                        "Aktifkan izin 'Akses Penggunaan' atau 'Layanan Aksesibilitas' agar aplikasi dapat dideteksi. Klik Lanjutkan untuk membuka pengaturan."
                    ) {
                        requestUsageStatsPermission()
                    }
                    return@setOnCheckedChangeListener
                }
                startAppLockService()
            } else {
                stopAppLockService()
            }
        }
    }

    private fun showPermissionNoticeDialog(title: String, message: String, onConfirm: () -> Unit) {
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("Lanjutkan") { _, _ -> onConfirm() }
            .setNegativeButton("Batal", null)
            .show()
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

            // 1. Query semua aplikasi launcher (YouTube, WhatsApp, Chrome, dsb)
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

            // 2. Tambahan fallback dari getInstalledApplications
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
        // Lepas listener sementara agar tidak memicu pemanggilan ulang setOnCheckedChangeListener
        binding.switchService.setOnCheckedChangeListener(null)
        binding.switchService.isChecked = isRunning
        setupSwitchServiceListener()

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

    private fun updateDeviceAdminStatus() {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val isActive = dpm.isAdminActive(adminComponent)
        if (isActive) {
            binding.btnDeviceAdmin.text = "✅ Proteksi Anti-Copot Aktif (Device Admin)"
            binding.btnDeviceAdmin.setIconResource(R.drawable.ic_shield)
        } else {
            binding.btnDeviceAdmin.text = "🛡️ Aktifkan Proteksi Anti-Copot (Admin)"
            binding.btnDeviceAdmin.setIconResource(R.drawable.ic_shield)
        }
    }

    private fun toggleDeviceAdmin() {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val isActive = dpm.isAdminActive(adminComponent)
        if (!isActive) {
            val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
                putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Mencegah pencopotan pemasangan (uninstall) aplikasi App Lock oleh anak."
                )
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        } else {
            MaterialAlertDialogBuilder(this)
                .setTitle("Nonaktifkan Proteksi Anti-Copot?")
                .setMessage("Jika dinonaktifkan, aplikasi AppLock dapat dicopot pemasangannya (uninstalled) oleh anak.")
                .setPositiveButton("Nonaktifkan") { _, _ ->
                    dpm.removeActiveAdmin(adminComponent)
                    updateDeviceAdminStatus()
                    Toast.makeText(this, "Proteksi Anti-Copot dinonaktifkan", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Batal", null)
                .show()
        }
    }

    private fun lockSettingsAndPlayStore() {
        val targetApps = listOf("com.android.settings", "com.android.vending")
        var addedCount = 0
        for (pkg in targetApps) {
            if (!preferences.isAppLocked(pkg)) {
                preferences.addLockedApp(pkg)
                addedCount++
            }
        }
        loadInstalledApps()
        Toast.makeText(
            this,
            "Aplikasi Setelan (Pengaturan) & Play Store telah dikunci untuk mencegah perubahan izin!",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun openSpecialAccessSettings() {
        try {
            val intent = Intent("android.settings.MANAGE_SPECIAL_APP_ACCESS_SETTINGS").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        } catch (_: Exception) {
            try {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:$packageName")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(intent)
            } catch (_: Exception) {
                Toast.makeText(this, "Buka Pengaturan HP > Akses Aplikasi Khusus", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun updateRemoteScreenStatus() {
        val isRunning = RemoteScreenService.isRunning
        binding.switchRemoteScreen.isChecked = isRunning
        if (isRunning) {
            val ip = RemoteScreenService.getDeviceIpAddress(this)
            val url = "http://$ip:${RemoteScreenService.PORT}"
            binding.layoutRemoteInfo.visibility = View.VISIBLE
            binding.tvRemoteStatus.text = "🟢 Sedang Streaming di: $url"
            binding.tvRemoteUrl.text = "Buka di browser orang tua:\n$url"
        } else {
            binding.layoutRemoteInfo.visibility = View.GONE
            binding.tvRemoteStatus.text = "Pantau layar langsung dari browser HP/Laptop"
        }
    }

    private fun startRemoteScreenService(resultCode: Int, dataIntent: Intent) {
        val intent = Intent(this, RemoteScreenService::class.java).apply {
            putExtra(RemoteScreenService.EXTRA_RESULT_CODE, resultCode)
            putExtra(RemoteScreenService.EXTRA_DATA_INTENT, dataIntent)
        }
        startForegroundService(intent)
        binding.switchRemoteScreen.isChecked = true
        updateRemoteScreenStatus()
        Toast.makeText(this, "Pantauan layar orang tua berhasil diaktifkan", Toast.LENGTH_SHORT).show()
    }

    private fun stopRemoteScreenService() {
        val intent = Intent(this, RemoteScreenService::class.java)
        stopService(intent)
        binding.switchRemoteScreen.isChecked = false
        updateRemoteScreenStatus()
        Toast.makeText(this, "Pantauan layar dinonaktifkan", Toast.LENGTH_SHORT).show()
    }

    private fun hasOverlayPermission(): Boolean {
        return Settings.canDrawOverlays(this)
    }

    private fun requestOverlayPermission() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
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
        val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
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
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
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

        MaterialAlertDialogBuilder(this)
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
