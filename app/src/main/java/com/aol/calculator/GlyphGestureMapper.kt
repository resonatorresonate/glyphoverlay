package com.aol.calculator
import com.aol.calculator.config.DeviceConfig

object GlyphGestureMapper {
    fun glyphToPoints(cfg: DeviceConfig, glyph: GlyphData.Glyph): List<GlyphPoint> {
        return glyph.sequence.map { nodeIndex ->
            GlyphPoint(
                x = cfg.nodeX(nodeIndex).toFloat(),
                y = cfg.nodeY(nodeIndex).toFloat()
            )
        }
    }
}
