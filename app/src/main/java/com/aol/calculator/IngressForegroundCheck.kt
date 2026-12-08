package com.aol.calculator

import android.app.ActivityManager
import android.content.Context

object IngressForegroundCheck {

    private const val INGRESS_PACKAGE = "com.nianticproject.ingress"

    fun isInForeground(context: Context): Boolean {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val processes = am.runningAppProcesses ?: return false
        return processes.any {
            it.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND &&
            it.pkgList?.contains(INGRESS_PACKAGE) == true
        }
    }
}
