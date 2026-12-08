package com.aol.calculator

import android.Manifest
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Process
import android.os.SystemClock

object IngressPresence {

    val knownPackages = listOf("com.nianticproject.ingress", "com.google.android.apps.ingress")

    private const val A11Y_FRESH_MS = 4000L
    private const val USAGE_WINDOW_MS = 10_000L
    private const val EVENT_FOREGROUND = 1

    @Volatile private var seenPackage: String? = null
    @Volatile private var seenAtElapsedMs = 0L

    fun noteForeground(pkg: String?) {
        if (pkg.isNullOrEmpty()) return
        seenPackage = pkg
        seenAtElapsedMs = SystemClock.elapsedRealtime()
    }

    fun reset() {
        seenPackage = null
        seenAtElapsedMs = 0L
    }

    fun isKnown(pkg: String?): Boolean = pkg != null && pkg in knownPackages

    fun currentPackage(ctx: Context): String? {
        val fresh = freshA11yPackage()
        if (fresh != null) return fresh
        return topPackageFromUsageStats(ctx)
    }

    fun isIngressVisible(ctx: Context): Boolean {
        val pkg = currentPackage(ctx) ?: return true
        return isKnown(pkg)
    }

    fun hasOwnSignal(ctx: Context): Boolean = freshA11yPackage() != null || usageStatsGranted(ctx)

    fun launchIntent(ctx: Context): Intent? =
        knownPackages.firstNotNullOfOrNull { ctx.packageManager.getLaunchIntentForPackage(it) }

    fun source(ctx: Context): String = when {
        freshA11yPackage() != null -> "a11y"
        usageStatsGranted(ctx) -> "usagestats"
        else -> "unknown"
    }

    private fun freshA11yPackage(): String? {
        val pkg = seenPackage ?: return null
        return if (SystemClock.elapsedRealtime() - seenAtElapsedMs <= A11Y_FRESH_MS) pkg else null
    }

    fun usageStatsGranted(ctx: Context): Boolean {
        if (ctx.checkSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) ==
            PackageManager.PERMISSION_GRANTED) return true
        val ops = ctx.getSystemService(AppOpsManager::class.java) ?: return false
        return runCatching {
            @Suppress("DEPRECATION")
            ops.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName
            ) == AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)
    }

    private fun topPackageFromUsageStats(ctx: Context): String? {
        if (!usageStatsGranted(ctx)) return null
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return null
        val now = System.currentTimeMillis()
        return runCatching {
            val events = usm.queryEvents(now - USAGE_WINDOW_MS, now)
            val event = UsageEvents.Event()
            var best: String? = null
            var bestTime = 0L
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (event.eventType != EVENT_FOREGROUND) continue
                if (event.timeStamp < bestTime) continue
                bestTime = event.timeStamp
                best = event.packageName
            }
            best
        }.getOrNull()
    }
}
