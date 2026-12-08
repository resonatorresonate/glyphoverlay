package com.aol.calculator

import android.content.Context
import com.aol.calculator.config.ActiveDeviceConfig
import com.aol.calculator.config.DeviceConfig
import kotlin.random.Random

object GlyphA11yBridge {
    fun isAvailable(context: Context): Boolean =
        BuildConfig.FEATURE_GLYPH_A11Y && ActiveDeviceConfig.isGlyphA11yEnabledForActiveConfig(context)

    fun isEnabled(context: Context): Boolean =
        isAvailable(context) && GlyphSettings.isA11yEnabled(context)

    fun isServiceEnabled(context: Context): Boolean =
        PlatformCapabilities.isAccessibilityServiceEnabled(context, GlyphAccessibilityService::class.java)

    fun submitGlyphs(context: Context, cfg: DeviceConfig, glyphs: List<GlyphData.Glyph>) {
        if (!isEnabled(context) || glyphs.isEmpty()) return
        val allNodePoints = (0 until DeviceConfig.NODE_COUNT).map { nodeIndex ->
            GlyphPoint(
                x = cfg.nodeX(nodeIndex).toFloat(),
                y = cfg.nodeY(nodeIndex).toFloat()
            )
        }
        val sequenceTiming = GlyphSettings.getTimingConfigForSequence(
            context, glyphs.size, glyphs.maxOf { it.sequence.size }
        )
        glyphs.forEachIndexed { index, glyph ->
            val points = GlyphGestureMapper.glyphToPoints(cfg, glyph)
            if (points.size >= 2) {
                val timing = GlyphSettings.getTimingConfigForSequence(
                    context, glyphs.size, glyph.sequence.size
                )
                val preDelayMs = if (index == 0) {
                    Random.nextInt(sequenceTiming.firstDelayMinMs, sequenceTiming.firstDelayMaxMs + 1).toLong()
                } else {
                    Random.nextInt(sequenceTiming.betweenDelayMinMs, sequenceTiming.betweenDelayMaxMs + 1).toLong()
                }
                val durationMs = Random.nextInt(timing.drawDurationMinMs, timing.drawDurationMaxMs + 1).toLong()
                GlyphGestureBus.submit(
                    GlyphGestureCommand(
                        points = points,
                        allNodePoints = allNodePoints,
                        activeNodeIndices = glyph.sequence,
                        nodeRadiusPx = cfg.glyphRadius.toFloat(),
                        edgeFixpoints = cfg.edgeFixpoints,
                        durationMs = durationMs,
                        preDelayMs = preDelayMs,
                        label = glyph.name,
                        sequenceIndex = index,
                        sequenceTotal = glyphs.size,
                    )
                )
            }
        }
    }
}
