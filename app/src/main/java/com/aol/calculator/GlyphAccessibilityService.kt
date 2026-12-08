package com.aol.calculator

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

class GlyphAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "GlyphA11yService"
        private const val AVOIDANCE_PADDING_PX = 12f
        private const val MIN_EFFECTIVE_AVOID_RADIUS_PX = 110f
        private const val DETOUR_CLEARANCE_EXTRA_PX = 18f
        private const val DETOUR_ALONG_MIN_PX = 24f
        private const val MAX_REROUTE_PASSES = 8
        private const val SCREEN_PATH_STEP_PX = 4f
        private const val GRID_STEP_PX = 14f
        private const val TARGET_APPROACH_PX = 22f
        private const val EDGE_OVERRIDE_LERP_T = 0.5f

        private const val NODE_WEAVE_AMPLITUDE_RADIUS_FRACTION = 0.6f
        private const val NODE_WEAVE_LEGS = 4
        private const val NODE_WEAVE_MIN_AMPLITUDE_PX = 3f
        private const val NODE_WEAVE_MIN_SAMPLES_PER_NODE = 2f

        private const val FIRST_GLYPH_MIN_PRE_DELAY_MS = 320L
        private const val FLASH_FIRST_GLYPH_MIN_LEAD_IN_PX = 36f
        private const val BALANCED_FIRST_GLYPH_MIN_LEAD_IN_PX = 28f

        private const val MOTION_EVENT_INTERVAL_MS = 16f

        private const val MAX_SAMPLE_STEP_NODE_RADIUS_FRACTION = 1.5f
        private const val MAX_SAMPLE_STEP_NODE_SPACING_FRACTION = 0.30f
        private const val FALLBACK_MAX_SAMPLE_STEP_PX = 56f
        private const val MIN_MAX_SAMPLE_STEP_PX = 8f

        private const val LEAD_IN_STROKE_DURATION_MS = 70L
        private const val FIRST_NODE_DWELL_MS = 110L
        private const val LAST_NODE_DWELL_MS = 110L
        private const val NODE_DWELL_PATH_OFFSET_PX = 3f
        private const val MIN_BODY_STROKE_DURATION_MS = 60L

        private const val FALLBACK_MIN_SAMPLES_PER_NODE = 3f
        private const val FALLBACK_MAX_OVERSHOOT_REPEATS = 12

        private const val MAX_CHAIN_FAILURES = 2

        private const val GESTURE_PATH_MIN_COORDINATE_PX = 0f

        private const val FIRST_GLYPH_GATE_CHECK_INTERVAL_MS = 40L
        private const val FIRST_GLYPH_GATE_STABLE_WINDOW_MS = 260L
        private const val FIRST_GLYPH_GATE_MAX_WAIT_MS = 2200L

        private const val FIRST_GLYPH_GATE_MIN_WAIT_MS = 1300L
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingCommands = ArrayDeque<GlyphGestureCommand>()
    private var gestureInFlight = false
    private var chainFailures = 0

    @Volatile
    private var lastUiTransitionMs: Long = 0L

    @Volatile
    private var lastRelevantPackageName: String? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.d(TAG, "Accessibility service connected")
        CrashLogger.event(this, "GlyphAccessibilityService connected")

        serviceScope.launch {
            GlyphGestureBus.commands.collect { command ->
                pendingCommands.addLast(command)
                Log.d(
                    TAG,
                    "Enqueued glyph ${command.sequenceIndex + 1}/${command.sequenceTotal} '${command.label}', queueSize=${pendingCommands.size}"
                )
                CrashLogger.event(this@GlyphAccessibilityService, "Enqueued glyph ${command.sequenceIndex + 1}/${command.sequenceTotal}: ${command.label}")
                if (!gestureInFlight) {
                    dispatchNextGlyph()
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        if (!PlatformCapabilities.supportsAccessibilityReadinessSignals()) return

        val pkg = event.packageName?.toString()

        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> IngressPresence.noteForeground(pkg)
        }

        if (pkg != null && !isRelevantPackage(pkg)) {
            Log.d(TAG, "A11y event ignored (foreign package): type=${event.eventType}, package=$pkg")
            return
        }

        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED,
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                lastUiTransitionMs = SystemClock.uptimeMillis()
                lastRelevantPackageName = pkg
                Log.d(
                    TAG,
                    "A11y readiness signal: type=${event.eventType}, package=${lastRelevantPackageName ?: "unknown"}"
                )
            }
        }
    }

    private fun isRelevantPackage(pkg: String): Boolean =
        IngressPresence.isKnown(pkg) || pkg == packageName

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        CrashLogger.event(this, "GlyphAccessibilityService destroyed")
        mainHandler.removeCallbacksAndMessages(null)
        pendingCommands.clear()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun dispatchNextGlyph() {
        if (gestureInFlight || pendingCommands.isEmpty()) {
            if (pendingCommands.isEmpty()) {
                Log.d(TAG, "Glyph queue is empty")
            }
            return
        }

        val command = pendingCommands.removeFirst()
        gestureInFlight = true

        val preDelay = safePreDelayMs(command)
        Log.d(
            TAG,
            "Queueing glyph ${command.sequenceIndex + 1}/${command.sequenceTotal} '${command.label}' with pre-delay=${preDelay}ms (raw=${command.preDelayMs}ms) and requested body duration=${command.durationMs}ms"
        )
        CrashLogger.event(this, "Dispatch glyph ${command.sequenceIndex + 1}/${command.sequenceTotal}: ${command.label}; requested duration=${command.durationMs}ms")

        if (command.sequenceIndex == 0) {
            mainHandler.postDelayed({
                waitForFirstGlyphReadiness(command)
            }, preDelay)
        } else {
            mainHandler.postDelayed({
                dispatchGlyphGesture(command)
            }, preDelay)
        }
    }

    private fun waitForFirstGlyphReadiness(command: GlyphGestureCommand) {
        val gateStartMs = SystemClock.uptimeMillis()

        fun check() {
            val now = SystemClock.uptimeMillis()
            val waitedMs = now - gateStartMs
            val quietForMs = now - lastUiTransitionMs

            val rootAvailable = try {
                rootInActiveWindow != null
            } catch (_: Throwable) {
                false
            }

            val stableEnough =
                waitedMs >= FIRST_GLYPH_GATE_MIN_WAIT_MS &&
                        quietForMs >= FIRST_GLYPH_GATE_STABLE_WINDOW_MS

            val timeoutReached = waitedMs >= FIRST_GLYPH_GATE_MAX_WAIT_MS

            if (stableEnough || timeoutReached) {
                Log.d(
                    TAG,
                    "First glyph readiness gate released for '${command.label}': " +
                            "stable=$stableEnough timeout=$timeoutReached waited=${waitedMs}ms " +
                            "quietFor=${quietForMs}ms root=$rootAvailable package=${lastRelevantPackageName ?: "unknown"}"
                )
                CrashLogger.event(
                    this@GlyphAccessibilityService,
                    "First glyph gate released after ${waitedMs}ms " +
                            "(quietFor=${quietForMs}ms, ${if (timeoutReached) "timeout" else "stable"})"
                )
                dispatchGlyphGesture(command)
            } else {
                Log.d(
                    TAG,
                    "First glyph readiness gate waiting for '${command.label}': " +
                            "waited=${waitedMs}ms quietFor=${quietForMs}ms root=$rootAvailable"
                )
                mainHandler.postDelayed({ check() }, FIRST_GLYPH_GATE_CHECK_INTERVAL_MS)
            }
        }

        check()
    }

    private fun dispatchGlyphGesture(command: GlyphGestureCommand) {
        if (!PlatformCapabilities.supportsAccessibilityGestureDispatch()) {
            Log.w(TAG, "dispatchGesture requires API 24+")
            finishCurrentAndContinue()
            return
        }

        val sourcePoints = command.points
            .filter { it.x >= 0f && it.y >= 0f }
            .map { it.toScreenSpace() }
        if (sourcePoints.size < 2) {
            Log.w(TAG, "Not enough points for gesture '${command.label}': ${sourcePoints.size}")
            finishCurrentAndContinue()
            return
        }

        val builtPath = buildPath(command, sourcePoints)
        val bodyDurationMs = bodyStrokeDurationMs(command, builtPath)
        val loggedPoints = builtPath.dispatchPoints.joinToString { "(${it.x.toInt()},${it.y.toInt()})" }
        Log.d(
            TAG,
            "Dispatching glyph ${command.sequenceIndex + 1}/${command.sequenceTotal} '${command.label}' with ${builtPath.dispatchPoints.size} routed points, " +
                    "bodyDuration=${bodyDurationMs}ms (raw=${command.durationMs}ms), bodyLength=${builtPath.bodyLengthPx.toInt()}px, " +
                    "sampleStep=${sampleStepPx(builtPath.bodyLengthPx, bodyDurationMs).toInt()}px " +
                    "(limit=${builtPath.sampleStepLimitPx.toInt()}px from nodeRadius=${command.nodeRadiusPx.toInt()}px, " +
                    "spacingBound=${nodeSpacingSampleStepPx(command).toInt()}px), " +
                    "nodeDwell=${builtPath.useNodeDwell}, points=$loggedPoints"
        )

        val plan = buildStrokePlan(builtPath, bodyDurationMs)
        if (plan.isEmpty()) {
            Log.w(TAG, "Empty stroke plan for '${command.label}'")
            finishCurrentAndContinue()
            return
        }
        dispatchStrokeChain(command, plan, 0, null)
    }

    private fun buildStrokePlan(built: BuiltGesturePath, bodyDurationMs: Long): List<PlannedStroke> {
        if (!built.useNodeDwell) {
            return listOf(
                PlannedStroke(
                    path = built.dispatchPoints.toPath(),
                    durationMs = LEAD_IN_STROKE_DURATION_MS + bodyDurationMs,
                    willContinue = false,
                    label = "single",
                )
            )
        }
        return listOf(
            PlannedStroke(built.leadInPoints.toPath(), LEAD_IN_STROKE_DURATION_MS, true, "lead-in"),
            PlannedStroke(built.firstNodeDwellPath(), FIRST_NODE_DWELL_MS, true, "first-node dwell"),
            PlannedStroke(built.bodyPoints.toPath(), bodyDurationMs, true, "body"),
            PlannedStroke(built.lastNodeDwellPath(), LAST_NODE_DWELL_MS, false, "last-node dwell"),
        )
    }
    private fun dispatchStrokeChain(
        command: GlyphGestureCommand,
        plan: List<PlannedStroke>,
        index: Int,
        previous: GestureDescription.StrokeDescription?,
    ) {
        if (index >= plan.size) {
            chainFailures = 0
            Log.d(TAG, "Gesture completed for '${command.label}'")
            finishCurrentAndContinue()
            return
        }
        val planned = plan[index]
        val stroke = try {
            if (previous == null) {
                GestureDescription.StrokeDescription(planned.path, 0L, planned.durationMs, planned.willContinue)
            } else {

                previous.continueStroke(planned.path, 0L, planned.durationMs, planned.willContinue)
            }
        } catch (t: Throwable) {
            abortStrokeChain(command, plan, index, "invalid stroke: ${t.message}")
            return
        }
        val gesture = try {
            GestureDescription.Builder().addStroke(stroke).build()
        } catch (t: Throwable) {
            abortStrokeChain(command, plan, index, "invalid gesture: ${t.message}")
            return
        }

        val ok = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    dispatchStrokeChain(command, plan, index + 1, stroke)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    abortStrokeChain(command, plan, index, "stroke cancelled")
                }
            },
            null
        )

        if (!ok) {
            abortStrokeChain(command, plan, index, "dispatchGesture returned false")
        }
    }
    private fun abortStrokeChain(
        command: GlyphGestureCommand,
        plan: List<PlannedStroke>,
        index: Int,
        reason: String,
    ) {
        val strokeLabel = plan.getOrNull(index)?.label ?: "unknown"
        if (plan.size > 1) {
            chainFailures += 1
            if (chainFailures >= MAX_CHAIN_FAILURES) {
                Log.w(TAG, "Disabling chained node dwell after $chainFailures failures; using single strokes")
                CrashLogger.event(this, "Chained node dwell disabled after $chainFailures failures")
            }
        }
        Log.w(TAG, "Stroke chain aborted for '${command.label}' at stroke $index ($strokeLabel): $reason")
        CrashLogger.event(this, "Stroke chain aborted: ${command.label}; stroke=$strokeLabel; reason=$reason")
        finishCurrentAndContinue()
    }
    private fun finishCurrentAndContinue() {
        gestureInFlight = false
        dispatchNextGlyph()
    }
    private fun List<GlyphPoint>.toPath(): Path = Path().apply {
        moveTo(first().x, first().y)
        for (i in 1 until size) {
            lineTo(this@toPath[i].x, this@toPath[i].y)
        }
    }
    private fun GlyphPoint.toScreenSpace(): GlyphPoint = GlyphPoint(x, y)
    private data class PlannedStroke(
        val path: Path,
        val durationMs: Long,
        val willContinue: Boolean,
        val label: String,
    )
    private inner class BuiltGesturePath(
        val leadInPoints: List<GlyphPoint>,
        val bodyPoints: List<GlyphPoint>,
        val useNodeDwell: Boolean,
        val sampleStepLimitPx: Float,
    ) {
        val dispatchPoints: List<GlyphPoint> = leadInPoints + bodyPoints.drop(1)
        val bodyLengthPx: Float = bodyPoints.pathLengthPx()

        private val firstNode: GlyphPoint get() = bodyPoints.first()
        private val lastNode: GlyphPoint get() = bodyPoints.last()
        private fun dwellPath(node: GlyphPoint, toward: GlyphPoint): Path {
            val off = computeInDirectionAnchorPoint(node, toward, NODE_DWELL_PATH_OFFSET_PX)
            return listOf(node, off, node).toPath()
        }
        fun firstNodeDwellPath(): Path =
            dwellPath(firstNode, bodyPoints.getOrNull(1) ?: leadInPoints.first())
        fun lastNodeDwellPath(): Path =
            dwellPath(lastNode, bodyPoints.getOrNull(bodyPoints.lastIndex - 1) ?: firstNode)
    }
    private fun shouldUseNodeDwellStrokes(): Boolean =
        PlatformCapabilities.supportsContinuedGestureStrokes() && chainFailures < MAX_CHAIN_FAILURES
    private fun buildPath(command: GlyphGestureCommand, points: List<GlyphPoint>): BuiltGesturePath {
        val disableJitter = GlyphSettings.shouldDisableJitterForGlyph(command.label)
        val jitterPx = if (disableJitter) 0f else GlyphSettings.getGestureJitterPx(this).toFloat()
        val useNodeDwell = shouldUseNodeDwellStrokes()
        val leadInPx = safeLeadInPx(command)
        val avoidRadiusPx = GlyphSettings.getGestureAvoidRadiusPx(this).toFloat()
        val activeNodeSet = command.activeNodeIndices.toSet()
        val screenAllNodePoints = command.allNodePoints.map { it.toScreenSpace() }
        val inactiveNodeSet = screenAllNodePoints.indices.filter { it !in activeNodeSet }.toSet()
        val adjusted = points.mapIndexed { index, point ->
            if (index == 0 || disableJitter) point else point.withJitter(jitterPx)
        }
        val hardTemplateRoute = buildGlyphHardTemplateRoute(command.label, screenAllNodePoints)
        val routingResult = when {
            hardTemplateRoute != null -> {
                Log.d(TAG, "Using glyph-specific hard template for '${command.label}': ${hardTemplateRoute.debugString()}")
                RoutingResult(
                    points = hardTemplateRoute,
                    rerouteApplied = true,
                    reroutePasses = 0,
                    safeRadius = max(avoidRadiusPx, MIN_EFFECTIVE_AVOID_RADIUS_PX) + AVOIDANCE_PADDING_PX,
                    blockingHits = emptyList(),
                    segmentProbes = emptyList(),
                )
            }
            avoidRadiusPx > 0f && screenAllNodePoints.isNotEmpty() -> {
                routeAroundInactiveNodes(
                    adjusted = adjusted,
                    allNodePoints = screenAllNodePoints,
                    activeNodeIndices = activeNodeSet,
                    orderedActiveNodeIndices = command.activeNodeIndices.toList(),
                    avoidRadiusPx = avoidRadiusPx
                )
            }
            else -> {
                RoutingResult(
                    points = adjusted,
                    rerouteApplied = false,
                    reroutePasses = 0,
                    safeRadius = avoidRadiusPx + AVOIDANCE_PADDING_PX,
                    blockingHits = emptyList(),
                    segmentProbes = emptyList(),
                )
            }
        }
        if (inactiveNodeSet.isEmpty()) {
            Log.d(TAG, "Glyph '${command.label}' uses all nodes; no inactive-node avoidance applies")
        }
        val nodesCovered = nodesCarryOwnPathLength(command, adjusted)
        val anchored = applyTargetAnchors(
            points = routingResult.points,
            anchors = adjusted,
            nodeRadiusPx = if (nodesCovered) command.nodeRadiusPx else 0f
        )
        val routed = densifyPath(anchored, SCREEN_PATH_STEP_PX)
        val sampleStepLimit = sampleStepLimitPx(command, nodesCovered)
        val first = routed.first()
        val second = routed.getOrNull(1) ?: first
        val leadStart = computeLeadStart(first, second, leadInPx)
        Log.d(
            TAG,
            "Glyph '${command.label}' debug: active=${activeNodeSet.toSortedSet()} inactive=${inactiveNodeSet.toSortedSet()} avoidRadius=${avoidRadiusPx.toInt()} effective=${routingResult.safeRadius.toInt()} rerouteApplied=${routingResult.rerouteApplied} reroutePasses=${routingResult.reroutePasses}"
        )
        Log.d(TAG, "Glyph '${command.label}' sourcePoints=${points.debugString()}")
        Log.d(TAG, "Glyph '${command.label}' adjustedPoints=${adjusted.debugString()}")
        Log.d(TAG, "Glyph '${command.label}' routedPoints=${routed.debugString()}")
        if (disableJitter) {
            Log.d(TAG, "Jitter disabled for glyph '${command.label}'")
        }
        routingResult.segmentProbes.forEachIndexed { idx, probe ->
            Log.d(
                TAG,
                "Probe[$idx] start=${probe.segmentStart.debugString()} end=${probe.segmentEnd.debugString()} closest=${probe.closestObstacleIndex} dist=${probe.distancePx?.toInt()} blocked=${probe.blocked}"
            )
        }
        routingResult.blockingHits.forEachIndexed { idx, hit ->
            Log.d(
                TAG,
                "Hit[$idx] pass=${hit.passIndex} obstacle=${hit.obstacleIndex} dist=${hit.distancePx.toInt()} start=${hit.segmentStart.debugString()} end=${hit.segmentEnd.debugString()} waypoint=${hit.insertedWaypoint.debugString()}"
            )
        }
        GlyphA11yDebugState.update(
            GlyphA11yDebugState.Snapshot(
                label = command.label,
                sequenceIndex = command.sequenceIndex,
                sequenceTotal = command.sequenceTotal,
                sourcePoints = points,
                adjustedPoints = adjusted,
                routedPoints = routed,
                allNodePoints = screenAllNodePoints,
                activeNodeIndices = activeNodeSet,
                inactiveNodeIndices = inactiveNodeSet,
                avoidRadiusPx = avoidRadiusPx,
                effectiveRadiusPx = routingResult.safeRadius,
                leadStart = leadStart,
                rerouteApplied = routingResult.rerouteApplied,
                reroutePasses = routingResult.reroutePasses,
                blockingHits = routingResult.blockingHits,
                segmentProbes = routingResult.segmentProbes,
                centerNodeIndex = screenAllNodePoints.centerNodeIndex(),
                centerIsInactive = screenAllNodePoints.centerNodeIndex().let { it >= 0 && it in inactiveNodeSet },
            )
        )
        val leadInPoints = sanitizeGesturePathPoints(listOf(leadStart, first))
        val bodyPoints = sanitizeGesturePathPoints(
            if (useNodeDwell) routed else buildOvershootFallbackBody(routed, command)
        )
        if (!useNodeDwell) {
            Log.d(TAG, "Node dwell unavailable for '${command.label}'; using overshoot fallback with ${bodyPoints.size} points")
        }
        Log.d(
            TAG,
            "Glyph '${command.label}' nodesCovered=$nodesCovered (interiorNodes=${(adjusted.size - 2).coerceAtLeast(0)}, " +
                    "amplitude=${(command.nodeRadiusPx * NODE_WEAVE_AMPLITUDE_RADIUS_FRACTION).toInt()}px), " +
                    "sampleStepLimit=${sampleStepLimit.toInt()}px (base=${maxSampleStepPx(command).toInt()}px)"
        )

        return BuiltGesturePath(leadInPoints, bodyPoints, useNodeDwell, sampleStepLimit)
    }
    private fun buildOvershootFallbackBody(
        routed: List<GlyphPoint>,
        command: GlyphGestureCommand,
    ): List<GlyphPoint> {
        val second = routed.getOrNull(1) ?: return routed
        val beforeLast = routed.getOrNull(routed.lastIndex - 1) ?: return routed
        val first = routed.first()
        val last = routed.last()
        val offsetPx = maxSampleStepPx(command) * 0.45f
        val stepPx = sampleStepPx(routed.pathLengthPx(), command.durationMs)
        val repeats = ceil(FALLBACK_MIN_SAMPLES_PER_NODE * stepPx / (2f * offsetPx))
            .toInt()
            .coerceIn(1, FALLBACK_MAX_OVERSHOOT_REPEATS)
        return buildList {
            add(first)
            repeat(repeats) {
                add(computeInDirectionAnchorPoint(first, second, offsetPx))
                add(first)
            }
            for (i in 1 until routed.size) {
                add(routed[i])
            }
            repeat(repeats) {
                add(computeInDirectionAnchorPoint(last, beforeLast, -offsetPx))
                add(last)
            }
        }
    }
    private fun safePreDelayMs(command: GlyphGestureCommand): Long {
        val raw = command.preDelayMs.coerceAtLeast(0L)
        return if (command.sequenceIndex == 0) {
            raw.coerceAtLeast(FIRST_GLYPH_MIN_PRE_DELAY_MS)
        } else {
            raw
        }
    }
    private fun safeLeadInPx(command: GlyphGestureCommand): Float {
        val configured = GlyphSettings.getGestureLeadInPx(this).toFloat().coerceAtLeast(0f)
        if (command.sequenceIndex != 0) return configured
        val minimum = when (GlyphSettings.getA11ySpeedProfile(this)) {
            GlyphSettings.A11Y_PROFILE_FLASH -> FLASH_FIRST_GLYPH_MIN_LEAD_IN_PX
            else -> BALANCED_FIRST_GLYPH_MIN_LEAD_IN_PX
        }
        return configured.coerceAtLeast(minimum)
    }
    private fun bodyStrokeDurationMs(command: GlyphGestureCommand, built: BuiltGesturePath): Long {
        val requested = command.durationMs.coerceAtLeast(MIN_BODY_STROKE_DURATION_MS)
        val minimum = ceil(built.bodyLengthPx / built.sampleStepLimitPx * MOTION_EVENT_INTERVAL_MS)
            .toLong()
            .coerceAtLeast(MIN_BODY_STROKE_DURATION_MS)
        if (minimum > requested) {
            Log.d(
                TAG,
                "Body duration raised for '${command.label}': ${requested}ms → ${minimum}ms " +
                        "(bodyLength=${built.bodyLengthPx.toInt()}px would exceed ${built.sampleStepLimitPx.toInt()}px per touch sample)"
            )
        }
        return max(requested, minimum)
    }

    private fun sampleStepPx(pathLengthPx: Float, durationMs: Long): Float =
        if (durationMs <= 0L) pathLengthPx else pathLengthPx / durationMs * MOTION_EVENT_INTERVAL_MS

    private fun maxSampleStepPx(command: GlyphGestureCommand): Float {
        val spacingBound = nodeSpacingSampleStepPx(command)
        val radius = command.nodeRadiusPx
        if (radius <= 0f) return spacingBound
        return min(radius * MAX_SAMPLE_STEP_NODE_RADIUS_FRACTION, spacingBound)
            .coerceAtLeast(MIN_MAX_SAMPLE_STEP_PX)
    }
    private fun nodeSpacingSampleStepPx(command: GlyphGestureCommand): Float {
        val nodes = command.allNodePoints
        if (nodes.size < 2) return FALLBACK_MAX_SAMPLE_STEP_PX
        var minSpacing = Float.MAX_VALUE
        for (i in nodes.indices) {
            for (j in i + 1 until nodes.size) {
                minSpacing = min(minSpacing, nodes[i].distanceTo(nodes[j]))
            }
        }
        if (minSpacing == Float.MAX_VALUE || minSpacing <= 0f) return FALLBACK_MAX_SAMPLE_STEP_PX
        return (minSpacing * MAX_SAMPLE_STEP_NODE_SPACING_FRACTION).coerceAtLeast(MIN_MAX_SAMPLE_STEP_PX)
    }
    private fun buildGlyphHardTemplateRoute(label: String, allNodePoints: List<GlyphPoint>): List<GlyphPoint>? {
        if (allNodePoints.size <= 10) return null
        fun node(index: Int): GlyphPoint? = allNodePoints.getOrNull(index)
        fun midpoint(first: Int, second: Int): GlyphPoint? {
            val a = node(first) ?: return null
            val b = node(second) ?: return null
            return lerpPoint(a, b, 0.5f)
        }
        val fp2 = midpoint(5, 4) ?: return null
        val fp3 = midpoint(5, 6) ?: return null
        return when (normalizeGlyphLabel(label)) {
            "begin" -> listOfNotNull(
                node(4),
                midpoint(4, 5),
                node(3),
                node(6),
                node(8),
            )
            "unbound", "unbounded" -> listOfNotNull(
                node(5),
                node(7),
                fp2,
                node(2),
                node(3),
                fp3,
                node(8),
                node(9),
                node(4),
                node(0),
                node(1),
                node(6),
                node(10),
            )
            "imperfect" -> listOfNotNull(
                node(5),
                node(2),
                node(3),
                node(7),
                fp3,
                node(3),
            )
            else -> null
        }
    }

    private fun normalizeGlyphLabel(label: String): String = label
        .trim()
        .lowercase()
        .replace(" ", "")
        .replace("_", "")
        .replace("-", "")
    private fun densifyPath(points: List<GlyphPoint>, stepPx: Float): List<GlyphPoint> {
        if (points.size < 2 || stepPx <= 1f) return points
        val out = mutableListOf(points.first())
        for (i in 1 until points.size) {
            val start = points[i - 1]
            val end = points[i]
            val distance = start.distanceTo(end)
            if (distance <= stepPx) {
                out += end
                continue
            }
            val steps = ceil(distance / stepPx).toInt()
            for (step in 1..steps) {
                val t = step.toFloat() / steps.toFloat()
                out += GlyphPoint(
                    x = start.x + (end.x - start.x) * t,
                    y = start.y + (end.y - start.y) * t,
                )
            }
        }
        return out
    }
    private data class ObstacleNode(val index: Int, val point: GlyphPoint)
    private data class BlockingObstacle(
        val obstacle: ObstacleNode,
        val distancePx: Float,
        val closestPointOnSegment: GlyphPoint,
    )
    private data class RoutingResult(
        val points: List<GlyphPoint>,
        val rerouteApplied: Boolean,
        val reroutePasses: Int,
        val safeRadius: Float,
        val blockingHits: List<GlyphA11yDebugState.BlockingHit>,
        val segmentProbes: List<GlyphA11yDebugState.SegmentProbe>,
    )
    private data class SegmentRoutingResult(
        val points: List<GlyphPoint>,
        val passes: Int,
        val blockingHits: List<GlyphA11yDebugState.BlockingHit>,
    )
    private data class DetourCandidate(
        val entry: GlyphPoint,
        val exit: GlyphPoint,
        val side: Float,
        val minClearance: Float,
        val totalLength: Float,
    )
    private fun routeAroundInactiveNodes(
        adjusted: List<GlyphPoint>,
        allNodePoints: List<GlyphPoint>,
        activeNodeIndices: Set<Int>,
        orderedActiveNodeIndices: List<Int>,
        avoidRadiusPx: Float,
    ): RoutingResult {
        val obstacles = allNodePoints.mapIndexedNotNull { index, point ->
            if (index in activeNodeIndices) null else ObstacleNode(index, point)
        }
        val safeRadius = max(avoidRadiusPx, MIN_EFFECTIVE_AVOID_RADIUS_PX) + AVOIDANCE_PADDING_PX
        if (obstacles.isEmpty()) {
            return RoutingResult(
                points = adjusted,
                rerouteApplied = false,
                reroutePasses = 0,
                safeRadius = safeRadius,
                blockingHits = emptyList(),
                segmentProbes = emptyList(),
            )
        }
        val segmentProbes = buildSegmentProbes(adjusted, obstacles, safeRadius)
        val hasBlockedProbe = segmentProbes.any { it.blocked }
        val blockingHits = mutableListOf<GlyphA11yDebugState.BlockingHit>()
        val routed = mutableListOf(adjusted.first())
        var totalPasses = 0
        var edgeOverrideApplied = false
        val hasOrderedNodePath = orderedActiveNodeIndices.size == adjusted.size
        for (i in 1 until adjusted.size) {
            val fromNode = if (hasOrderedNodePath) orderedActiveNodeIndices[i - 1] else null
            val toNode = if (hasOrderedNodePath) orderedActiveNodeIndices[i] else null
            val overrideWaypoints = if (fromNode != null && toNode != null) {
                edgeOverrideWaypoints(fromNode, toNode, allNodePoints)
            } else {
                emptyList()
            }
            if (overrideWaypoints.isNotEmpty()) {
                edgeOverrideApplied = true
                totalPasses += 1
                Log.d(TAG, "Using fixed edge override ${fromNode}->${toNode}: ${overrideWaypoints.debugString()}")
                routed += overrideWaypoints
                routed += adjusted[i]
            } else {
                val segmentResult = routeSegmentSingleStroke(routed.last(), adjusted[i], obstacles, safeRadius)
                totalPasses += segmentResult.passes
                blockingHits += segmentResult.blockingHits
                routed += segmentResult.points
            }
        }
        val preservedKeys = adjusted.map { pointKey(it) }.toMutableSet()
        routed.forEach { preservedKeys += pointKey(it) }
        val simplified = simplifyPath(routed, 10f, preservedKeys)
        return RoutingResult(
            points = simplified,
            rerouteApplied = edgeOverrideApplied || hasBlockedProbe || blockingHits.isNotEmpty(),
            reroutePasses = totalPasses,
            safeRadius = safeRadius,
            blockingHits = blockingHits,
            segmentProbes = segmentProbes,
        )
    }
    private fun edgeOverrideWaypoints(
        fromNode: Int,
        toNode: Int,
        allNodePoints: List<GlyphPoint>,
    ): List<GlyphPoint> {
        fun hasNodes(vararg indices: Int): Boolean = indices.all { it in allNodePoints.indices }
        fun midBetween(from: Int, to: Int): GlyphPoint {
            val a = allNodePoints[from]
            val b = allNodePoints[to]
            return lerpPoint(a, b, EDGE_OVERRIDE_LERP_T)
        }
        return when {
            (fromNode == 2 && toNode == 7) || (fromNode == 7 && toNode == 2) -> {
                if (hasNodes(5, 4)) listOf(midBetween(5, 4)) else emptyList()
            }
            (fromNode == 3 && toNode == 8) || (fromNode == 8 && toNode == 3) -> {
                if (hasNodes(5, 6)) listOf(midBetween(5, 6)) else emptyList()
            }
            else -> emptyList()
        }
    }
    private fun lerpPoint(a: GlyphPoint, b: GlyphPoint, t: Float): GlyphPoint = GlyphPoint(
        x = a.x + (b.x - a.x) * t,
        y = a.y + (b.y - a.y) * t,
    )
    private fun buildSegmentProbes(
        points: List<GlyphPoint>,
        obstacles: List<ObstacleNode>,
        radius: Float,
    ): List<GlyphA11yDebugState.SegmentProbe> {
        if (points.size < 2) return emptyList()
        return buildList {
            for (i in 0 until points.size - 1) {
                val start = points[i]
                val end = points[i + 1]
                val nearest = findClosestObstacle(start, end, obstacles)
                add(
                    GlyphA11yDebugState.SegmentProbe(
                        segmentStart = start,
                        segmentEnd = end,
                        closestObstacleIndex = nearest?.obstacle?.index,
                        closestObstaclePoint = nearest?.obstacle?.point,
                        closestPointOnSegment = nearest?.closestPointOnSegment,
                        distancePx = nearest?.distancePx,
                        blocked = nearest?.distancePx?.let { it < radius } == true,
                    )
                )
            }
        }
    }
    private fun routeSegmentSingleStroke(
        start: GlyphPoint,
        end: GlyphPoint,
        obstacles: List<ObstacleNode>,
        radius: Float,
    ): SegmentRoutingResult {
        val blocked = findBlockingObstacle(start, end, obstacles, radius)
        if (blocked == null) {
            return SegmentRoutingResult(listOf(end), 0, emptyList())
        }
        val gridPath = buildGridPath(start, end, obstacles, radius)
        if (gridPath != null && gridPath.size >= 2) {
            val hits = mutableListOf<GlyphA11yDebugState.BlockingHit>()
            hits += GlyphA11yDebugState.BlockingHit(
                segmentStart = start,
                segmentEnd = end,
                obstacleIndex = blocked.obstacle.index,
                obstaclePoint = blocked.obstacle.point,
                distancePx = blocked.distancePx,
                insertedWaypoint = gridPath.getOrElse(1) { end },
                passIndex = 1,
            )
            return SegmentRoutingResult(gridPath.drop(1), 1, hits)
        }
        return rerouteSegment(start, end, obstacles, radius)
    }
    private fun buildGridPath(
        start: GlyphPoint,
        end: GlyphPoint,
        obstacles: List<ObstacleNode>,
        radius: Float,
    ): List<GlyphPoint>? {
        var minX = minOf(start.x, end.x)
        var maxX = maxOf(start.x, end.x)
        var minY = minOf(start.y, end.y)
        var maxY = maxOf(start.y, end.y)
        for (obs in obstacles) {
            minX = minOf(minX, obs.point.x)
            maxX = maxOf(maxX, obs.point.x)
            minY = minOf(minY, obs.point.y)
            maxY = maxOf(maxY, obs.point.y)
        }
        minX -= radius + 36f
        maxX += radius + 36f
        minY -= radius + 36f
        maxY += radius + 36f
        val cols = (((maxX - minX) / GRID_STEP_PX).toInt()).coerceAtLeast(2) + 1
        val rows = (((maxY - minY) / GRID_STEP_PX).toInt()).coerceAtLeast(2) + 1
        if (cols > 120 || rows > 120) return null
        fun cellPoint(c: Int, r: Int): GlyphPoint = GlyphPoint(minX + c * GRID_STEP_PX, minY + r * GRID_STEP_PX)
        fun nearestCell(p: GlyphPoint): Pair<Int, Int> {
            val c = ((p.x - minX) / GRID_STEP_PX).toInt().coerceIn(0, cols - 1)
            val r = ((p.y - minY) / GRID_STEP_PX).toInt().coerceIn(0, rows - 1)
            return c to r
        }
        fun blockedCell(c: Int, r: Int): Boolean {
            val p = cellPoint(c, r)
            if (p.distanceTo(start) <= GRID_STEP_PX * 1.2f || p.distanceTo(end) <= GRID_STEP_PX * 1.2f) return false
            return obstacles.any { obs -> p.distanceTo(obs.point) < radius }
        }
        val startCell = nearestCell(start)
        val endCell = nearestCell(end)
        val open = java.util.PriorityQueue(compareBy<Pair<Float, Pair<Int, Int>>> { it.first })
        val gScore = HashMap<Pair<Int, Int>, Float>()
        val cameFrom = HashMap<Pair<Int, Int>, Pair<Int, Int>>()
        val closed = HashSet<Pair<Int, Int>>()
        fun heuristic(a: Pair<Int, Int>, b: Pair<Int, Int>): Float {
            val dx = (a.first - b.first).toFloat()
            val dy = (a.second - b.second).toFloat()
            return kotlin.math.hypot(dx, dy)
        }
        gScore[startCell] = 0f
        open.add(heuristic(startCell, endCell) to startCell)
        val dirs = listOf(
            -1 to -1, 0 to -1, 1 to -1,
            -1 to 0,            1 to 0,
            -1 to 1,  0 to 1,  1 to 1,
        )
        while (open.isNotEmpty()) {
            val current = open.poll().second
            if (current == endCell) {
                val cells = mutableListOf<Pair<Int, Int>>()
                var cur: Pair<Int, Int>? = current
                while (cur != null) {
                    cells += cur
                    cur = cameFrom[cur]
                }
                cells.reverse()
                val pts = mutableListOf(start)
                for (cell in cells.drop(1).dropLast(1)) pts += cellPoint(cell.first, cell.second)
                pts += end
                return simplifyPath(pts, GRID_STEP_PX * 0.9f, setOf(pointKey(start), pointKey(end)))
            }
            if (!closed.add(current)) continue
            for ((dx, dy) in dirs) {
                val nc = current.first + dx
                val nr = current.second + dy
                if (nc !in 0 until cols || nr !in 0 until rows) continue
                val next = nc to nr
                if (next != endCell && blockedCell(nc, nr)) continue
                val stepCost = if (dx != 0 && dy != 0) 1.4142f else 1f
                val tentative = (gScore[current] ?: Float.MAX_VALUE) + stepCost
                if (tentative < (gScore[next] ?: Float.MAX_VALUE)) {
                    cameFrom[next] = current
                    gScore[next] = tentative
                    open.add((tentative + heuristic(next, endCell)) to next)
                }
            }
        }
        return null
    }
    private fun rerouteSegment(
        start: GlyphPoint,
        end: GlyphPoint,
        obstacles: List<ObstacleNode>,
        radius: Float,
    ): SegmentRoutingResult {
        val path = mutableListOf(start, end)
        val sideLock = mutableMapOf<Int, Float>()
        val seenStates = mutableSetOf<String>()
        val blockingHits = mutableListOf<GlyphA11yDebugState.BlockingHit>()
        var pass = 0
        while (pass < MAX_REROUTE_PASSES) {
            var changed = false
            for (i in 0 until path.size - 1) {
                val segmentStart = path[i]
                val segmentEnd = path[i + 1]
                val hit = findBlockingObstacle(segmentStart, segmentEnd, obstacles, radius) ?: continue
                val stateKey = buildStateKey(i, hit.obstacle.index, segmentStart, segmentEnd)
                if (!seenStates.add(stateKey)) {
                    continue
                }
                val detour = computeDetour(segmentStart, segmentEnd, hit, obstacles, radius, sideLock[hit.obstacle.index])
                    ?: computeEmergencyDetour(segmentStart, segmentEnd, hit, obstacles, radius, sideLock[hit.obstacle.index])
                    ?: continue
                sideLock[hit.obstacle.index] = detour.side
                blockingHits += GlyphA11yDebugState.BlockingHit(
                    segmentStart = segmentStart,
                    segmentEnd = segmentEnd,
                    obstacleIndex = hit.obstacle.index,
                    obstaclePoint = hit.obstacle.point,
                    distancePx = hit.distancePx,
                    insertedWaypoint = detour.entry,
                    passIndex = pass,
                )
                blockingHits += GlyphA11yDebugState.BlockingHit(
                    segmentStart = segmentStart,
                    segmentEnd = segmentEnd,
                    obstacleIndex = hit.obstacle.index,
                    obstaclePoint = hit.obstacle.point,
                    distancePx = hit.distancePx,
                    insertedWaypoint = detour.exit,
                    passIndex = pass,
                )
                path.removeAt(i + 1)
                path.add(i + 1, detour.exit)
                path.add(i + 1, detour.entry)
                changed = true
                break
            }
            if (!changed) break
            pass += 1
        }
        if (pass >= MAX_REROUTE_PASSES) {
            Log.w(TAG, "Avoidance routing reached max passes; using best-effort path")
        }
        return SegmentRoutingResult(path.drop(1), pass, blockingHits)
    }
    private fun buildStateKey(index: Int, obstacleIndex: Int, start: GlyphPoint, end: GlyphPoint): String {
        fun r(v: Float): Int = (v / 8f).toInt()
        return "$index|$obstacleIndex|${r(start.x)},${r(start.y)}|${r(end.x)},${r(end.y)}"
    }
    private fun computeDetour(
        start: GlyphPoint,
        end: GlyphPoint,
        hit: BlockingObstacle,
        obstacles: List<ObstacleNode>,
        radius: Float,
        lockedSide: Float?,
    ): DetourCandidate? {
        val dx = end.x - start.x
        val dy = end.y - start.y
        val len = max(1f, hypot(dx, dy))
        val ux = dx / len
        val uy = dy / len
        val px = -uy
        val py = ux
        val clearRadius = radius + DETOUR_CLEARANCE_EXTRA_PX
        val alongDistance = max(DETOUR_ALONG_MIN_PX, radius * 0.65f)
        val projection = ((hit.obstacle.point.x - start.x) * ux + (hit.obstacle.point.y - start.y) * uy).coerceIn(0f, len)
        val base = GlyphPoint(start.x + ux * projection, start.y + uy * projection)
        val sides = if (lockedSide != null) listOf(lockedSide) else listOf(1f, -1f)
        val candidates = sides.mapNotNull { side ->
            val entry = GlyphPoint(
                x = base.x - ux * alongDistance + px * clearRadius * side,
                y = base.y - uy * alongDistance + py * clearRadius * side,
            )
            val exit = GlyphPoint(
                x = base.x + ux * alongDistance + px * clearRadius * side,
                y = base.y + uy * alongDistance + py * clearRadius * side,
            )
            if (entry.distanceTo(start) < 4f || exit.distanceTo(end) < 4f) {
                null
            } else {
                val pathPoints = listOf(start, entry, exit, end)
                val minClearance = minClearanceToObstacles(pathPoints, obstacles, ignoredObstacleIndex = hit.obstacle.index)
                    .coerceAtMost(minClearanceToObstacle(pathPoints, hit.obstacle.point))
                val totalLength = start.distanceTo(entry) + entry.distanceTo(exit) + exit.distanceTo(end)
                DetourCandidate(entry, exit, side, minClearance, totalLength)
            }
        }
        if (candidates.isEmpty()) return null
        return candidates.maxWithOrNull(compareBy<DetourCandidate>({ it.minClearance }, { -it.totalLength }))
            ?.takeIf { candidate -> candidate.minClearance > radius * 0.92f }
    }
    private fun computeEmergencyDetour(
        start: GlyphPoint,
        end: GlyphPoint,
        hit: BlockingObstacle,
        obstacles: List<ObstacleNode>,
        radius: Float,
        lockedSide: Float?,
    ): DetourCandidate? {
        val dx = end.x - start.x
        val dy = end.y - start.y
        val len = max(1f, hypot(dx, dy))
        val ux = dx / len
        val uy = dy / len
        val px = -uy
        val py = ux
        val projection = ((hit.obstacle.point.x - start.x) * ux + (hit.obstacle.point.y - start.y) * uy).coerceIn(0f, len)
        val base = GlyphPoint(start.x + ux * projection, start.y + uy * projection)
        val sides = if (lockedSide != null) listOf(lockedSide) else listOf(1f, -1f)
        val clearRadius = radius + DETOUR_CLEARANCE_EXTRA_PX + 28f
        val alongDistance = max(DETOUR_ALONG_MIN_PX + 18f, radius)
        val candidates = sides.map { side ->
            val entry = GlyphPoint(
                x = base.x - ux * alongDistance + px * clearRadius * side,
                y = base.y - uy * alongDistance + py * clearRadius * side,
            )
            val exit = GlyphPoint(
                x = base.x + ux * alongDistance + px * clearRadius * side,
                y = base.y + uy * alongDistance + py * clearRadius * side,
            )
            val pathPoints = listOf(start, entry, exit, end)
            val minClearance = minClearanceToObstacles(pathPoints, obstacles, ignoredObstacleIndex = hit.obstacle.index)
                .coerceAtMost(minClearanceToObstacle(pathPoints, hit.obstacle.point))
            val totalLength = start.distanceTo(entry) + entry.distanceTo(exit) + exit.distanceTo(end)
            DetourCandidate(entry, exit, side, minClearance, totalLength)
        }
        return candidates.maxWithOrNull(compareBy<DetourCandidate>({ it.minClearance }, { -it.totalLength }))
    }
    private fun minClearanceToObstacles(
        pathPoints: List<GlyphPoint>,
        obstacles: List<ObstacleNode>,
        ignoredObstacleIndex: Int,
    ): Float {
        var best = Float.MAX_VALUE
        for (obs in obstacles) {
            if (obs.index == ignoredObstacleIndex) continue
            best = minOf(best, minClearanceToObstacle(pathPoints, obs.point))
        }
        return if (best == Float.MAX_VALUE) Float.MAX_VALUE else best
    }
    private fun minClearanceToObstacle(pathPoints: List<GlyphPoint>, obstacle: GlyphPoint): Float {
        var best = Float.MAX_VALUE
        for (i in 0 until pathPoints.size - 1) {
            val projection = closestPointOnSegment(obstacle, pathPoints[i], pathPoints[i + 1])
            best = minOf(best, obstacle.distanceTo(projection))
        }
        return best
    }
    private fun findBlockingObstacle(
        start: GlyphPoint,
        end: GlyphPoint,
        obstacles: List<ObstacleNode>,
        radius: Float,
    ): BlockingObstacle? {
        return findClosestObstacle(start, end, obstacles)?.takeIf { it.distancePx < radius }
    }
    private fun findClosestObstacle(
        start: GlyphPoint,
        end: GlyphPoint,
        obstacles: List<ObstacleNode>,
    ): BlockingObstacle? {
        return obstacles
            .map { obstacle ->
                val projection = closestPointOnSegment(obstacle.point, start, end)
                val distance = obstacle.point.distanceTo(projection)
                BlockingObstacle(obstacle, distance, projection)
            }
            .minByOrNull { it.distancePx }
    }
    private fun simplifyPath(points: List<GlyphPoint>, minDistance: Float, preservedKeys: Set<String>): List<GlyphPoint> {
        if (points.size <= 2) return points
        val simplified = mutableListOf(points.first())
        for (i in 1 until points.lastIndex) {
            val previous = simplified.last()
            val current = points[i]
            val keep = pointKey(current) in preservedKeys || current.distanceTo(previous) >= minDistance
            if (keep) {
                simplified += current
            }
        }
        simplified += points.last()
        return simplified
    }
    private fun nodesCarryOwnPathLength(command: GlyphGestureCommand, anchors: List<GlyphPoint>): Boolean =
        anchors.size <= 2 ||
                command.nodeRadiusPx * NODE_WEAVE_AMPLITUDE_RADIUS_FRACTION >= NODE_WEAVE_MIN_AMPLITUDE_PX
    private fun sampleStepLimitPx(command: GlyphGestureCommand, nodesCovered: Boolean): Float {
        val base = maxSampleStepPx(command)
        if (!nodesCovered) return base
        val amplitude = command.nodeRadiusPx * NODE_WEAVE_AMPLITUDE_RADIUS_FRACTION
        val inNodePathPx = NODE_WEAVE_LEGS * 2f * amplitude + 2f * command.nodeRadiusPx
        val wovenBound = inNodePathPx / NODE_WEAVE_MIN_SAMPLES_PER_NODE
        return min(max(base, wovenBound), nodeSpacingSampleStepPx(command))
    }
    private fun buildNodeWeave(
        node: GlyphPoint,
        previous: GlyphPoint,
        next: GlyphPoint,
        nodeRadiusPx: Float,
    ): List<GlyphPoint> {
        val amplitude = nodeRadiusPx * NODE_WEAVE_AMPLITUDE_RADIUS_FRACTION
        if (amplitude < NODE_WEAVE_MIN_AMPLITUDE_PX) return emptyList()

        val dx = next.x - previous.x
        val dy = next.y - previous.y
        val len = hypot(dx, dy)
        val px = if (len < 0.0001f) 1f else -dy / len
        val py = if (len < 0.0001f) 0f else dx / len
        return buildList {
            for (leg in 0 until NODE_WEAVE_LEGS) {
                val side = if (leg % 2 == 0) 1f else -1f
                add(
                    GlyphPoint(
                        x = node.x + px * amplitude * side,
                        y = node.y + py * amplitude * side,
                    )
                )
            }
            add(node)
        }
    }
    private fun applyTargetAnchors(
        points: List<GlyphPoint>,
        anchors: List<GlyphPoint>,
        nodeRadiusPx: Float,
    ): List<GlyphPoint> {
        if (points.isEmpty() || anchors.isEmpty()) return points
        val out = mutableListOf<GlyphPoint>()
        var anchorIndex = 0
        for (i in points.indices) {
            val current = points[i]
            out += current
            while (anchorIndex < anchors.size && current.approximatelyEquals(anchors[anchorIndex])) {
                val anchor = anchors[anchorIndex]
                val previous = out.getOrNull(out.lastIndex - 1) ?: anchor
                val next = points.getOrNull(i + 1) ?: anchor
                val approach = buildTerminalApproach(anchor, previous)
                if (approach != null) {
                    if (!out.last().approximatelyEquals(approach)) {
                        out.add(out.lastIndex, approach)
                    }
                    if (!out.last().approximatelyEquals(anchor)) {
                        out += anchor
                    }
                } else if (!out.last().approximatelyEquals(anchor)) {
                    out += anchor
                }

                if (nodeRadiusPx > 0f && anchorIndex > 0 && anchorIndex < anchors.lastIndex) {
                    out += buildNodeWeave(anchor, previous, next, nodeRadiusPx)
                }
                anchorIndex += 1
            }
        }
        return dedupeSequential(out)
    }
    private fun buildTerminalApproach(anchor: GlyphPoint, previous: GlyphPoint): GlyphPoint? {
        if (anchor.approximatelyEquals(previous)) return null
        val dx = anchor.x - previous.x
        val dy = anchor.y - previous.y
        val len = max(1f, hypot(dx, dy))
        val corridor = TARGET_APPROACH_PX.coerceAtMost(len * 0.7f)
        if (corridor <= 2f) return null
        return GlyphPoint(
            x = anchor.x - (dx / len) * corridor,
            y = anchor.y - (dy / len) * corridor,
        )
    }
    @Suppress("unused")
    private fun pointTowards(target: GlyphPoint, from: GlyphPoint, distance: Float): GlyphPoint {
        val dx = target.x - from.x
        val dy = target.y - from.y
        val len = max(1f, hypot(dx, dy))
        val travel = distance.coerceAtMost(len * 0.5f)
        return GlyphPoint(target.x - (dx / len) * travel, target.y - (dy / len) * travel)
    }
    private fun dedupeSequential(points: List<GlyphPoint>): List<GlyphPoint> {
        if (points.isEmpty()) return points
        val out = mutableListOf(points.first())
        for (i in 1 until points.size) {
            if (!points[i].approximatelyEquals(out.last())) {
                out += points[i]
            }
        }
        return out
    }
    private fun pointKey(point: GlyphPoint): String = "${(point.x / 2f).toInt()}:${(point.y / 2f).toInt()}"
    private fun closestPointOnSegment(point: GlyphPoint, start: GlyphPoint, end: GlyphPoint): GlyphPoint {
        val dx = end.x - start.x
        val dy = end.y - start.y
        if (abs(dx) < 0.0001f && abs(dy) < 0.0001f) {
            return start
        }
        val lengthSquared = dx * dx + dy * dy
        val t = (((point.x - start.x) * dx + (point.y - start.y) * dy) / lengthSquared).coerceIn(0f, 1f)
        return GlyphPoint(start.x + dx * t, start.y + dy * t)
    }
    private fun computeInDirectionAnchorPoint(
        anchor: GlyphPoint,
        toward: GlyphPoint,
        offsetPx: Float,
    ): GlyphPoint {
        val dx = toward.x - anchor.x
        val dy = toward.y - anchor.y
        val len = hypot(dx, dy).coerceAtLeast(0.001f)
        return GlyphPoint(
            x = (anchor.x + (dx / len) * offsetPx).coerceAtLeast(GESTURE_PATH_MIN_COORDINATE_PX),
            y = (anchor.y + (dy / len) * offsetPx).coerceAtLeast(GESTURE_PATH_MIN_COORDINATE_PX),
        )
    }
    private fun computeSafeOrthogonalAnchorPoint(first: GlyphPoint, second: GlyphPoint, offsetPx: Float): GlyphPoint {
        val dx = second.x - first.x
        val dy = second.y - first.y
        val len = hypot(dx, dy)
        val candidates = if (len < 0.0001f) {
            listOf(
                GlyphPoint(first.x + offsetPx, first.y),
                GlyphPoint(first.x - offsetPx, first.y),
                GlyphPoint(first.x, first.y + offsetPx),
                GlyphPoint(first.x, first.y - offsetPx)
            )
        } else {
            val nx = -dy / len
            val ny = dx / len
            listOf(
                GlyphPoint(first.x + nx * offsetPx, first.y + ny * offsetPx),
                GlyphPoint(first.x - nx * offsetPx, first.y - ny * offsetPx)
            )
        }
        return candidates
            .filter { it.x >= GESTURE_PATH_MIN_COORDINATE_PX && it.y >= GESTURE_PATH_MIN_COORDINATE_PX }
            .minByOrNull { it.distanceTo(first) }
            ?: candidates.first().clampToGestureBounds()
    }

    private fun sanitizeGesturePathPoints(points: List<GlyphPoint>): List<GlyphPoint> {
        if (points.isEmpty()) return points
        return points.map { it.clampToGestureBounds() }
    }
    private fun GlyphPoint.clampToGestureBounds(): GlyphPoint {
        return GlyphPoint(
            x = x.coerceAtLeast(GESTURE_PATH_MIN_COORDINATE_PX),
            y = y.coerceAtLeast(GESTURE_PATH_MIN_COORDINATE_PX)
        )
    }
    private fun computeLeadStart(first: GlyphPoint, second: GlyphPoint, leadInPx: Float): GlyphPoint {
        val dx = second.x - first.x
        val dy = second.y - first.y
        val len = max(1f, hypot(dx, dy))
        return GlyphPoint(
            x = first.x - (dx / len) * leadInPx,
            y = first.y - (dy / len) * leadInPx
        )
    }
    private fun GlyphPoint.withJitter(amountPx: Float): GlyphPoint {
        if (amountPx <= 0f) return this
        val dx = Random.nextDouble(-amountPx.toDouble(), amountPx.toDouble()).toFloat()
        val dy = Random.nextDouble(-amountPx.toDouble(), amountPx.toDouble()).toFloat()
        return GlyphPoint(x + dx, y + dy)
    }
    private fun GlyphPoint.distanceTo(other: GlyphPoint): Float {
        return sqrt((x - other.x) * (x - other.x) + (y - other.y) * (y - other.y))
    }
    private fun GlyphPoint.approximatelyEquals(other: GlyphPoint, tolerance: Float = 2f): Boolean {
        return distanceTo(other) <= tolerance
    }
    private fun List<GlyphPoint>.centerNodeIndex(): Int {
        if (isEmpty()) return -1
        val cx = map { it.x }.average().toFloat()
        val cy = map { it.y }.average().toFloat()
        return indices.minByOrNull { idx ->
            val dx = this[idx].x - cx
            val dy = this[idx].y - cy
            dx * dx + dy * dy
        } ?: -1
    }
    private fun List<GlyphPoint>.pathLengthPx(): Float {
        var total = 0f
        for (i in 1 until size) {
            total += this[i - 1].distanceTo(this[i])
        }
        return total
    }
    private fun List<GlyphPoint>.debugString(): String = joinToString(prefix = "[", postfix = "]") { it.debugString() }
    private fun GlyphPoint.debugString(): String = "(${x.toInt()},${y.toInt()})"
}
