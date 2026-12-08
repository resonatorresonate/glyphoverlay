package com.aol.calculator.config

import android.content.Context

object ActiveDeviceConfig {
    private val FALLBACK_FEATURES = FeatureFlags(
        glyphA11yEnabled = false,
        devToolsEnabled = false,
        flashSpeedProfileEnabled = false,
        crashLogExportEnabled = true,
    )
    fun get(context: Context): DeviceConfig? = DeviceProfileStore.load(context)
    fun isLoaded(context: Context): Boolean = get(context) != null
    fun nameOrNull(context: Context): String? = get(context)?.name
    private fun features(context: Context): FeatureFlags =
        get(context)?.features ?: FALLBACK_FEATURES
    fun isGlyphA11yEnabledForActiveConfig(context: Context): Boolean = features(context).glyphA11yEnabled
    fun isFlashSpeedProfileEnabledForActiveConfig(context: Context): Boolean = features(context).flashSpeedProfileEnabled
    fun areDevToolsEnabledForActiveConfig(context: Context): Boolean = features(context).devToolsEnabled
}
