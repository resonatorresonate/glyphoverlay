package com.aol.calculator
import com.aol.calculator.config.DeviceConfig

import android.graphics.Bitmap
import android.util.Log
import java.util.Arrays

class Detector(private val config: DeviceConfig) {
    companion object {
        const val TAG = "GlyphOverlay"
        const val MAX_GLYPHS = 6
    }
    private val stateDetector  = StateDetector(config)
    private val glyphDetector  = GlyphDetector(config)
    val glyphMemory = arrayOfNulls<GlyphData.Glyph>(MAX_GLYPHS)

    var state: IngressState = IngressState.Inactive
        private set

    private var lastActiveState: IngressState = IngressState.Inactive
    var debugBitset = 0
    var debugNodes  = 0

    var onGlyphLearned: ((pos: Int, name: String, origin: String) -> Unit)? = null

    var onRowRejected: ((String) -> Unit)?
        get() = stateDetector.onRowRejected
        set(value) { stateDetector.onRowRejected = value }
    fun detect(bitmap: Bitmap) {
        val detectedState = stateDetector.detect(bitmap, !state.isActive)
        if (detectedState != state) {
            state = detectedState
            if (detectedState.isOutput) {
                val out = detectedState as IngressState.Output

                if (out.outPos >= 0) {
                    for (pos in out.outPos + 2 until glyphMemory.size) {
                        glyphMemory[pos] = null
                    }
                }
            }
            if ((lastActiveState.isInput && detectedState.isOutput) ||
                (lastActiveState.isOutput && detectedState.isOutput &&
                    lastActiveState.getTotal() != detectedState.getTotal())) {
                Arrays.fill(glyphMemory, null)
            }
        }
        if (detectedState.isOutput) {
            val out = detectedState as IngressState.Output
            if (out.outPos in 0 until out.outTotal) {
                val glyph = glyphDetector.detect(bitmap)
                debugBitset = glyphDetector.lastBitset
                debugNodes  = Integer.bitCount(glyphDetector.lastBitset)
                if (glyph != null) {
                    val memoryIndex = out.outPos + 1
                    if (memoryIndex in 1 until glyphMemory.size) {
                        if (glyphMemory[memoryIndex] != glyph) {
                            Log.d(TAG, "Glyph[$memoryIndex] = ${glyph.name} " +
                                "(outPos=${out.outPos}/${out.outTotal}, bits=${debugBitset.toString(2)})")
                            onGlyphLearned?.invoke(
                                memoryIndex,
                                glyph.name,
                                "outPos=${out.outPos}/${out.outTotal} bits=${debugBitset.toString(2)}"
                            )
                        }
                        glyphMemory[memoryIndex] = glyph
                    }
                }
            } else {
                debugBitset = 0
                debugNodes  = 0
            }
        } else {
            debugBitset = 0
            debugNodes  = 0
        }
        if (detectedState.isActive) {
            lastActiveState = detectedState
        }
    }
    fun getOutputGlyph(): GlyphData.Glyph? {
        if (!state.isInput) return null
        val pos = (state as IngressState.Input).inPos
        if (pos < 0 || pos >= state.getTotal()) return null
        return glyphMemory[pos + 1]
    }

    fun getGlyphSequence(): List<GlyphData.Glyph?> {
        val s = state
        if (!s.isActive) return emptyList()
        return (1..s.getTotal()).map { glyphMemory[it] }
    }
    fun forgetState() {
        state = IngressState.Inactive
        debugBitset = 0
        debugNodes  = 0
        glyphDetector.resetState()
    }
    fun reset() {
        state = IngressState.Inactive
        lastActiveState = IngressState.Inactive
        Arrays.fill(glyphMemory, null)
        glyphDetector.resetState()
        debugBitset = 0
        debugNodes  = 0
    }
}
