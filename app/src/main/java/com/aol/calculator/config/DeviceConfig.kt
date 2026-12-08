package com.aol.calculator.config

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

fun fromPG(
    name: String,
    screenWidth: Int,
    screenHeight: Int,
    stateHalfWidth: Int,
    stateActiveY: Int,
    stateY: Int,
    stateInputY: Int,
    miniGlyphY: Int = -1,
    glyphMinX_raw: Int,
    glyphMinY_raw: Int,
    glyphMaxY_raw: Int,
    glyphRadius_raw: Int,
    features: FeatureFlags = FeatureFlags(),
    edgeFixpoints: List<EdgeFixpointOverride> = emptyList(),
    glyphDetectionOnThreshold: Int = 220,
    glyphDetectionOffThreshold: Int = 120,
    glyphDetectionSampleRadius: Int = 2,
    glyphDetectionStableFrames: Int = 2,
): DeviceConfig = DeviceConfig.fromPG(
    name = name,
    screenWidth = screenWidth,
    screenHeight = screenHeight,
    stateHalfWidth = stateHalfWidth,
    stateActiveY = stateActiveY,
    stateY = stateY,
    stateInputY = stateInputY,
    miniGlyphY = miniGlyphY,
    glyphMinX_raw = glyphMinX_raw,
    glyphMinY_raw = glyphMinY_raw,
    glyphMaxY_raw = glyphMaxY_raw,
    glyphRadius_raw = glyphRadius_raw,
    features = features,
    edgeFixpoints = edgeFixpoints,
    glyphDetectionOnThreshold = glyphDetectionOnThreshold,
    glyphDetectionOffThreshold = glyphDetectionOffThreshold,
    glyphDetectionSampleRadius = glyphDetectionSampleRadius,
    glyphDetectionStableFrames = glyphDetectionStableFrames,
)

@Parcelize
data class EdgeFixpointOverride(
    val fromNode: Int,
    val toNode: Int,
    val viaFromNode: Int,
    val viaToNode: Int,
    val t: Float = 0.5f,
) : Parcelable

@Parcelize
data class DeviceConfig(
    val name: String,
    val features: FeatureFlags = FeatureFlags(),
    val screenWidth: Int,
    val screenHeight: Int,
    val centerX: Int,
    val stateMinX: Int,
    val stateMaxX: Int,
    val stateActiveY: Int,
    val stateY: Int,
    val stateInputY: Int,
    val miniGlyphY: Int = -1,
    val glyphMinX: Int,
    val glyphMaxX: Int,
    val glyphMinY: Int,
    val glyphMaxY: Int,
    val glyphRadius: Int,
    val edgeFixpoints: List<EdgeFixpointOverride> = emptyList(),
    val glyphDetectionOnThreshold: Int = 220,
    val glyphDetectionOffThreshold: Int = 120,
    val glyphDetectionSampleRadius: Int = 2,
    val glyphDetectionStableFrames: Int = 2,
) : Parcelable {

    fun nodeX(n: Int): Int {
        val rawX = RAW_POSITIONS[n * 2]
        return (glyphMinX * (1f - rawX) + glyphMaxX * rawX).toInt()
    }

    fun nodeY(n: Int): Int {
        val rawY = RAW_POSITIONS[n * 2 + 1]
        return (glyphMinY * (1f - rawY) + glyphMaxY * rawY).toInt()
    }

    companion object {
        val RAW_POSITIONS = floatArrayOf(
            0.00f, 0.25f,
            0.00f, 0.75f,
            0.25f, 0.375f,
            0.25f, 0.625f,
            0.50f, 0.00f,
            0.50f, 0.50f,
            0.50f, 1.00f,
            0.75f, 0.375f,
            0.75f, 0.625f,
            1.00f, 0.25f,
            1.00f, 0.75f,
        )

        const val NODE_COUNT = 11

        fun fromPG(
            name: String,
            screenWidth: Int,
            screenHeight: Int,
            stateHalfWidth: Int,
            stateActiveY: Int,
            stateY: Int,
            stateInputY: Int,
            miniGlyphY: Int = -1,
            glyphMinX_raw: Int,
            glyphMinY_raw: Int,
            glyphMaxY_raw: Int,
            glyphRadius_raw: Int,
            features: FeatureFlags = FeatureFlags(),
            edgeFixpoints: List<EdgeFixpointOverride> = emptyList(),
            glyphDetectionOnThreshold: Int = 220,
            glyphDetectionOffThreshold: Int = 120,
            glyphDetectionSampleRadius: Int = 2,
            glyphDetectionStableFrames: Int = 2,
        ): DeviceConfig {
            val centerX   = screenWidth / 2
            val stateMinX = centerX - stateHalfWidth * 2
            val stateMaxX = screenWidth - stateMinX
            val r         = glyphRadius_raw / 2
            return DeviceConfig(
                name         = name,
                features     = features,
                screenWidth  = screenWidth,
                screenHeight = screenHeight,
                centerX      = centerX,
                stateMinX    = stateMinX,
                stateMaxX    = stateMaxX,
                stateActiveY = stateActiveY,
                stateY       = stateY,
                stateInputY  = stateInputY,
                miniGlyphY   = if (miniGlyphY >= 0) miniGlyphY else stateY,
                glyphMinX    = glyphMinX_raw + r,
                glyphMaxX    = screenWidth - (glyphMinX_raw + r),
                glyphMinY    = glyphMinY_raw + r,
                glyphMaxY    = glyphMaxY_raw - r,
                glyphRadius  = r,
                edgeFixpoints = edgeFixpoints,
                glyphDetectionOnThreshold = glyphDetectionOnThreshold,
                glyphDetectionOffThreshold = glyphDetectionOffThreshold,
                glyphDetectionSampleRadius = glyphDetectionSampleRadius,
                glyphDetectionStableFrames = glyphDetectionStableFrames,
            )
        }

    }
}
