package com.aol.calculator.config

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import com.aol.calculator.BuildConfig
import com.aol.calculator.CrashLogger

object PackageGate {

    private const val STOCK_ENCODED = "Y29tLmFvbC5leGFtcGxl"

    const val EXTRA_RENAME_NOW = "rename_now"

    fun stockPackage(): String = try {
        String(Base64.decode(STOCK_ENCODED, Base64.DEFAULT), Charsets.UTF_8)
    } catch (e: Exception) {
        ""
    }

    fun isStockPackage(ctx: Context): Boolean = ctx.packageName == stockPackage()

    fun mustRename(ctx: Context): Boolean = !BuildConfig.DEBUG && isStockPackage(ctx)

    fun selfUninstallIntent(activity: Activity): Intent? = try {
        Intent(Intent.ACTION_DELETE, Uri.parse("package:${activity.packageName}"))
    } catch (e: Exception) {
        CrashLogger.event(activity, "Self uninstall intent failed: ${e.message}")
        null
    }
}
