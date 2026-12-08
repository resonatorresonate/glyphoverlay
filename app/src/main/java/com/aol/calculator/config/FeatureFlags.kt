package com.aol.calculator.config

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

@Parcelize
data class FeatureFlags(
    val glyphA11yEnabled: Boolean = false,
    val devToolsEnabled: Boolean = false,
    val flashSpeedProfileEnabled: Boolean = false,
    val crashLogExportEnabled: Boolean = true,
) : Parcelable
