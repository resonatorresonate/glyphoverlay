package com.aol.calculator

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.aol.calculator.config.DeviceProfileStore

class SetupActivity : AppCompatActivity() {
    private data class Step(
        val title: String,
        val description: String,
        val buttonLabel: String?,
        val isDone: (() -> Boolean)?,
        val openAction: (() -> Unit)?,
        val statusText: ((Boolean) -> String)? = null,
    ) {
        var statusView: TextView? = null
        var actionButton: Button? = null
    }
    private val steps = mutableListOf<Step>()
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
                refreshStatuses()
            }
            .onFailure { e ->
                Toast.makeText(
                    this,
                    getString(R.string.toast_import_failed, e.message),
                    Toast.LENGTH_LONG
                ).show()
            }
    }
    private val lightMode get() = GlyphSettings.getLightMode(this)
    private fun dp(v: Float): Int = (v * resources.displayMetrics.density).toInt()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLogger.event(this, "SetupActivity opened")
        buildSteps()
        setContentView(buildContent())
    }

    override fun onResume() {
        super.onResume()
        refreshStatuses()
    }
    private fun buildSteps() {
        steps.clear()
        steps += Step(
            title = getString(R.string.profile_title),
            description = getString(R.string.profile_setup_desc),
            buttonLabel = getString(R.string.profile_button),
            isDone = { DeviceProfileStore.load(this) != null },
            openAction = {
                importProfileLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            },
            statusText = { done ->
                val name = DeviceProfileStore.load(this)?.name
                if (done && name != null) getString(R.string.profile_loaded, name)
                else getString(R.string.profile_missing)
            },
        )
        steps += Step(
            title = getString(R.string.perm_overlay_title),
            description = getString(R.string.perm_overlay_desc),
            buttonLabel = getString(R.string.perm_overlay_button),
            isDone = { Settings.canDrawOverlays(this) },
            openAction = {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            },
        )
        steps += Step(
            title = getString(R.string.perm_capture_title),
            description = getString(R.string.perm_capture_desc),
            buttonLabel = null,
            isDone = null,
            openAction = null,
        )
        if (PlatformCapabilities.requiresNotificationPermission()) {
            steps += Step(
                title = getString(R.string.perm_notifications_title),
                description = getString(R.string.perm_notifications_desc),
                buttonLabel = getString(R.string.perm_notifications_button),
                isDone = {
                    ContextCompat.checkSelfPermission(
                        this, Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
                },
                openAction = {
                    startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                    )
                },
            )
        }
        steps += Step(
            title = getString(R.string.perm_battery_title),
            description = getString(R.string.perm_battery_desc),
            buttonLabel = getString(R.string.perm_battery_button),
            isDone = { isIgnoringBatteryOptimizations() },
            openAction = {
                try {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                } catch (_: Exception) {
                    startActivity(Intent(Settings.ACTION_SETTINGS))
                }
            },
        )
        if (GlyphA11yBridge.isAvailable(this)) {
            steps += Step(
                title = getString(R.string.perm_a11y_title),
                description = getString(R.string.perm_a11y_desc),
                buttonLabel = getString(R.string.perm_a11y_button),
                isDone = { GlyphA11yBridge.isServiceEnabled(this) },
                openAction = { startActivity(PlatformCapabilities.accessibilitySettingsIntent()) },
            )
        }
    }

    private fun buildContent(): View {
        val bg = if (lightMode) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
        val primaryText = if (lightMode) 0xFF000000.toInt() else 0xFFEEEEEE.toInt()
        val secondaryText = if (lightMode) 0xFF555555.toInt() else 0xFFBBBBBB.toInt()
        val scroll = ScrollView(this).apply {
            setBackgroundColor(bg)
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24f), dp(28f), dp(24f), dp(28f))
        }
        scroll.addView(root)
        root.addView(TextView(this).apply {
            text = getString(R.string.setup_welcome_title)
            setTextColor(primaryText)
            textSize = 22f
            setPadding(0, 0, 0, dp(6f))
        })
        root.addView(TextView(this).apply {
            text = getString(R.string.setup_welcome_subtitle)
            setTextColor(secondaryText)
            textSize = 14f
            setPadding(0, 0, 0, dp(20f))
        })
        steps.forEach { step -> root.addView(buildStepCard(step), cardParams(dp(12f))) }
        root.addView(buildDisclaimerCard(primaryText, secondaryText), cardParams(dp(20f)))
        val doneButton = Button(this).apply {
            text = getString(R.string.setup_finish_button)
            gravity = Gravity.CENTER
            setOnClickListener {
                GlyphSettings.setSetupCompleted(this@SetupActivity, true)
                CrashLogger.event(this@SetupActivity, "Setup completed by user")
                finish()
            }
        }
        root.addView(doneButton, cardParams(dp(4f)))

        return scroll
    }
    private fun cardParams(topMargin: Int) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT,
    ).apply { setMargins(0, topMargin, 0, 0) }
    private fun buildStepCard(step: Step): View {
        val cardBg = if (lightMode) 0xFFF2F2F2.toInt() else 0xFF141414.toInt()
        val stroke = if (lightMode) 0xFFDDDDDD.toInt() else 0xFF2A2A2A.toInt()
        val primaryText = if (lightMode) 0xFF000000.toInt() else 0xFFEEEEEE.toInt()
        val secondaryText = if (lightMode) 0xFF555555.toInt() else 0xFFBBBBBB.toInt()

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14f).toFloat()
                setColor(cardBg)
                setStroke(dp(1f).coerceAtLeast(1), stroke)
            }
        }

        card.addView(TextView(this).apply {
            text = step.title
            setTextColor(primaryText)
            textSize = 16f
        })
        card.addView(TextView(this).apply {
            text = step.description
            setTextColor(secondaryText)
            textSize = 13f
            setPadding(0, dp(3f), 0, 0)
        })
        if (step.isDone != null) {
            val statusView = TextView(this).apply {
                textSize = 13f
                setPadding(0, dp(6f), 0, 0)
            }
            step.statusView = statusView
            card.addView(statusView)
        }
        if (step.buttonLabel != null && step.openAction != null) {
            val button = Button(this).apply {
                text = step.buttonLabel
                gravity = Gravity.CENTER
                setOnClickListener { step.openAction.invoke() }
            }
            step.actionButton = button
            card.addView(button, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8f) })
        }
        return card
    }
    private fun buildDisclaimerCard(primaryText: Int, secondaryText: Int): View {
        val cardBg = if (lightMode) 0xFFFFF4E5.toInt() else 0xFF1E1710.toInt()
        val stroke = if (lightMode) 0xFFE0B87A.toInt() else 0xFF4A3A20.toInt()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14f).toFloat()
                setColor(cardBg)
                setStroke(dp(1f).coerceAtLeast(1), stroke)
            }
        }
        card.addView(TextView(this).apply {
            text = getString(R.string.setup_disclaimer_title)
            setTextColor(primaryText)
            textSize = 16f
        })
        card.addView(TextView(this).apply {
            text = getString(R.string.setup_disclaimer_body)
            setTextColor(secondaryText)
            textSize = 13f
            setPadding(0, dp(3f), 0, 0)
        })
        return card
    }
    private fun refreshStatuses() {
        val okColor = 0xFF00CC44.toInt()
        val pendingColor = 0xFFFFAA00.toInt()
        steps.forEach { step ->
            val done = step.isDone?.invoke() ?: return@forEach
            step.statusView?.apply {
                text = step.statusText?.invoke(done)
                    ?: getString(if (done) R.string.setup_status_granted else R.string.setup_status_pending)
                setTextColor(if (done) okColor else pendingColor)
            }
            step.actionButton?.isEnabled = !done
        }
    }
    private fun isIgnoringBatteryOptimizations(): Boolean = try {
        (getSystemService(POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)
    } catch (_: Exception) {
        true
    }
}
