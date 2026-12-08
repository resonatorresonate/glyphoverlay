package com.aol.calculator
import com.aol.calculator.config.DeviceConfig

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log

class StateDetector(private val config: DeviceConfig) {
    companion object {
        const val TAG = "GlyphOverlay"
        const val DUMP_INTERVAL = 60
        private val COLOR_YELLOW = Color.rgb(255, 198, 92)
        private val COLOR_BLUE   = Color.rgb(184, 187, 255)
        private val COLOR_BLACK  = Color.rgb(0, 0, 0)

        private const val SLOT_NOT_SAMPLED = -2
        private const val SLOT_UNKNOWN     = -1
        private const val SLOT_YELLOW      = 2

        private const val ROW_REPORT_MIN_INTERVAL_MS = 2_000L
        private fun rgb(c: Int) = "${Color.red(c)},${Color.green(c)},${Color.blue(c)}"
    }
    private class RowProbe {
        val slot     = IntArray(9) { SLOT_NOT_SAMPLED }
        val activePx = IntArray(9)
        val basePx   = IntArray(9)
        var lastSampled = -1
        fun record(i: Int, active: Int, base: Int) {
            activePx[i] = active
            basePx[i]   = base
            lastSampled = i
        }
    }
    private var dumpCounter = 0
    private var lastRowReportMs = 0L
    var onRowRejected: ((String) -> Unit)? = null

    private fun isSameColor(a: Int, b: Int, tolerance: Int = 100): Boolean =
        Math.abs(Color.red(a)   - Color.red(b))   +
        Math.abs(Color.green(a) - Color.green(b)) +
        Math.abs(Color.blue(a)  - Color.blue(b))  <= tolerance
    fun detect(bitmap: Bitmap, searchForNew: Boolean): IngressState {
        dumpCounter++
        val doDump = (dumpCounter >= DUMP_INTERVAL).also { if (it) dumpCounter = 0 }

        val probe = RowProbe()
        val result = tryY(bitmap, config.stateActiveY, config.stateY, searchForNew, probe)
        if (result == null) {
            reportRejectedRow(probe, config.stateActiveY, config.stateY)
            if (doDump) {
                val aP = bitmap.getPixel(slotX(4).coerceIn(0, bitmap.width - 1),
                    config.stateActiveY.coerceIn(0, bitmap.height - 1))
                val sP = bitmap.getPixel(slotX(4).coerceIn(0, bitmap.width - 1),
                    config.stateY.coerceIn(0, bitmap.height - 1))
                Log.d(TAG, "SCAN noMatch aY=${config.stateActiveY} act=${rgb(aP)} " +
                    "sY=${config.stateY} base=${rgb(sP)}")
            }
        } else if (doDump) {
            Log.d(TAG, "STATE $result")
        }

        return result ?: IngressState.Inactive
    }
    private fun tryY(
        bitmap: Bitmap,
        activeY: Int,
        stateY: Int,
        searchForNew: Boolean,
        probe: RowProbe? = null,
    ): IngressState? {
        var firstFilledIdx = -1
        var yellowIdx      = -1

        for (i in 0..8) {
            val x = slotX(i).coerceIn(0, bitmap.width - 1)
            val activePixel = bitmap.getPixel(x, activeY.coerceIn(0, bitmap.height - 1))
            val basePixel   = bitmap.getPixel(x, stateY.coerceIn(0, bitmap.height - 1))
            probe?.record(i, activePixel, basePixel)
            val slotValue: Int
            if (isSameColor(activePixel, COLOR_YELLOW)) {
                probe?.slot?.set(i, SLOT_YELLOW)
                if (yellowIdx != -1) return null
                yellowIdx = i
                slotValue = 1
            } else {
                slotValue = when {
                    isSameColor(basePixel, COLOR_BLUE)        -> 1
                    isSameColor(basePixel, COLOR_BLACK, 100)  -> 0
                    else -> {
                        probe?.slot?.set(i, SLOT_UNKNOWN)
                        return null
                    }
                }
                probe?.slot?.set(i, slotValue)
            }
            if (firstFilledIdx != -1) {
                val expected = if ((i - firstFilledIdx) % 2 == 0 && i <= 8 - firstFilledIdx) 1 else 0
                if (slotValue != expected) return null
            } else {
                if (slotValue == 1) firstFilledIdx = i
            }
        }
        if (firstFilledIdx == -1 || firstFilledIdx > 4) return null
        if (searchForNew) {
            val y = ((config.stateInputY * 3) + config.glyphMinY) / 4
            val from = bitmap.width / 5
            val to   = (bitmap.width * 4) / 5
            val yy   = y.coerceIn(0, bitmap.height - 1)
            for (x in from until to) {
                val pixel = bitmap.getPixel(x, yy)
                if (Color.red(pixel) != 0 || Color.green(pixel) != 0 || Color.blue(pixel) != 0) {
                    return null
                }
            }
        }
        val pos   = if (yellowIdx != -1) (yellowIdx - firstFilledIdx) / 2 else -1
        val total = 5 - firstFilledIdx
        val centerPx = bitmap.getPixel(
            config.centerX.coerceIn(0, bitmap.width - 1),
            config.stateInputY.coerceIn(0, bitmap.height - 1)
        )
        val isOutput = isSameColor(centerPx, COLOR_BLACK, 100)
        return if (isOutput) IngressState.Output(pos, total) else IngressState.Input(pos, total)
    }
    private fun reportRejectedRow(probe: RowProbe, activeY: Int, stateY: Int) {
        val listener = onRowRejected ?: return
        if (probe.slot.count { it == 1 || it == SLOT_YELLOW } < 2) return
        val now = System.currentTimeMillis()
        if (now - lastRowReportMs < ROW_REPORT_MIN_INTERVAL_MS) return
        lastRowReportMs = now
        val pattern = probe.slot.joinToString("") { value ->
            when (value) {
                1            -> "#"
                0            -> "."
                SLOT_YELLOW  -> "Y"
                SLOT_UNKNOWN -> "?"
                else         -> "_"
            }
        }
        val xs = (0..8).joinToString(",") { slotX(it).toString() }
        val interesting = (0..8)
            .filter { probe.slot[it] == SLOT_UNKNOWN || it == probe.lastSampled }
            .filter { probe.slot[it] != SLOT_NOT_SAMPLED }
        val detail = interesting.joinToString(" ") { i ->
            "slot$i(x=${slotX(i)} act=${rgb(probe.activePx[i])} base=${rgb(probe.basePx[i])})"
        }

        listener(
            "Hex row rejected: pattern=$pattern (#=blau Y=gelb .=schwarz ?=andere _=ungesampelt) " +
                "aY=$activeY sY=$stateY x=[$xs]" +
                (if (detail.isEmpty()) "" else " rgb: $detail") +
                " ref: gelb=${rgb(COLOR_YELLOW)}/tol100 blau=${rgb(COLOR_BLUE)}/tol100 schwarz=0,0,0/tol100"
        )
    }
    private fun slotX(i: Int): Int =
        config.stateMaxX * i / 8 + config.stateMinX * (8 - i) / 8
}
sealed class IngressState {
    object Inactive : IngressState()
    data class Output(val outPos: Int, val outTotal: Int) : IngressState()
    data class Input (val inPos: Int,  val inTotal: Int)  : IngressState()
    val isActive: Boolean get() = this !is Inactive
    val isOutput: Boolean get() = this is Output
    val isInput:  Boolean get() = this is Input
    fun getPos():   Int = when (this) { is Output -> outPos; is Input -> inPos; else -> 0 }
    fun getTotal(): Int = when (this) { is Output -> outTotal; is Input -> inTotal; else -> 0 }
}
