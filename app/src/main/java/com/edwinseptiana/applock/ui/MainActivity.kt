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

    private var isAuthenticating = false
    private lateinit var adminComponent: ComponentName

    private val ANTI_UNINSTALL_PACKAGES = listOf(
        "com.android.settings",
        "com.android.vending",
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
        "com.samsung.android.packageinstaller",
        "com.miui.packageinstaller",
        "com.coloros.packageinstaller",
        "com.oppo.packageinstaller",
        "com.vivo.packageinstaller"
    )

    // Launcher untuk verifikasi PIN sebelum menonaktifkan Device Admin
    private val adminDeactivateLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            dpm.removeActiveAdmin(adminComponent)
            updateDeviceAdminStatus()
            Toast.makeText(this, "Proteksi Anti-Copot dinonaktifkan", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Verifikasi PIN gagal/dibatalkan. Proteksi tetap aktif.", Toast.LENGTH_SHORT).show()
        }
    }

    // Launcher untuk verifikasi PIN mandiri saat membuka AppLock
    private val selfVerifyLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        isAuthenticating = false
        if (result.resultCode == RESULT_OK) {
            AppLockSession.setSelfUnlocked(true)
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
        checkSelfAuthentication()
    }

    private fun checkSelfAuthentication() {
        val hasLockConfigured = preferences.isPinSet() || preferences.isPatternSet()
        if (hasLockConfigured && !AppLockSession.isSelfUnlocked() && !isAuthenticating) {
            isAuthenticating = true
            val intent = Intent(this, LockScreenActivity::class.java).apply {
                putExtra(LockScreenActivity.EXTRA_PACKAGE_NAME, packageName)
                putExtra(LockScreenActivity.EXTRA_IS_SELF_VERIFY, true)
            }
            selfVerifyLauncher.launch(intent)
        }
    }

    override fun onResume() {
        super.onResume()
        updateServiceStatus()
        updatePinStatus()
        checkPermissions()
        updateDeviceAdminStatus()
        updateRemoteScreenStatus()
        updateIntruderGalleryUI()
        updateSecurityQuestionStatus()
    }

    private fun setupUI() {
        // Setup RecyclerView
        adapter = AppListAdapter(
            onLockToggle = { appInfo, isLocked ->
                if (isLocked) {
                    preferences.addLockedApp(appInfo.packageName)
                    if (!preferences.isServiceEnabled()) {
                        if (hasOverlayPermission() && (hasUsageStatsPermission() || isAccessibilityServiceEnabled())) {
                            startAppLockService()
                        } else {
                            binding.switchService.isChecked = true
                        }
                    }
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
            startActivity(Intent(this, ParentViewerActivity::class.java))
        }

        // Setup Biometrik Toggle
        val biometricManager = androidx.biometric.BiometricManager.from(this)
        val canAuth = biometricManager.canAuthenticate(androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG or androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK)
        if (canAuth == androidx.biometric.BiometricManager.BIOMETRIC_SUCCESS) {
            binding.switchBiometric.visibility = View.VISIBLE
            binding.switchBiometric.isChecked = preferences.isBiometricEnabled()
            binding.switchBiometric.setOnCheckedChangeListener { _, isChecked ->
                preferences.setBiometricEnabled(isChecked)
                Toast.makeText(this, if (isChecked) "Buka dengan sidik jari diaktifkan" else "Sidik jari dinonaktifkan", Toast.LENGTH_SHORT).show()
            }
        } else {
            binding.switchBiometric.visibility = View.GONE
        }

        // Setup Kamera Penyusup (Intruder Selfie)
        binding.switchIntruderSelfie.isChecked = preferences.isIntruderSelfieEnabled()
        binding.switchIntruderSelfie.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(android.Manifest.permission.CAMERA), 1002)
                }
            }
            preferences.setIntruderSelfieEnabled(isChecked)
            updateIntruderGalleryUI()
        }

        binding.btnViewIntruders.setOnClickListener {
            startActivity(Intent(this, IntruderGalleryActivity::class.java))
        }

        // Setup Pertanyaan Keamanan
        binding.btnSecurityQuestion.setOnClickListener {
            showSecurityQuestionSetupDialog()
        }

        updateIntruderGalleryUI()
        updateSecurityQuestionStatus()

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
            binding.btnDeviceAdmin.setStrokeColorResource(R.color.success)
        } else {
            binding.btnDeviceAdmin.text = "🛡️ Aktifkan Proteksi Anti-Copot (Admin)"
            binding.btnDeviceAdmin.setIconResource(R.drawable.ic_shield)
            binding.btnDeviceAdmin.setStrokeColorResource(R.color.primary)
        }

        // Cek status kunci Pengaturan & Play Store
        val isSettingsLocked = preferences.isAppLocked("com.android.settings")
        val isPlayStoreLocked = preferences.isAppLocked("com.android.vending")
        if (isSettingsLocked && isPlayStoreLocked) {
            binding.btnLockSettings.text = "✅ Setelan & Play Store Terkunci"
            binding.btnLockSettings.setStrokeColorResource(R.color.success)
        } else {
            binding.btnLockSettings.text = "🔒 Kunci Setelan & Play Store"
            binding.btnLockSettings.setStrokeColorResource(R.color.primary)
        }
    }

    private fun toggleDeviceAdmin() {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val isActive = dpm.isAdminActive(adminComponent)
        if (!isActive) {
            MaterialAlertDialogBuilder(this)
                .setTitle("🛡️ Aktifkan Proteksi Anti-Copot?")
                .setMessage(
                    "Fitur ini menjadikan AppLock sebagai 'Pengelola Perangkat' (Device Admin).\n\n" +
                    "📌 Manfaat:\n" +
                    "• Mencegah anak langsung mencopot pemasangan (uninstall) aplikasi dari beranda atau Play Store.\n" +
                    "• Untuk menghapus aplikasi, harus dinonaktifkan dulu dari dalam menu ini dengan memasukkan PIN.\n\n" +
                    "Klik 'Lanjutkan' lalu tekan tombol 'Aktifkan aplikasi admin perangkat ini' di layar setelan HP."
                )
                .setPositiveButton("Lanjutkan") { _, _ ->
                    for (pkg in ANTI_UNINSTALL_PACKAGES) {
                        preferences.addLockedApp(pkg)
                    }
                    try {
                        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
                            putExtra(
                                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                                "Mencegah anak mencopot pemasangan aplikasi AppLock sembarangan."
                            )
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        startActivity(intent)
                    } catch (e: Exception) {
                        Toast.makeText(this, "Tidak dapat membuka menu Device Admin: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton("Batal", null)
                .show()
        } else {
            MaterialAlertDialogBuilder(this)
                .setTitle("Nonaktifkan Proteksi Anti-Copot?")
                .setMessage("Jika dinonaktifkan, aplikasi AppLock dapat dicopot pemasangannya (uninstalled) oleh anak tanpa perlindungan.\n\nMasukkan PIN untuk melanjutkan.")
                .setPositiveButton("Lanjut dengan PIN") { _, _ ->
                    val intent = Intent(this, LockScreenActivity::class.java).apply {
                        putExtra(LockScreenActivity.EXTRA_PACKAGE_NAME, packageName)
                        putExtra(LockScreenActivity.EXTRA_IS_SELF_VERIFY, true)
                    }
                    adminDeactivateLauncher.launch(intent)
                }
                .setNegativeButton("Batal", null)
                .show()
        }
    }

    private fun lockSettingsAndPlayStore() {
        var addedCount = 0
        for (pkg in ANTI_UNINSTALL_PACKAGES) {
            if (!preferences.isAppLocked(pkg)) {
                preferences.addLockedApp(pkg)
                addedCount++
            }
        }
        loadInstalledApps()
        updateDeviceAdminStatus()
        Toast.makeText(
            this,
            "🛡️ Setelan, Play Store & Pemasang Paket berhasil dikunci! Aplikasi aman dari pencopotan pemasangan.",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun openSpecialAccessSettings() {
        MaterialAlertDialogBuilder(this)
            .setTitle("⚙️ Menu Akses Aplikasi Khusus")
            .setMessage(
                "Menu ini berguna untuk memastikan aplikasi AppLock tidak dimatikan oleh sistem penghemat baterai HP.\n\n" +
                "Langkah yang disarankan di menu sistem:\n" +
                "1. Pilih 'Optimalkan penggunaan baterai' -> Ubah ke 'Tidak dioptimalkan' / 'Jangan batasi'.\n" +
                "2. Pastikan 'Tampilkan di atas aplikasi lain' aktif untuk AppLock.\n" +
                "3. Pastikan 'Akses Data Penggunaan' aktif untuk AppLock.\n\n" +
                "Klik 'Buka Setelan' untuk membuka menu khusus HP Anda."
            )
            .setPositiveButton("Buka Setelan") { _, _ ->
                // 1. Coba buka halaman Special Access langsung
                val directIntent = Intent("android.settings.MANAGE_SPECIAL_APP_ACCESS_SETTINGS").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try {
                    startActivity(directIntent)
                } catch (_: Exception) {
                    // 2. Fallback: Buka Info Aplikasi AppLock di Pengaturan (Baterai & Izin)
                    try {
                        val appDetailsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.parse("package:$packageName")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        startActivity(appDetailsIntent)
                        Toast.makeText(this, "Buka menu Baterai / Izin untuk AppLock", Toast.LENGTH_LONG).show()
                    } catch (_: Exception) {
                        // 3. Fallback terakhir: Buka Pengaturan Umum
                        try {
                            val generalSettings = Intent(Settings.ACTION_SETTINGS).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            startActivity(generalSettings)
                        } catch (_: Exception) {
                            Toast.makeText(this, "Silakan buka Pengaturan HP > Aplikasi > Akses Khusus", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            .setNegativeButton("Tutup", null)
            .show()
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

    private fun updateIntruderGalleryUI() {
        val isEnabled = preferences.isIntruderSelfieEnabled()
        if (isEnabled) {
            binding.layoutIntruderGallery.visibility = View.VISIBLE
            val photos = com.edwinseptiana.applock.util.IntruderCaptureHelper.getIntruderPhotos(this)
            binding.tvIntruderCount.text = "Foto penyusup tersimpan: ${photos.size}"
        } else {
            binding.layoutIntruderGallery.visibility = View.GONE
        }
    }

    private fun updateSecurityQuestionStatus() {
        if (preferences.isSecurityQuestionSet()) {
            binding.btnSecurityQuestion.text = "✅ Pertanyaan Keamanan Terpasang (Ubah)"
            binding.btnSecurityQuestion.setStrokeColorResource(R.color.success)
        } else {
            binding.btnSecurityQuestion.text = "❓ Atur Pertanyaan Keamanan (Lupa PIN)"
            binding.btnSecurityQuestion.setStrokeColorResource(R.color.primary)
        }
    }

    private fun showSecurityQuestionSetupDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_security_setup, null)
        val etQuestion = dialogView.findViewById<android.widget.EditText>(R.id.etSecurityQuestion)
        val etAnswer = dialogView.findViewById<android.widget.EditText>(R.id.etSecurityAnswer)

        val currentQuestion = preferences.getSecurityQuestion()
        if (currentQuestion != null) {
            etQuestion.setText(currentQuestion)
        }

        MaterialAlertDialogBuilder(this)
            .setTitle("❓ Atur Pertanyaan Pemulihan")
            .setView(dialogView)
            .setPositiveButton("Simpan") { _, _ ->
                val q = etQuestion.text?.toString()?.trim() ?: ""
                val a = etAnswer.text?.toString()?.trim() ?: ""
                if (q.isNotEmpty() && a.isNotEmpty()) {
                    preferences.saveSecurityQuestion(q, a)
                    updateSecurityQuestionStatus()
                    Toast.makeText(this, "Pertanyaan pemulihan berhasil disimpan!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Pertanyaan dan jawaban tidak boleh kosong", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Batal", null)
            .show()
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
