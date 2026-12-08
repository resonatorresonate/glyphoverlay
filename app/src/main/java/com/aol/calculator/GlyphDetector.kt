package com.aol.calculator
import com.aol.calculator.config.DeviceConfig

import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.graphics.get
import kotlin.math.sqrt

class GlyphDetector(private val config: DeviceConfig) {
    var lastBitset = 0
        private set
    fun detect(bitmap: Bitmap): GlyphData.Glyph? {
        val basic = detectBasicGlyph(bitmap) ?: return null
        return GlyphData.improve(bitmap, basic, this)
    }

    fun detectBasicGlyph(bitmap: Bitmap): GlyphData.Glyph? {
        val bitset = computeStateBitset(bitmap)
        if (bitset == 0) return null
        return GlyphData.glyphs.firstOrNull { it.bitset == bitset }
    }
    fun computeStateBitset(bitmap: Bitmap): Int {
        var bitset = 0
        for (i in 0 until DeviceConfig.NODE_COUNT) {
            val x = config.nodeX(i).coerceIn(0, bitmap.width - 1)
            val y = config.nodeY(i).coerceIn(0, bitmap.height - 1)
            if (isWhite(bitmap[x, y])) bitset = bitset or (1 shl i)
        }
        lastBitset = bitset
        return bitset
    }
    fun computeBitset(bitmap: Bitmap): Int = computeStateBitset(bitmap)
    fun resetState() {
        lastBitset = 0
    }
    fun isWhite(pixel: Int): Boolean =
        (pixel and 0x808080) == 0x808080
    fun isBright(pixel: Int): Boolean =
        Color.red(pixel) + Color.green(pixel) + Color.blue(pixel) > 100
    fun isConnected(bitmap: Bitmap, nodeA: Int, nodeB: Int): Boolean {
        val x1 = config.nodeX(nodeA).toFloat()
        val y1 = config.nodeY(nodeA).toFloat()
        val x2 = config.nodeX(nodeB).toFloat()
        val y2 = config.nodeY(nodeB).toFloat()
        val cx = (x1 + x2) / 2f
        val cy = (y1 + y2) / 2f
        val dx = x2 - x1
        val dy = y2 - y1
        val dist = sqrt((dx * dx + dy * dy).toDouble()).toFloat()
        if (dist == 0f) return false

        val stepX = (x1 - x2) / dist
        val stepY = (y2 - y1) / dist
        val halfR = config.glyphRadius / 2
        for (i in -halfR until halfR) {
            val px = (cx + i * stepY).toInt().coerceIn(0, bitmap.width - 1)
            val py = (cy + i * stepX).toInt().coerceIn(0, bitmap.height - 1)
            if (isBright(bitmap[px, py])) return true
        }
        return false
    }

    fun debugPixels(bitmap: Bitmap): String = buildString {
        for (i in 0 until DeviceConfig.NODE_COUNT) {
            val x = config.nodeX(i).coerceIn(0, bitmap.width - 1)
            val y = config.nodeY(i).coerceIn(0, bitmap.height - 1)
            val rawPixel = bitmap[x, y]
            val rawBrightness = (Color.red(rawPixel) + Color.green(rawPixel) + Color.blue(rawPixel)) / 3
            val mark = if (isWhite(rawPixel)) "W" else "."
            append("$i($x,$y):raw=$rawBrightness[$mark] ")
        }
    }
}
