package com.aol.calculator

object GlyphA11yDebugState {
    @Volatile
    private var snapshot: Snapshot? = null

    data class Snapshot(
        val label: String,
        val sequenceIndex: Int,
        val sequenceTotal: Int,
        val sourcePoints: List<GlyphPoint>,
        val adjustedPoints: List<GlyphPoint>,
        val routedPoints: List<GlyphPoint>,
        val allNodePoints: List<GlyphPoint>,
        val activeNodeIndices: Set<Int>,
        val inactiveNodeIndices: Set<Int>,
        val avoidRadiusPx: Float,
        val effectiveRadiusPx: Float,
        val leadStart: GlyphPoint,
        val rerouteApplied: Boolean,
        val reroutePasses: Int,
        val blockingHits: List<BlockingHit>,
        val segmentProbes: List<SegmentProbe>,
        val centerNodeIndex: Int,
        val centerIsInactive: Boolean,
    )

    data class BlockingHit(
        val segmentStart: GlyphPoint,
        val segmentEnd: GlyphPoint,
        val obstacleIndex: Int,
        val obstaclePoint: GlyphPoint,
        val distancePx: Float,
        val insertedWaypoint: GlyphPoint,
        val passIndex: Int,
    )

    data class SegmentProbe(
        val segmentStart: GlyphPoint,
        val segmentEnd: GlyphPoint,
        val closestObstacleIndex: Int?,
        val closestObstaclePoint: GlyphPoint?,
        val closestPointOnSegment: GlyphPoint?,
        val distancePx: Float?,
        val blocked: Boolean,
    )

    fun update(value: Snapshot) {
        snapshot = value
    }

    fun get(): Snapshot? = snapshot

    fun clear() {
        snapshot = null
    }
}
