package com.aol.calculator

import android.content.Context
import android.util.Log

object BrainCheckCoordinator {
    private const val TAG = "GlyphOverlay"
    fun decideDisplaySkip(context: Context, sequence: List<GlyphData.Glyph?>, total: Int): Boolean =
        decide(context, BrainCheckStore.Channel.OVERLAY_DISPLAY, sequence, total)
    fun decideA11ySkip(context: Context, sequence: List<GlyphData.Glyph?>, total: Int): Boolean =
        decide(context, BrainCheckStore.Channel.A11Y_DRAW, sequence, total)
    private fun decide(
        context: Context,
        channel: BrainCheckStore.Channel,
        sequence: List<GlyphData.Glyph?>,
        total: Int,
    ): Boolean {
        if (!GlyphSettings.isBrainCheckEnabled(context)) return false
        val symbolCount = total.coerceIn(1, 5)
        val meaningful = isMeaningfulSequence(sequence, total)
        val distractionLevel = GlyphSettings.getBrainCheckDistractionLevel(context)
        val casesSinceLastSkip = BrainCheckStore.current(context, channel)

        val result = SkipDecisionEngine.decide(
            casesSinceLastSkip = casesSinceLastSkip,
            symbolCount = symbolCount,
            meaningful = meaningful,
            distractionLevel = distractionLevel,
        )
        BrainCheckStore.update(context, channel, SkipDecisionEngine.nextCasesSinceLastSkip(result))
        Log.d(
            TAG,
            "BrainCheck[$channel] cases=${result.casesSinceLastSkip} symbols=$symbolCount " +
                "meaningful=$meaningful distraction=$distractionLevel " +
                "chance=${"%.2f".format(result.skipChancePercent)}% roll=${"%.3f".format(result.randomRoll)} " +
                "skip=${result.shouldSkip}"
        )

        return result.shouldSkip
    }
    private fun isMeaningfulSequence(sequence: List<GlyphData.Glyph?>, total: Int): Boolean {
        if (total < 2) return false
        val partial = sequence.map { it?.name }
        val completed = SequenceDB.complete(partial, total)
        return completed.all { it != null }
    }
}
