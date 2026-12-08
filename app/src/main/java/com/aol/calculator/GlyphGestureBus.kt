package com.aol.calculator

import com.aol.calculator.config.EdgeFixpointOverride
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

data class GlyphGestureCommand(
    val points: List<GlyphPoint>,
    val allNodePoints: List<GlyphPoint> = emptyList(),
    val activeNodeIndices: IntArray = intArrayOf(),
    val nodeRadiusPx: Float = 0f,
    val edgeFixpoints: List<EdgeFixpointOverride> = emptyList(),
    val durationMs: Long,
    val preDelayMs: Long = 0L,
    val label: String = "glyph",
    val sequenceIndex: Int = 0,
    val sequenceTotal: Int = 1
)
object GlyphGestureBus {
    private val _commands = MutableSharedFlow<GlyphGestureCommand>(extraBufferCapacity = 32)
    val commands = _commands.asSharedFlow()
    fun submit(command: GlyphGestureCommand): Boolean = _commands.tryEmit(command)
}
