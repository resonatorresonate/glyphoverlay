package com.aol.calculator

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.IntentSender
import android.content.pm.PackageInstaller
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.aol.calculator.config.ActiveDeviceConfig
import com.aol.calculator.config.AppIdentity
import com.aol.calculator.config.DeviceProfileStore
import com.aol.calculator.config.PackageGate
import com.aol.calculator.config.PackageRepack

class SettingsActivity : AppCompatActivity() {

    private companion object {
        const val DEFAULT_OVERLAY_TIMEOUT_SECONDS = 16
        const val DEFAULT_JITTER_PX    = 3
        const val DEFAULT_LEAD_IN_PX   = 10
        const val DEFAULT_AVOID_RADIUS = 110
        const val BRAIN_CHECK_OPT_OUT_PASSWORD = "icarusandthesun"
    }

    private var titleTapCount = 0

    private val importGlyphLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@registerForActivityResult
        readUriText(uri)?.let { json ->
            GlyphDataImporter.saveGlyphDataImport(this, json)
                .onSuccess { n ->
                    Toast.makeText(this, getString(R.string.toast_glyphdata_imported, n), Toast.LENGTH_SHORT).show()
                    updateDatabaseStatus()
                }
                .onFailure { e ->
                    Toast.makeText(this, getString(R.string.toast_import_failed, e.message), Toast.LENGTH_LONG).show()
                }
        }
    }

    private val importSeqLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@registerForActivityResult
        readUriText(uri)?.let { json ->
            GlyphDataImporter.saveSequenceDBImport(this, json)
                .onSuccess { n ->
                    Toast.makeText(this, getString(R.string.toast_sequencedb_imported, n), Toast.LENGTH_SHORT).show()
                    updateDatabaseStatus()
                }
                .onFailure { e ->
                    Toast.makeText(this, getString(R.string.toast_import_failed, e.message), Toast.LENGTH_LONG).show()
                }
        }
    }

    private val importProfileLauncher = registerForActivityResult(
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
                updateProfileStatus()
                if (GlyphSettings.isOverlayServiceRunning(this)) {
                    Toast.makeText(
                        this,
                        getString(R.string.toast_profile_restart_required),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
            .onFailure { e ->
                Toast.makeText(
                    this,
                    getString(R.string.toast_import_failed, e.message),
                    Toast.LENGTH_LONG
                ).show()
            }
    }

    private var repackTargetName: String? = null
    private var repackSessionId = -1
    private var repackBusy = false

    private val repackConfirmLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == RESULT_CANCELED) {
            Toast.makeText(this, R.string.package_repack_aborted, Toast.LENGTH_SHORT).show()
        }
    }

    private val uninstallSelfLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { }

    private val repackStatusReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            intent ?: return
            if (!intent.hasExtra(PackageInstaller.EXTRA_STATUS)) return
            val code = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, Int.MIN_VALUE)
            CrashLogger.event(
                this@SettingsActivity,
                "Repack status=$code msg=${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)} " +
                    "session=${intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)}"
            )
            if (repackSessionId >= 0 &&
                intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1) != repackSessionId) return
            runCatching { handleRepackStatus(code, intent) }
                .onFailure { CrashLogger.event(this@SettingsActivity, "Repack status handling failed: ${it.message}") }
        }
    }

    private fun handleRepackStatus(code: Int, intent: Intent) {
        when (code) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> askUserToConfirm(intent)
            PackageInstaller.STATUS_SUCCESS -> {
                repackBusy = false
                Toast.makeText(
                    this,
                    getString(
                        R.string.package_repack_installed,
                        repackTargetName ?: PackageRepack.currentPackage(this)
                    ),
                    Toast.LENGTH_LONG
                ).show()
                updatePackageStatus()
                offerSelfUninstall(repackTargetName)
            }
            else -> {
                repackBusy = false
                val why = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                    ?: code.toString()
                CrashLogger.event(this, "Repack install failed: $why")
                Toast.makeText(
                    this,
                    getString(R.string.package_repack_failed, why),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun startRepackFlow() {
        if (repackBusy) return
        if (!PackageRepack.canRepack(this)) {
            Toast.makeText(this, R.string.package_repack_unsupported, Toast.LENGTH_LONG).show()
            return
        }
        if (!PackageRepack.canInstall(this)) {
            Toast.makeText(this, R.string.package_repack_needs_installer, Toast.LENGTH_LONG).show()
            PackageRepack.requestInstallPermission(this)
            return
        }
        promptRepack()
    }

    private fun offerSelfUninstall(newPackage: String?) {
        if (!PackageGate.mustRename(this)) return
        val intent = PackageGate.selfUninstallIntent(this) ?: return
        AlertDialog.Builder(this)
            .setTitle(R.string.package_uninstall_title)
            .setMessage(getString(R.string.package_uninstall_message, newPackage ?: ""))
            .setPositiveButton(R.string.package_uninstall_action) { _, _ ->
                runCatching { uninstallSelfLauncher.launch(intent) }
                    .onFailure {
                        CrashLogger.event(this, "Self uninstall launch failed: ${it.message}")
                    }
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun askUserToConfirm(intent: Intent) {
        when (val pending = intent.extras?.get(Intent.EXTRA_INTENT)) {
            is IntentSender -> runCatching {
                repackConfirmLauncher.launch(IntentSenderRequest.Builder(pending).build())
            }.onFailure {
                CrashLogger.event(this, "Repack confirm sender failed: ${it.message}")
            }
            is Intent -> runCatching { startActivity(pending) }
                .onFailure { CrashLogger.event(this, "Repack confirm intent failed: ${it.message}") }
            else -> CrashLogger.event(this, "Repack confirm: kein Intent/IntentSender im Extra")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        val repackFilter = IntentFilter(AppIdentity.actionRepackStatus(packageName))
        if (PlatformCapabilities.supportsReceiverExportFlags()) {
            registerReceiver(repackStatusReceiver, repackFilter, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(repackStatusReceiver, repackFilter)
        }

        val root               = findViewById<ScrollView>(R.id.settingsRoot)
        val tvSettingsTitle    = findViewById<TextView>(R.id.tvSettingsTitle)
        val sectionWrapperA11y = findViewById<LinearLayout>(R.id.sectionWrapperA11y)
        val layoutA11ySection  = findViewById<LinearLayout>(R.id.layoutA11ySection)
        val layoutDebugSection = findViewById<LinearLayout>(R.id.layoutDebugSection)
        val devToolsAvailable  = BuildConfig.DEBUG || BuildConfig.FEATURE_DEV_TOOLS

        val rgColor              = findViewById<RadioGroup>(R.id.rgGlyphColor)
        val rgMiniColor          = findViewById<RadioGroup>(R.id.rgMiniGlyphColor)
        val rgThickness          = findViewById<RadioGroup>(R.id.rgThickness)
        val seekA11ySpeedProfile = findViewById<SeekBar>(R.id.seekA11ySpeedProfile)
        val imgProfileHuman      = findViewById<ImageButton>(R.id.imgProfileHuman)
        val imgProfileFlash      = findViewById<ImageButton>(R.id.imgProfileFlash)
        val switchMini              = findViewById<Switch>(R.id.switchMiniGlyphs)
        val switchOverlayGlyph      = findViewById<Switch>(R.id.switchOverlayGlyph)
        val switchPromptCapture     = findViewById<Switch>(R.id.switchPromptCaptureRestart)
        val switchLightMode         = findViewById<Switch>(R.id.switchLightMode)
        val switchGlyphA11y         = findViewById<Switch>(R.id.switchGlyphA11y)
        val switchDebugOverlay      = findViewById<Switch>(R.id.switchDebugOverlay)
        val switchDebugScreenshots  = findViewById<Switch>(R.id.switchDebugScreenshots)
        val btnPassword             = findViewById<Button>(R.id.btnPassword)

        val switchBrainCheckEnabled     = findViewById<Switch>(R.id.switchBrainCheckEnabled)
        val layoutBrainCheckDetails     = findViewById<LinearLayout>(R.id.layoutBrainCheckDetails)
        val tvBrainCheckDistractionLbl  = findViewById<TextView>(R.id.tvBrainCheckDistractionLabel)
        val seekBrainCheckDistraction   = findViewById<SeekBar>(R.id.seekBrainCheckDistraction)
        val tvBrainCheckStatusDisplay   = findViewById<TextView>(R.id.tvBrainCheckStatusDisplay)
        val tvBrainCheckStatusA11y      = findViewById<TextView>(R.id.tvBrainCheckStatusA11y)
        val btnBrainCheckReset          = findViewById<Button>(R.id.btnBrainCheckReset)

        val a11yAvailable   = GlyphA11yBridge.isAvailable(this)
        val flashAvailable  = GlyphSettings.isFlashProfileAvailable(this)
        var a11yUnlocked    = a11yAvailable && GlyphSettings.isA11yUnlocked(this)

        val curColor     = GlyphSettings.getColor(this)
        val curMiniColor = GlyphSettings.getMiniGlyphColor(this)
        val curThickness = GlyphSettings.getThickness(this)
        val timing       = GlyphSettings.getTimingConfig(this)

        when (curColor) {
            GlyphSettings.COLOR_BLUE  -> rgColor.check(R.id.rbColorBlue)
            GlyphSettings.COLOR_GREEN -> rgColor.check(R.id.rbColorGreen)
            GlyphSettings.COLOR_RED   -> rgColor.check(R.id.rbColorRed)
            else                      -> rgColor.check(R.id.rbColorStandard)
        }
        when (curMiniColor) {
            GlyphSettings.MINI_COLOR_WHITE      -> rgMiniColor.check(R.id.rbMiniColorWhite)
            GlyphSettings.MINI_COLOR_LIGHT_GRAY -> rgMiniColor.check(R.id.rbMiniColorLightGray)
            else                                -> rgMiniColor.check(R.id.rbMiniColorStandard)
        }
        when (curThickness) {
            GlyphSettings.THICK_MEDIUM -> rgThickness.check(R.id.rbThickMedium)
            GlyphSettings.THICK_LARGE  -> rgThickness.check(R.id.rbThickLarge)
            else                       -> rgThickness.check(R.id.rbThickLight)
        }

        seekA11ySpeedProfile.max = if (flashAvailable) GlyphSettings.A11Y_PROFILE_FLASH else GlyphSettings.A11Y_PROFILE_BALANCED
        seekA11ySpeedProfile.progress = GlyphSettings.getA11ySpeedProfile(this)
            .coerceIn(GlyphSettings.A11Y_PROFILE_BALANCED, seekA11ySpeedProfile.max)

        switchMini.isChecked              = GlyphSettings.getMiniGlyphs(this)
        switchOverlayGlyph.isChecked      = GlyphSettings.getOverlayGlyph(this)
        switchPromptCapture.isChecked     = GlyphSettings.getPromptCaptureRestart(this)
        switchLightMode.isChecked         = GlyphSettings.getLightMode(this)
        switchGlyphA11y.isChecked         = a11yAvailable && GlyphSettings.isA11yEnabled(this)
        switchDebugOverlay.isChecked      = GlyphSettings.isDebugEnabled(this)
        switchDebugScreenshots.isChecked  = GlyphSettings.isDebugScreenshotsEnabled(this)

        switchBrainCheckEnabled.isChecked = GlyphSettings.isBrainCheckEnabled(this)
        seekBrainCheckDistraction.progress = GlyphSettings.getBrainCheckDistractionLevel(this)
        tvBrainCheckStatusA11y.visibility = if (a11yAvailable) View.VISIBLE else View.GONE
        layoutBrainCheckDetails.visibility = if (switchBrainCheckEnabled.isChecked) View.VISIBLE else View.GONE
        updateBrainCheckDistractionLabel(tvBrainCheckDistractionLbl, seekBrainCheckDistraction.progress)
        updateBrainCheckStatus(tvBrainCheckStatusDisplay, tvBrainCheckStatusA11y, a11yAvailable)

        applyProfileIconTint(seekA11ySpeedProfile.progress, switchLightMode.isChecked,
            imgProfileHuman, imgProfileFlash)
        imgProfileFlash.visibility = if (flashAvailable) View.VISIBLE else View.GONE

        showA11ySection(a11yAvailable && a11yUnlocked, sectionWrapperA11y)
        showDebugSection(devToolsAvailable, layoutDebugSection)
        applyPasswordButtonVisibility(btnPassword)
        applyLightMode(root, switchLightMode.isChecked)

        switchLightMode.setOnCheckedChangeListener { _, enabled ->
            applyLightMode(root, enabled)
            applyProfileIconTint(seekA11ySpeedProfile.progress, enabled,
                imgProfileHuman, imgProfileFlash)
        }

        seekA11ySpeedProfile.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                applyProfileIconTint(progress, switchLightMode.isChecked,
                    imgProfileHuman, imgProfileFlash)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        imgProfileHuman.setOnClickListener { showProfileInfo(GlyphSettings.A11Y_PROFILE_BALANCED); seekA11ySpeedProfile.progress = GlyphSettings.A11Y_PROFILE_BALANCED }
        imgProfileFlash.setOnClickListener {
            if (flashAvailable) {
                showProfileInfo(GlyphSettings.A11Y_PROFILE_FLASH)
                seekA11ySpeedProfile.progress = GlyphSettings.A11Y_PROFILE_FLASH
            }
        }

        switchGlyphA11y.setOnCheckedChangeListener { _, isChecked ->
            if (!a11yAvailable) { switchGlyphA11y.isChecked = false; return@setOnCheckedChangeListener }
            if (!isChecked && GlyphSettings.isA11yUnlocked(this)) {
                disableA11yButKeepPasswordAccepted()
                a11yUnlocked = false
                showA11ySection(false, sectionWrapperA11y)
                applyPasswordButtonVisibility(btnPassword)
                Toast.makeText(this, R.string.toast_a11y_disabled, Toast.LENGTH_SHORT).show()
            }
        }

        switchDebugOverlay.setOnCheckedChangeListener { _, isChecked ->
            if (!devToolsAvailable) { switchDebugOverlay.isChecked = false; return@setOnCheckedChangeListener }
            GlyphSettings.setDebugEnabled(this, isChecked)
        }
        switchDebugScreenshots.setOnCheckedChangeListener { _, isChecked ->
            if (!devToolsAvailable) { switchDebugScreenshots.isChecked = false; return@setOnCheckedChangeListener }
            GlyphSettings.setDebugScreenshotsEnabled(this, isChecked)
        }
        var suppressBrainCheckListener = false
        switchBrainCheckEnabled.setOnCheckedChangeListener { _, isChecked ->
            if (suppressBrainCheckListener) return@setOnCheckedChangeListener
            when {
                isChecked -> {
                    GlyphSettings.setBrainCheckEnabled(this, true)
                    layoutBrainCheckDetails.visibility = View.VISIBLE
                }
                GlyphSettings.isBrainCheckOptOutUnlocked(this) -> {
                    GlyphSettings.setBrainCheckEnabled(this, false)
                    layoutBrainCheckDetails.visibility = View.GONE
                }
                else -> {
                    suppressBrainCheckListener = true
                    switchBrainCheckEnabled.isChecked = true
                    suppressBrainCheckListener = false
                    promptBrainCheckOptOut(switchBrainCheckEnabled)
                }
            }
        }
        seekBrainCheckDistraction.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                updateBrainCheckDistractionLabel(tvBrainCheckDistractionLbl, progress)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {
                GlyphSettings.setBrainCheckDistractionLevel(this@SettingsActivity, seekBrainCheckDistraction.progress)
            }
        })
        btnBrainCheckReset.setOnClickListener {
            BrainCheckStore.resetAll(this)
            updateBrainCheckStatus(tvBrainCheckStatusDisplay, tvBrainCheckStatusA11y, a11yAvailable)
            Toast.makeText(this, R.string.toast_brain_check_streak_reset, Toast.LENGTH_SHORT).show()
        }

        btnPassword.setOnClickListener {
            promptPassword(sectionWrapperA11y, layoutDebugSection, btnPassword)
        }

        findViewById<Button>(R.id.btnOpenSetup).setOnClickListener {
            startActivity(Intent(this, SetupActivity::class.java))
        }

        tvSettingsTitle.setOnClickListener {
            if (!a11yAvailable) return@setOnClickListener
            if (GlyphSettings.isA11yUnlocked(this)) return@setOnClickListener
            titleTapCount += 1
            if (5 - titleTapCount > 0) return@setOnClickListener
            titleTapCount = 0
            promptPassword(sectionWrapperA11y, layoutDebugSection, btnPassword)
        }

        updateProfileStatus()
        findViewById<Button>(R.id.btnExportDeviceProfile).setOnClickListener {
            val cfg = ActiveDeviceConfig.get(this)
            if (cfg == null) {
                Toast.makeText(this, R.string.toast_profile_export_unavailable, Toast.LENGTH_SHORT).show()
            } else {
                startActivity(DeviceProfileStore.shareIntent(this, cfg))
            }
        }
        findViewById<Button>(R.id.btnImportDeviceProfile).setOnClickListener {
            importProfileLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        }
        findViewById<Button>(R.id.btnRemoveDeviceProfile).setOnClickListener {
            DeviceProfileStore.clear(this)
            updateProfileStatus()
            Toast.makeText(this, R.string.toast_profile_cleared, Toast.LENGTH_SHORT).show()
            if (GlyphSettings.isOverlayServiceRunning(this)) {
                Toast.makeText(
                    this,
                    getString(R.string.toast_profile_restart_required),
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        updatePackageStatus()
        findViewById<Button>(R.id.btnRepackPackage).setOnClickListener { startRepackFlow() }

        if (intent?.getBooleanExtra(PackageGate.EXTRA_RENAME_NOW, false) == true) {
            findViewById<View>(R.id.settingsRoot).post {
                val root = findViewById<ScrollView>(R.id.settingsRoot)
                val btn = findViewById<Button>(R.id.btnRepackPackage)
                runCatching { root.smoothScrollTo(0, btn.top) }
                startRepackFlow()
            }
        }

        updateDatabaseStatus()
        findViewById<Button>(R.id.btnExportGlyphData).setOnClickListener {
            startActivity(GlyphDataImporter.glyphDataShareIntent(this))
        }
        findViewById<Button>(R.id.btnImportGlyphData).setOnClickListener {
            importGlyphLauncher.launch(arrayOf("application/json", "*/*"))
        }
        findViewById<Button>(R.id.btnExportSequenceDB).setOnClickListener {
            startActivity(GlyphDataImporter.sequenceDBShareIntent(this))
        }
        findViewById<Button>(R.id.btnImportSequenceDB).setOnClickListener {
            importSeqLauncher.launch(arrayOf("application/json", "*/*"))
        }
        findViewById<Button>(R.id.btnResetDatabase).setOnClickListener {
            GlyphDataImporter.clearAllImports(this)
            updateDatabaseStatus()
            Toast.makeText(this, R.string.toast_db_reset, Toast.LENGTH_SHORT).show()
        }

        if (devToolsAvailable) {
            findViewById<Button>(R.id.btnGrabScreenData).setOnClickListener {
                val file = ScreenDataGrabber.saveToFile(this)
                startActivity(Intent.createChooser(
                    Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, getString(R.string.subject_screen_data))
                        putExtra(Intent.EXTRA_STREAM, androidx.core.content.FileProvider.getUriForFile(
                            this@SettingsActivity,
                            AppIdentity.fileProviderAuthority(this@SettingsActivity), file))
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }, getString(R.string.chooser_share_screen_data)
                ))
            }
        }

        findViewById<Button>(R.id.btnExportDebugScreenshots).setOnClickListener { exportDebugScreenshots() }
        findViewById<Button>(R.id.btnClearDebugScreenshots).setOnClickListener {
            Toast.makeText(this, getString(R.string.toast_screenshots_cleared, DebugScreenshotStore.clear(this)), Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.btnExportCrashLog).setOnClickListener { exportCrashLog() }
        findViewById<Button>(R.id.btnClearCrashLog).setOnClickListener {
            CrashLogger.clear(this)
            Toast.makeText(this, R.string.toast_crash_log_cleared, Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnSaveSettings).setOnClickListener {
            val color = when (rgColor.checkedRadioButtonId) {
                R.id.rbColorBlue  -> GlyphSettings.COLOR_BLUE
                R.id.rbColorGreen -> GlyphSettings.COLOR_GREEN
                R.id.rbColorRed   -> GlyphSettings.COLOR_RED
                else              -> GlyphSettings.COLOR_STANDARD
            }
            val miniColor = when (rgMiniColor.checkedRadioButtonId) {
                R.id.rbMiniColorWhite     -> GlyphSettings.MINI_COLOR_WHITE
                R.id.rbMiniColorLightGray -> GlyphSettings.MINI_COLOR_LIGHT_GRAY
                else                      -> GlyphSettings.MINI_COLOR_STANDARD
            }
            val thickness = when (rgThickness.checkedRadioButtonId) {
                R.id.rbThickMedium -> GlyphSettings.THICK_MEDIUM
                R.id.rbThickLarge  -> GlyphSettings.THICK_LARGE
                else               -> GlyphSettings.THICK_LIGHT
            }
            val profile = seekA11ySpeedProfile.progress
                .coerceIn(GlyphSettings.A11Y_PROFILE_BALANCED, GlyphSettings.A11Y_PROFILE_FLASH)
            GlyphSettings.save(
                this,
                color = color, thickness = thickness,
                mini = switchMini.isChecked, overlayGlyph = switchOverlayGlyph.isChecked,
                timeout = DEFAULT_OVERLAY_TIMEOUT_SECONDS, lightMode = switchLightMode.isChecked,
                miniGlyphColor = miniColor, largeGlyphInstant = true,
                promptCaptureRestart = switchPromptCapture.isChecked,
                debugEnabled = devToolsAvailable && switchDebugOverlay.isChecked,
                a11ySpeedProfile = profile,
                a11yEnabled = a11yAvailable && switchGlyphA11y.isChecked,
                firstDelayMinMs = timing.firstDelayMinMs, firstDelayMaxMs = timing.firstDelayMaxMs,
                drawDurationMinMs = timing.drawDurationMinMs, drawDurationMaxMs = timing.drawDurationMaxMs,
                betweenDelayMinMs = timing.betweenDelayMinMs, betweenDelayMaxMs = timing.betweenDelayMaxMs,
                jitterPx = DEFAULT_JITTER_PX, leadInPx = DEFAULT_LEAD_IN_PX,
                avoidRadiusPx = DEFAULT_AVOID_RADIUS,
            )
            finish()
        }
    }

    private fun showA11ySection(show: Boolean, wrapper: View) {
        wrapper.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun showDebugSection(show: Boolean, section: View) {
        section.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun applyPasswordButtonVisibility(btn: View) {
        btn.visibility = if (GlyphA11yBridge.isAvailable(this) && GlyphSettings.isA11yUnlocked(this))
            View.VISIBLE else View.GONE
    }

    private fun promptPassword(
        a11yWrapper: View, debugSection: View, passwordButton: View
    ) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(0xFFFFFFFF.toInt()); setHintTextColor(0xFF555555.toInt()); hint = getString(R.string.hint_password)
        }
        AlertDialog.Builder(this).setTitle(R.string.dialog_password_title).setView(input)
            .setPositiveButton(R.string.action_unlock) { _, _ ->
                when (input.text.toString()) {
                    "imyoura11y" -> {
                        if (!GlyphA11yBridge.isAvailable(this)) {
                            Toast.makeText(this, R.string.toast_a11y_not_available, Toast.LENGTH_SHORT).show()
                            return@setPositiveButton
                        }
                        unlockAndEnableA11y()
                        findViewById<Switch>(R.id.switchGlyphA11y).isChecked = true
                        showA11ySection(true, a11yWrapper)
                        applyPasswordButtonVisibility(passwordButton)
                        Toast.makeText(this, R.string.toast_a11y_unlocked, Toast.LENGTH_SHORT).show()
                    }
                    "debugme!" -> {
                        if (!(BuildConfig.DEBUG || BuildConfig.FEATURE_DEV_TOOLS)) {
                            Toast.makeText(this, R.string.toast_debug_not_available, Toast.LENGTH_SHORT).show()
                            return@setPositiveButton
                        }
                        GlyphSettings.unlockDebug(this)
                        showDebugSection(true, debugSection)
                        applyPasswordButtonVisibility(passwordButton)
                        Toast.makeText(this, R.string.toast_debug_unlocked, Toast.LENGTH_SHORT).show()
                    }
                    else -> Toast.makeText(this, R.string.toast_wrong_password, Toast.LENGTH_SHORT).show()
                }
            }.setNegativeButton(R.string.action_cancel, null).show()
    }

    private fun exportDebugScreenshots() {
        if (!DebugScreenshotStore.isAvailable()) {
            Toast.makeText(this, R.string.toast_not_available_in_build, Toast.LENGTH_SHORT).show(); return
        }
        val zip = DebugScreenshotStore.exportZip(this) ?: run {
            Toast.makeText(this, R.string.toast_no_screenshots, Toast.LENGTH_SHORT).show(); return
        }
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_SUBJECT, getString(R.string.subject_debug_screenshots))
            putExtra(Intent.EXTRA_STREAM, DebugScreenshotStore.shareUri(this@SettingsActivity, zip))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, getString(R.string.chooser_export)))
    }

    private fun exportCrashLog() {
        val text = CrashLogger.read(this)
        if (text.isBlank()) { Toast.makeText(this, R.string.toast_no_crash_log, Toast.LENGTH_SHORT).show(); return }
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, getString(R.string.subject_crash_log))
            putExtra(Intent.EXTRA_TEXT, text)
        }, getString(R.string.chooser_export)))
    }

    private fun unlockAndEnableA11y() = GlyphSettings.unlockAndEnableA11y(this)
    private fun disableA11yButKeepPasswordAccepted() = GlyphSettings.disableA11yButKeepPasswordAccepted(this)

    private fun showProfileInfo(profile: Int) {
        val name = GlyphSettings.profileName(this, profile)
        val tiers = GlyphSettings.speedBonusTiers(this, profile)
        val msg = tiers.joinToString("\n") { (label, lo, hi) -> "  $label:  $lo\u2013$hi%" } +
            "\n\n" + getString(R.string.speed_bonus_footer)
        AlertDialog.Builder(this).setTitle(name)
            .setMessage(msg).setPositiveButton(R.string.action_ok, null).show()
    }

    private fun applyProfileIconTint(profile: Int, lightMode: Boolean,
        human: ImageButton, flash: ImageButton) {
        val iconColor  = if (lightMode) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        val selectedBg = if (lightMode) 0xFFE0E0E0.toInt() else 0xFF1A2A38.toInt()
        listOf(human, flash).forEachIndexed { i, btn ->
            btn.setColorFilter(iconColor)
            btn.setBackgroundColor(if (i == profile) selectedBg else 0x00000000)
        }
    }

    private fun applyLightMode(root: View, enabled: Boolean) {
        val bg     = if (enabled) 0xFFF2F4F6.toInt() else 0xFF060F14.toInt()
        val panel  = if (enabled) 0xFFE8EDF2.toInt() else 0xFF111E28.toInt()
        val subpanel = if (enabled) 0xFFDDE3EA.toInt() else 0xFF0D1925.toInt()
        val header = if (enabled) 0xFFD0D8E0.toInt() else 0xFF071520.toInt()
        val txt    = if (enabled) 0xFF111111.toInt() else 0xFFCCCCCC.toInt()
        val dim    = if (enabled) 0xFF445566.toInt() else 0xFF556677.toInt()
        val subdim = if (enabled) 0xFF667788.toInt() else 0xFF99AABB.toInt()
        val gold   = if (enabled) 0xFF7A6400.toInt() else 0xFFB89800.toInt()
        root.setBackgroundColor(bg)
        applyLightModeRecursive(root, bg, panel, subpanel, header, txt, dim, subdim, gold)
    }

    private fun applyLightModeRecursive(view: View, bg: Int, panel: Int, subpanel: Int,
        header: Int, txt: Int, dim: Int, subdim: Int, gold: Int) {
        if (view.id == R.id.tvSettingsTitle) return
        when (view) {
            is Button      -> {  }
            is RadioButton -> view.setTextColor(txt)
            is Switch      -> {  }
            is TextView    -> {
                val t = view.text?.toString().orEmpty()
                view.setTextColor(when {
                    t == t.uppercase() && t.length >= 3 && !t.contains(" ") -> gold
                    view.textSize < 13f * resources.displayMetrics.scaledDensity -> dim
                    else -> txt
                })
            }
            is LinearLayout -> {
                if (view.background != null) {
                    view.setBackgroundColor(when {
                        view.paddingStart == 0 && view.paddingTop >= dpToInt(18) -> header
                        view.paddingStart == dpToInt(28) -> subpanel
                        else -> panel
                    })
                }
            }
        }
        if (view is ViewGroup) for (i in 0 until view.childCount)
            applyLightModeRecursive(view.getChildAt(i), bg, panel, subpanel, header, txt, dim, subdim, gold)
    }

    private fun dpToInt(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    private fun updateProfileStatus() {
        val tv = findViewById<TextView>(R.id.tvDeviceProfileStatus)
        val loaded = DeviceProfileStore.load(this)
        tv.text = when {
            loaded != null -> getString(R.string.profile_active, loaded.name)
            DeviceProfileStore.hasProfile(this) -> getString(R.string.profile_invalid)
            else -> getString(R.string.profile_missing)
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(repackStatusReceiver) }
        super.onDestroy()
    }

    private fun updatePackageStatus() {
        findViewById<TextView>(R.id.tvPackageName).text = PackageRepack.currentPackage(this)
        findViewById<Button>(R.id.btnRepackPackage).isEnabled = PackageRepack.canRepack(this)
    }

    private fun promptRepack() {
        val current = PackageRepack.currentPackage(this)
        val field = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(PackageRepack.suggestPackage(this@SettingsActivity))
            setSelectAllOnFocus(true)
            isSingleLine = true
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 0)
            addView(field)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.section_package_name)
            .setMessage(getString(R.string.package_repack_intro, current))
            .setView(container)
            .setPositiveButton(R.string.package_repack_install) { _, _ ->
                runRepack(field.text.toString().trim().lowercase())
            }
            .setNeutralButton(R.string.package_repack_random) { _, _ ->
                field.setText(PackageRepack.suggestPackage(this))
                field.setSelection(field.text.length)
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun runRepack(newPackage: String) {
        repackBusy = true
        repackTargetName = newPackage
        Toast.makeText(this, R.string.package_repack_working, Toast.LENGTH_SHORT).show()
        Thread {
            val outcome = runCatching { PackageRepack.repack(this, newPackage) }
            runOnUiThread {
                outcome.onSuccess { report ->
                    CrashLogger.event(
                        this,
                        "Repack built: manifest=${report.manifestHits} arsc=${report.arscHits} " +
                            "dexPatched=${report.dexPatched} dexSkipped=${report.dexSkipped}"
                    )
                    if (report.dexSkipped > 0) {
                        Toast.makeText(
                            this,
                            getString(R.string.package_repack_dex_left, report.dexSkipped),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    runCatching {
                        val id = PackageRepack.stageInstall(this)
                        repackSessionId = id
                        PackageRepack.commitStaged(this, id)
                        id
                    }.onSuccess { id ->
                            CrashLogger.event(this, "Repack committed: ${report.newPackage} session=$id")
                        }
                        .onFailure { e ->
                            repackBusy = false
                            CrashLogger.event(this, "Repack commit failed: ${PackageRepack.describe(e)}")
                            Toast.makeText(
                                this,
                                getString(R.string.package_repack_failed, e.message),
                                Toast.LENGTH_LONG
                            ).show()
                        }
                }.onFailure { e ->
                    repackBusy = false
                    CrashLogger.event(this, "Repack failed: ${PackageRepack.describe(e)}")
                    Toast.makeText(
                        this,
                        getString(R.string.package_repack_failed, e.message),
                        Toast.LENGTH_LONG
                    ).show()
                    updatePackageStatus()
                }
            }
        }.start()
    }

    private fun updateDatabaseStatus() {
        val tvGlyph = findViewById<TextView>(R.id.tvGlyphDataStatus)
        val tvSeq   = findViewById<TextView>(R.id.tvSequenceDBStatus)
        tvGlyph.text = when {
            !GlyphDataImporter.hasImportedGlyphData(this) -> getString(R.string.db_builtin)
            !GlyphDataImporter.hasValidGlyphImport(this)  -> getString(R.string.db_unusable)
            else -> getString(R.string.db_imported_glyphs, GlyphDataImporter.importedGlyphCount(this))
        }
        tvSeq.text = when {
            !GlyphDataImporter.hasImportedSequenceDB(this) -> getString(R.string.db_builtin)
            !GlyphDataImporter.hasValidSequenceImport(this) -> getString(R.string.db_unusable)
            else -> getString(R.string.db_imported_sequences, GlyphDataImporter.importedSequenceCount(this))
        }
    }

    private fun promptBrainCheckOptOut(switch: Switch) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(0xFFFFFFFF.toInt()); setHintTextColor(0xFF555555.toInt()); hint = getString(R.string.hint_password)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.brain_check_opt_out_title)
            .setMessage(R.string.brain_check_opt_out_message)
            .setView(input)
            .setPositiveButton(R.string.action_confirm) { _, _ ->
                if (input.text.toString() == BRAIN_CHECK_OPT_OUT_PASSWORD) {
                    GlyphSettings.unlockBrainCheckOptOut(this)
                    switch.isChecked = false
                    Toast.makeText(this, R.string.toast_brain_check_disabled, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, R.string.toast_wrong_password, Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun updateBrainCheckDistractionLabel(label: TextView, level: Int) {
        val name = getString(
            when (level.coerceIn(0, 3)) {
                GlyphSettings.DISTRACTION_NONE   -> R.string.distraction_none
                GlyphSettings.DISTRACTION_LOW    -> R.string.distraction_low
                GlyphSettings.DISTRACTION_MEDIUM -> R.string.distraction_medium
                else                             -> R.string.distraction_high
            }
        )
        label.text = getString(R.string.brain_check_distraction_label, name)
    }

    private fun updateBrainCheckStatus(displayStatus: TextView, a11yStatus: TextView, a11yAvailable: Boolean) {
        val casesDisplay = BrainCheckStore.current(this, BrainCheckStore.Channel.OVERLAY_DISPLAY)
        displayStatus.text = getString(R.string.brain_check_status_display, casesDisplay)
        if (a11yAvailable) {
            val casesA11y = BrainCheckStore.current(this, BrainCheckStore.Channel.A11Y_DRAW)
            a11yStatus.text = getString(R.string.brain_check_status_a11y, casesA11y)
        }
    }

    private fun readUriText(uri: android.net.Uri): String? = runCatching {
        contentResolver.openInputStream(uri)?.use { it.bufferedReader().readText() }
    }.getOrElse { e ->
        Toast.makeText(this, getString(R.string.toast_read_file_failed, e.message), Toast.LENGTH_LONG).show()
        null
    }
}
