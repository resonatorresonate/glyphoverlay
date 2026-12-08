package com.aol.calculator

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

object PlatformCapabilities {
    val sdkInt: Int
        get() = Build.VERSION.SDK_INT
    val isAndroid10: Boolean
        get() = sdkInt == Build.VERSION_CODES.Q

    val isAndroid11Plus: Boolean
        get() = sdkInt >= Build.VERSION_CODES.R

    val isAndroid13Plus: Boolean
        get() = sdkInt >= Build.VERSION_CODES.TIRAMISU

    fun supportsForegroundServiceStart(): Boolean = sdkInt >= Build.VERSION_CODES.O
    fun supportsMediaProjectionForegroundServiceType(): Boolean = sdkInt >= Build.VERSION_CODES.Q
    fun supportsReceiverExportFlags(): Boolean = sdkInt >= Build.VERSION_CODES.TIRAMISU
    fun supportsTypedParcelableExtras(): Boolean = sdkInt >= Build.VERSION_CODES.TIRAMISU
    fun supportsCurrentWindowMetrics(): Boolean = sdkInt >= Build.VERSION_CODES.R
    fun supportsApplicationOverlayWindowType(): Boolean = sdkInt >= Build.VERSION_CODES.O
    fun supportsDisplayCutoutMode(): Boolean = sdkInt >= Build.VERSION_CODES.P
    fun supportsNotificationChannels(): Boolean = sdkInt >= Build.VERSION_CODES.O
    fun requiresNotificationPermission(): Boolean = sdkInt >= Build.VERSION_CODES.TIRAMISU
    fun supportsAccessibilityGestureDispatch(): Boolean = sdkInt >= Build.VERSION_CODES.N

    fun supportsContinuedGestureStrokes(): Boolean = sdkInt >= Build.VERSION_CODES.O

    fun supportsAccessibilityReadinessSignals(): Boolean = sdkInt >= Build.VERSION_CODES.LOLLIPOP
    fun isAccessibilityServiceEnabled(context: Context, serviceClass: Class<*>): Boolean {
        val expected = ComponentName(context, serviceClass).flattenToString()
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }
    fun accessibilitySettingsIntent(): Intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)

    fun isIngressInForeground(context: Context): Boolean {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val processes = am.runningAppProcesses ?: return true
        val foreign = processes.filter { it.pid != android.os.Process.myPid() }
        if (foreign.isEmpty()) return true
        return foreign.any {
            it.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND &&
            it.pkgList?.contains("com.nianticproject.ingress") == true
        }
    }
}
