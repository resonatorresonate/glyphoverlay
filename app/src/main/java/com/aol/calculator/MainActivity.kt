package com.aol.calculator

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.widget.LinearLayout
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.aol.calculator.config.AppIdentity
import com.aol.calculator.config.DeviceProfileStore
import com.aol.calculator.config.PackageGate
import com.aol.calculator.config.PackageRepack

class MainActivity : AppCompatActivity() {

    private lateinit var mediaProjectionManager: MediaProjectionManager
    private lateinit var statusText: TextView
    private var setupDialog: AlertDialog? = null
    private var renameGateDialog: AlertDialog? = null
    private var suppressStartupHealthDialog = false

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (Settings.canDrawOverlays(this)) requestMediaProjection()
        else {
            statusText.text = getString(R.string.status_overlay_permission_required)
            statusText.setTextColor(0xFFFF3333.toInt())
        }
    }

    private val profileImportLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri ?: return@registerForActivityResult
        DeviceProfileStore.importFromUri(this, uri)
            .onSuccess { cfg ->
                Toast.makeText(
                    this,
                    getString(R.string.toast_profile_imported, cfg.name),
                    Toast.LENGTH_SHORT
                ).show()
                updateHealthStatus(showDialog = false)
                startOverlayFlow()
            }
            .onFailure { e ->
                Toast.makeText(
                    this,
                    getString(R.string.toast_import_failed, e.message),
                    Toast.LENGTH_LONG
                ).show()
                updateHealthStatus(showDialog = false)
            }
    }
    private val mediaProjectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (PackageGate.mustRename(this)) {
            blockStartForRename()
            CrashLogger.warning(this, "Screen capture granted but package gate is active")
            return@registerForActivityResult
        }
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            GlyphSettings.setScreenCaptureStopped(this, false)
            statusText.text = getString(R.string.status_active)
            statusText.setTextColor(0xFF00CC44.toInt())
            CrashLogger.event(this, "Screen capture permission granted; starting OverlayService")
            val intent = Intent(this, OverlayService::class.java).apply {
                putExtra("resultCode", result.resultCode)
                putExtra("data", result.data)
            }
            if (PlatformCapabilities.supportsForegroundServiceStart()) startForegroundService(intent)
            else startService(intent)
            launchIngress()
        } else {
            CrashLogger.warning(this, "Screen capture permission denied or cancelled")
            statusText.text = getString(R.string.status_screen_capture_required)
            statusText.setTextColor(0xFFFF3333.toInt())
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        CrashLogger.event(this, "MainActivity created — v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        statusText = findViewById(R.id.statusText)
        findViewById<TextView>(R.id.tvVersion).text = "v${BuildConfig.VERSION_NAME}"
        findViewById<TextView>(R.id.tvPackageName).text = packageName
        mediaProjectionManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        if (PlatformCapabilities.requiresNotificationPermission() &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        findViewById<Button>(R.id.btnStart).setOnClickListener {
            CrashLogger.event(this, "Start button tapped")
            startOverlayFlow()
        }
        findViewById<Button>(R.id.btnStop).setOnClickListener {
            CrashLogger.event(this, "Stop button tapped")
            stopService(Intent(this, OverlayService::class.java))
            statusText.text = getString(R.string.status_stopped)
            statusText.setTextColor(0xFFFFCC00.toInt())
        }
        findViewById<Button>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        statusText.setOnClickListener { showHealthDialog(collectMissingSetupItems()) }
        applyLightMode()
        updateHealthStatus(showDialog = false)
        handleIntent(intent)
        if (PackageGate.mustRename(this)) blockStartForRename()
        if (!GlyphSettings.isSetupCompleted(this)) {
            startActivity(Intent(this, SetupActivity::class.java))
        }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }
    override fun onResume() {
        super.onResume()
        applyLightMode()
        updateHealthStatus(showDialog = false)
        handleIntent(intent)
        suppressStartupHealthDialog = false
        if (!PackageGate.mustRename(this)) findViewById<Button>(R.id.btnStart).isEnabled = true
        if (PackageGate.mustRename(this)) blockStartForRename()
    }
    private fun handleIntent(intent: Intent?) {
        if (intent?.action == AppIdentity.actionScreenCapture(packageName)) {
            requestMediaProjectionFromNotification()
            intent.action = null
        }
    }
    private fun requestMediaProjectionFromNotification() {
        if (!Settings.canDrawOverlays(this)) {
            statusText.text = getString(R.string.status_overlay_permission_required)
            statusText.setTextColor(0xFFFF3333.toInt())
            overlayPermissionLauncher.launch(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        } else requestMediaProjection()
    }
    private enum class SetupSeverity(val icon: String) { Partial("■"), Critical("✖") }
    private data class SetupItem(
        val title: String, val description: String, val button: String,
        val severity: SetupSeverity, val action: () -> Unit,
    )
    private fun updateHealthStatus(showDialog: Boolean) {
        val missing = collectMissingSetupItems()
        when {
            missing.isEmpty() -> { statusText.text = getString(R.string.status_ready); statusText.setTextColor(0xFF00CC44.toInt()) }
            missing.any { it.severity == SetupSeverity.Critical } -> {
                statusText.text = getString(R.string.status_blocked); statusText.setTextColor(0xFFFF3333.toInt())
                if (showDialog) showHealthDialog(missing)
            }
            else -> {
                statusText.text = getString(R.string.status_limited); statusText.setTextColor(0xFFFFCC00.toInt())
                if (showDialog) showHealthDialog(missing)
            }
        }
    }
    private fun startOverlayFlow() {
        if (PackageGate.mustRename(this)) {
            blockStartForRename()
            return
        }
        if (DeviceProfileStore.load(this) == null) {
            statusText.text = getString(R.string.status_profile_required)
            statusText.setTextColor(0xFFFF3333.toInt())
            profileImportLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            statusText.text = getString(R.string.status_overlay_permission_required)
            statusText.setTextColor(0xFFFF3333.toInt())
            overlayPermissionLauncher.launch(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        } else requestMediaProjection()
    }
    private fun collectMissingSetupItems(): List<SetupItem> {
        val items = mutableListOf<SetupItem>()
        if (DeviceProfileStore.load(this) == null) {
            items += SetupItem(
                getString(R.string.profile_title),
                getString(R.string.profile_missing_short),
                getString(R.string.profile_button), SetupSeverity.Critical) {
                suppressStartupHealthDialog = true
                profileImportLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            }
        }
        if (!Settings.canDrawOverlays(this)) {
            items += SetupItem(
                getString(R.string.perm_overlay_title),
                getString(R.string.perm_overlay_desc_short),
                getString(R.string.perm_overlay_button), SetupSeverity.Critical) {
                suppressStartupHealthDialog = true
                overlayPermissionLauncher.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
        }
        if (PlatformCapabilities.requiresNotificationPermission() &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            items += SetupItem(
                getString(R.string.perm_notifications_title),
                getString(R.string.perm_notifications_desc_short),
                getString(R.string.perm_notifications_button), SetupSeverity.Partial) {
                suppressStartupHealthDialog = true
                startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            }
        }
        if (GlyphA11yBridge.isEnabled(this) && !GlyphA11yBridge.isServiceEnabled(this)) {
            items += SetupItem(
                getString(R.string.perm_a11y_title),
                getString(R.string.perm_a11y_desc_short),
                getString(R.string.perm_a11y_button), SetupSeverity.Critical) {
                suppressStartupHealthDialog = true
                startActivity(PlatformCapabilities.accessibilitySettingsIntent())
            }
        }
        if (!isIgnoringBatteryOptimizations()) {
            items += SetupItem(
                getString(R.string.perm_battery_title),
                getString(R.string.perm_battery_desc_short),
                getString(R.string.perm_battery_button), SetupSeverity.Partial) {
                suppressStartupHealthDialog = true
                try { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
            }
        }
        return items
    }
    private var renameGateLogged = false

    private fun blockStartForRename() {
        statusText.text = getString(R.string.status_rename_required)
        statusText.setTextColor(0xFFFF3333.toInt())
        findViewById<Button>(R.id.btnStart).isEnabled = false
        if (!renameGateLogged) {
            renameGateLogged = true
            CrashLogger.event(this, "Package gate active — overlay blocked until renamed")
        }
        if (renameGateDialog?.isShowing == true) return
        renameGateDialog = AlertDialog.Builder(this)
            .setTitle(R.string.gate_title)
            .setMessage(getString(R.string.gate_message, packageName))
            .setCancelable(false)
            .setPositiveButton(R.string.gate_rename_now) { _, _ -> openRenameFlow() }
            .setNegativeButton(R.string.gate_close) { dialog, _ -> dialog.dismiss() }
            .create()
        renameGateDialog?.show()
    }

    private fun openRenameFlow() {
        val intent = Intent(this, SettingsActivity::class.java)
        if (PackageRepack.canRepack(this)) intent.putExtra(PackageGate.EXTRA_RENAME_NOW, true)
        else CrashLogger.event(this, "Package gate: repack unavailable, opened settings instead")
        startActivity(intent)
    }

    private fun showHealthDialog(items: List<SetupItem>) {
        if (items.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle(R.string.health_dialog_title)
                .setMessage(R.string.health_all_ready)
                .setPositiveButton(R.string.action_close, null).show()
            return
        }
        if (setupDialog?.isShowing == true) return
        val dialogPrimaryText   = if (GlyphSettings.getLightMode(this)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        val dialogSecondaryText = if (GlyphSettings.getLightMode(this)) 0xFF444444.toInt() else 0xFFDDDDDD.toInt()
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 18, 48, 6) }
        container.addView(TextView(this).apply { text = getString(R.string.health_details); setTextColor(dialogPrimaryText); textSize = 14f; setPadding(0, 0, 0, 18) })
        items.forEach { item ->
            container.addView(TextView(this).apply { text = "${item.severity.icon} ${item.title}"; setTextColor(dialogPrimaryText); textSize = 16f; setPadding(0, 12, 0, 2) })
            container.addView(TextView(this).apply { text = item.description; setTextColor(dialogSecondaryText); textSize = 13f; setPadding(0, 0, 0, 6) })
            container.addView(Button(this).apply { text = item.button; gravity = Gravity.CENTER; setOnClickListener { item.action.invoke(); setupDialog?.dismiss() } })
        }
        setupDialog = AlertDialog.Builder(this).setTitle(R.string.health_dialog_title).setView(container)
            .setPositiveButton(R.string.health_check_again) { _, _ -> updateHealthStatus(showDialog = true) }
            .setNegativeButton(R.string.action_close, null).create()
        setupDialog?.show()
    }
    private fun isIgnoringBatteryOptimizations(): Boolean = try {
        (getSystemService(POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)
    } catch (_: Exception) { true }
    private fun applyLightMode() {
        val enabled = GlyphSettings.getLightMode(this)
        val root        = findViewById<View>(R.id.mainRoot)
        val bg          = if (enabled) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
        val primaryText = if (enabled) 0xFF000000.toInt() else 0xFFAAAAAA.toInt()
        val btnText     = if (enabled) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        val startBg     = if (enabled) 0xFFFFFFFF.toInt() else 0xFFCC0000.toInt()
        val stopBg      = if (enabled) 0xFFFFFFFF.toInt() else 0xFF333333.toInt()
        val settingsBg  = if (enabled) 0xFFFFFFFF.toInt() else 0xFF222222.toInt()
        root.setBackgroundColor(bg)
        statusText.setTextColor(primaryText)
        applyStatusChipBackground(enabled)
        findViewById<Button>(R.id.btnStart).apply    { setTextColor(btnText); setBackgroundColor(startBg) }
        findViewById<Button>(R.id.btnStop).apply     { setTextColor(btnText); setBackgroundColor(stopBg) }
        findViewById<Button>(R.id.btnSettings).apply { setTextColor(btnText); setBackgroundColor(settingsBg) }
    }
    private fun applyStatusChipBackground(lightMode: Boolean) {
        val bgColor     = if (lightMode) 0xFFEDEDED.toInt() else 0xFF1A1A1A.toInt()
        val strokeColor = if (lightMode) 0xFFCCCCCC.toInt() else 0xFF333333.toInt()
        val radius      = resources.displayMetrics.density * 16f
        statusText.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE; cornerRadius = radius
            setColor(bgColor)
            setStroke((resources.displayMetrics.density * 1f).toInt().coerceAtLeast(1), strokeColor)
        }
        val h = (resources.displayMetrics.density * 14f).toInt()
        val v = (resources.displayMetrics.density * 7f).toInt()
        statusText.setPadding(h, v, h, v)
        statusText.isClickable = true
    }
    private fun requestMediaProjection() {
        statusText.text = getString(R.string.status_confirm_screen_capture)
        statusText.setTextColor(0xFFFFCC00.toInt())
        mediaProjectionLauncher.launch(mediaProjectionManager.createScreenCaptureIntent())
    }
    private fun launchIngress() {
        val intent = IngressPresence.launchIntent(this)
        if (intent == null) {
            CrashLogger.event(this, "Ingress not found on this device")
            return
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        startActivity(intent)
        CrashLogger.event(this, "Ingress launched")
    }
}
