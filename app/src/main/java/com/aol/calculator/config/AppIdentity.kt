package com.aol.calculator.config

import android.content.Context

object AppIdentity {

    fun fileProviderAuthority(pkg: String): String = "$pkg.fileprovider"

    fun fileProviderAuthority(ctx: Context): String =
        fileProviderAuthority(ctx.packageName)

    fun actionClose(pkg: String): String = "$pkg.ACTION_CLOSE"

    fun actionScreenCapture(pkg: String): String =
        "$pkg.ACTION_REQUEST_SCREEN_CAPTURE"

    fun actionRepackStatus(pkg: String): String =
        "$pkg.ACTION_REPACK_STATUS"
}
