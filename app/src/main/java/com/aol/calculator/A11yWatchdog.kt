package com.aol.calculator

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

object A11yWatchdog {
    const val CHANNEL_ID = "GlyphA11yStatus"
    const val NOTIF_ID   = 42
    @Volatile private var lastKnownAlive = true
    @Volatile private var monitoring     = false
    private var stateListener: AccessibilityManager.AccessibilityStateChangeListener? = null
    fun start(ctx: Context) {
        if (monitoring) return
        monitoring = true
        createChannel(ctx)

        val am = ctx.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        stateListener = AccessibilityManager.AccessibilityStateChangeListener { enabled ->
            if (!enabled) {
                onServiceDead(ctx, "Accessibility system disabled")
            } else {

                if (isServiceRunning(ctx)) onServiceAlive(ctx)
            }
        }
        am.addAccessibilityStateChangeListener(stateListener!!)

        lastKnownAlive = GlyphSettings.isA11yEnabled(ctx) && isServiceRunning(ctx)
    }
    fun stop(ctx: Context) {
        monitoring = false
        lastKnownAlive = true
        val am = ctx.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        stateListener?.let { am.removeAccessibilityStateChangeListener(it) }
        stateListener = null
        dismissNotification(ctx)
    }
    fun poll(ctx: Context) {
        if (!GlyphSettings.isA11yEnabled(ctx)) {
            if (!lastKnownAlive) dismissNotification(ctx)
            lastKnownAlive = true
            return
        }
        if (isServiceRunning(ctx)) onServiceAlive(ctx)
        else onServiceDead(ctx, "Service not in enabled list (killed by system or update)")
    }

    fun isServiceRunning(ctx: Context): Boolean {
        val am = ctx.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        return am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { it.resolveInfo.serviceInfo.packageName == ctx.packageName }
    }
    private fun onServiceAlive(ctx: Context) {
        if (!lastKnownAlive) {
            CrashLogger.event(ctx, "GlyphA11y service restored")
            dismissNotification(ctx)
        }
        lastKnownAlive = true
    }
    private fun onServiceDead(ctx: Context, reason: String) {
        if (lastKnownAlive) {
            CrashLogger.warning(ctx, "GlyphA11y service stopped: $reason")
            showNotification(ctx)
        }
        lastKnownAlive = false
    }

    private fun createChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                ctx.getString(R.string.notif_channel_a11y),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply { description = ctx.getString(R.string.notif_channel_a11y_desc) }
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }
    private fun showNotification(ctx: Context) {
        val a11yPi = pendingActivity(ctx, 0, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        val battPi = pendingActivity(ctx, 1, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        val builder = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle(ctx.getString(R.string.notif_a11y_title))
            .setContentText(ctx.getString(R.string.notif_a11y_text))
            .setStyle(NotificationCompat.BigTextStyle().bigText(buildMessage(ctx)))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOnlyAlertOnce(true)
            .setContentIntent(a11yPi)
            .setAutoCancel(false)
            .addAction(0, ctx.getString(R.string.notif_action_accessibility_settings), a11yPi)
            .addAction(0, ctx.getString(R.string.notif_action_battery_settings), battPi)
        if (isXiaomi()) {
            miuiBatteryIntent(ctx)?.let { intent ->
                builder.addAction(0, ctx.getString(R.string.notif_action_miui_restrictions), pendingActivity(ctx, 2, intent))
            }
        }
        runCatching { NotificationManagerCompat.from(ctx).notify(NOTIF_ID, builder.build()) }
    }

    private fun dismissNotification(ctx: Context) {
        runCatching { NotificationManagerCompat.from(ctx).cancel(NOTIF_ID) }
    }
    private fun buildMessage(ctx: Context) = buildString {
        appendLine(ctx.getString(R.string.a11y_dead_intro))
        appendLine()
        appendLine(ctx.getString(R.string.a11y_dead_causes))
        appendLine(ctx.getString(R.string.a11y_dead_cause_update))
        appendLine(ctx.getString(R.string.a11y_dead_cause_battery))
        if (isXiaomi()) appendLine(ctx.getString(R.string.a11y_dead_cause_miui))
        appendLine()
        appendLine(ctx.getString(R.string.a11y_dead_fix))
        appendLine(ctx.getString(R.string.a11y_dead_fix_1))
        appendLine(ctx.getString(R.string.a11y_dead_fix_2))
        if (isXiaomi()) {
            appendLine(ctx.getString(R.string.a11y_dead_fix_3_miui))
            appendLine(ctx.getString(R.string.a11y_dead_fix_4_miui))
        } else {
            appendLine(ctx.getString(R.string.a11y_dead_fix_3))
        }
    }

    fun isXiaomi(): Boolean {
        val m = Build.MANUFACTURER.lowercase()
        val b = Build.BRAND.lowercase()
        return m in setOf("xiaomi", "redmi", "poco") || b in setOf("xiaomi", "redmi", "poco")
    }
    private fun miuiBatteryIntent(ctx: Context): Intent? {
        val pm = ctx.packageManager
        val candidates = listOf(
            Intent("miui.intent.action.POWER_HIDE_MODE_APP_LIST").apply {
                putExtra("package", ctx.packageName)
            },
            Intent().apply {
                setClassName(
                    "com.miui.powerkeeper",
                    "com.miui.powerkeeper.ui.HiddenAppsContainerManagementActivity",
                )
                putExtra("package_name", ctx.packageName)
                putExtra("package_label", ctx.getString(R.string.app_name))
            },
            Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                setClassName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity",
                )
            },
        )
        return candidates.firstOrNull { pm.resolveActivity(it, 0) != null }
    }
    private fun pendingActivity(ctx: Context, requestCode: Int, intent: Intent) =
        PendingIntent.getActivity(
            ctx, requestCode, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}
