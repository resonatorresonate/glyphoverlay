package com.aol.calculator

import android.content.Context
import android.graphics.Color
import com.aol.calculator.config.ActiveDeviceConfig
import kotlin.math.max
import kotlin.math.min

object GlyphSettings {

    private const val PREFS = "glyph_settings"
    private const val KEY_COLOR = "glyph_color"
    private const val KEY_THICKNESS = "glyph_thickness"
    private const val KEY_MINI = "mini_glyphs"
    private const val KEY_OVERLAY_GLYPH = "overlay_glyph"
    private const val KEY_TIMEOUT = "overlay_timeout"
    private const val KEY_LIGHT_MODE = "light_mode"
    private const val KEY_MINI_COLOR = "mini_glyph_color"
    private const val KEY_DEBUG_UNLOCKED = "debug_unlocked"
    private const val KEY_DEBUG_ENABLED = "debug_enabled"
    private const val KEY_DEBUG_SCREENSHOTS_ENABLED = "debug_screenshots_enabled"
    private const val KEY_A11Y_UNLOCKED = "a11y_unlocked"
    private const val KEY_A11Y_ENABLED = "a11y_enabled"
    private const val KEY_A11Y_PASSWORD_ACCEPTED = "a11y_password_accepted"
    private const val KEY_FIRST_DELAY_MIN = "gesture_first_delay_min"
    private const val KEY_FIRST_DELAY_MAX = "gesture_first_delay_max"
    private const val KEY_DRAW_DURATION_MIN = "gesture_draw_duration_min"
    private const val KEY_DRAW_DURATION_MAX = "gesture_draw_duration_max"
    private const val KEY_BETWEEN_DELAY_MIN = "gesture_between_delay_min"
    private const val KEY_BETWEEN_DELAY_MAX = "gesture_between_delay_max"
    private const val KEY_JITTER_PX = "gesture_jitter_px"
    private const val KEY_LEAD_IN_PX = "gesture_lead_in_px"
    private const val KEY_AVOID_RADIUS_PX = "gesture_avoid_radius_px"
    private const val KEY_A11Y_SPEED_PROFILE = "gesture_speed_profile"
    private const val KEY_LARGE_GLYPH_INSTANT = "large_glyph_instant"
    private const val KEY_PROMPT_CAPTURE_RESTART = "prompt_capture_restart"
    private const val KEY_CAPTURE_STOPPED = "screen_capture_stopped"
    private const val KEY_OVERLAY_SERVICE_RUNNING = "overlay_service_running"
    private const val KEY_DEVICE_CONFIG_NAME = "device_config_name"
    private const val KEY_SETUP_COMPLETED = "setup_completed"
    private const val KEY_BRAIN_CHECK_ENABLED = "brain_check_enabled"
    private const val KEY_BRAIN_CHECK_DISTRACTION = "brain_check_distraction_level"
    private const val KEY_BRAIN_CHECK_OPT_OUT_UNLOCKED = "brain_check_opt_out_unlocked"

    const val COLOR_STANDARD = 0
    const val COLOR_BLUE = 1
    const val COLOR_GREEN = 2
    const val COLOR_RED = 3

    const val DISTRACTION_NONE   = 0
    const val DISTRACTION_LOW    = 1
    const val DISTRACTION_MEDIUM = 2
    const val DISTRACTION_HIGH   = 3

    const val MINI_COLOR_STANDARD = 0
    const val MINI_COLOR_WHITE = 1
    const val MINI_COLOR_LIGHT_GRAY = 2

    const val A11Y_PROFILE_BALANCED = 0
    const val A11Y_PROFILE_FLASH    = 1
    const val A11Y_PROFILE_HUMAN    = A11Y_PROFILE_BALANCED

    const val STROKE_CHAIN_OVERHEAD_MS = 380
    const val FIRST_GLYPH_GATE_RESERVE_MS = 1300
    private const val MIN_DRAW_DURATION_MS = 150

    const val THICK_LIGHT = 0
    const val THICK_MEDIUM = 1
    const val THICK_LARGE = 2
    private val NO_JITTER_GLYPHS = setOf("Portal","Idea","Nemesis","Thought","Refresh")
    data class TimingConfig(
        val firstDelayMinMs: Int,
        val firstDelayMaxMs: Int,
        val drawDurationMinMs: Int,
        val drawDurationMaxMs: Int,
        val betweenDelayMinMs: Int,
        val betweenDelayMaxMs: Int,
        val jitterPx: Int,
        val leadInPx: Int,
        val avoidRadiusPx: Int,
    )

    fun getColor(ctx: Context): Int = prefs(ctx).getInt(KEY_COLOR, COLOR_STANDARD)
    fun getThickness(ctx: Context): Int = prefs(ctx).getInt(KEY_THICKNESS, THICK_LIGHT)
    fun getMiniGlyphs(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_MINI, true)
    fun getOverlayGlyph(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_OVERLAY_GLYPH, true)
    fun getTimeout(ctx: Context): Int = prefs(ctx).getInt(KEY_TIMEOUT, 16)
    fun getLightMode(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_LIGHT_MODE, false)
    fun getMiniGlyphColor(ctx: Context): Int = prefs(ctx).getInt(KEY_MINI_COLOR, MINI_COLOR_STANDARD)
    fun getLargeGlyphInstant(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_LARGE_GLYPH_INSTANT, false)
    fun getPromptCaptureRestart(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_PROMPT_CAPTURE_RESTART, true)
    fun wasScreenCaptureStopped(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_CAPTURE_STOPPED, false)
    fun setScreenCaptureStopped(ctx: Context, stopped: Boolean) { prefs(ctx).edit().putBoolean(KEY_CAPTURE_STOPPED, stopped).apply() }
    fun isOverlayServiceRunning(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_OVERLAY_SERVICE_RUNNING, false)
    fun setOverlayServiceRunning(ctx: Context, running: Boolean) { prefs(ctx).edit().putBoolean(KEY_OVERLAY_SERVICE_RUNNING, running).apply() }
    fun getDeviceConfigName(ctx: Context): String? = prefs(ctx).getString(KEY_DEVICE_CONFIG_NAME, null)
    fun setDeviceConfigName(ctx: Context, name: String) { prefs(ctx).edit().putString(KEY_DEVICE_CONFIG_NAME, name).apply() }
    fun isSetupCompleted(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SETUP_COMPLETED, false)
    fun setSetupCompleted(ctx: Context, completed: Boolean) { prefs(ctx).edit().putBoolean(KEY_SETUP_COMPLETED, completed).apply() }
    fun isBrainCheckEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_BRAIN_CHECK_ENABLED, true)
    fun setBrainCheckEnabled(ctx: Context, enabled: Boolean) { prefs(ctx).edit().putBoolean(KEY_BRAIN_CHECK_ENABLED, enabled).apply() }
    fun getBrainCheckDistractionLevel(ctx: Context): Int =
        prefs(ctx).getInt(KEY_BRAIN_CHECK_DISTRACTION, DISTRACTION_LOW).coerceIn(DISTRACTION_NONE, DISTRACTION_HIGH)
    fun setBrainCheckDistractionLevel(ctx: Context, level: Int) {
        prefs(ctx).edit().putInt(KEY_BRAIN_CHECK_DISTRACTION, level.coerceIn(DISTRACTION_NONE, DISTRACTION_HIGH)).apply()
    }
    fun isBrainCheckOptOutUnlocked(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_BRAIN_CHECK_OPT_OUT_UNLOCKED, false)
    fun unlockBrainCheckOptOut(ctx: Context) { prefs(ctx).edit().putBoolean(KEY_BRAIN_CHECK_OPT_OUT_UNLOCKED, true).apply() }
    fun isA11yUnlocked(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_A11Y_UNLOCKED, false)
    fun isA11yEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_A11Y_ENABLED, false)
    fun isA11yPasswordAccepted(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_A11Y_PASSWORD_ACCEPTED, false)
    fun isDebugUnlocked(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_DEBUG_UNLOCKED, false)
    fun isDebugEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_DEBUG_ENABLED, false)
    fun isDebugScreenshotsEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_DEBUG_SCREENSHOTS_ENABLED, false)
    fun getFirstDelayMinMs(ctx: Context): Int = prefs(ctx).getInt(KEY_FIRST_DELAY_MIN, 1000)
    fun getFirstDelayMaxMs(ctx: Context): Int = prefs(ctx).getInt(KEY_FIRST_DELAY_MAX, 1500)
    fun getDrawDurationMinMs(ctx: Context): Int = prefs(ctx).getInt(KEY_DRAW_DURATION_MIN, 1700)
    fun getDrawDurationMaxMs(ctx: Context): Int = prefs(ctx).getInt(KEY_DRAW_DURATION_MAX, 2500)
    fun getBetweenDelayMinMs(ctx: Context): Int = prefs(ctx).getInt(KEY_BETWEEN_DELAY_MIN, 200)
    fun getBetweenDelayMaxMs(ctx: Context): Int = prefs(ctx).getInt(KEY_BETWEEN_DELAY_MAX, 350)
    fun getGestureJitterPx(ctx: Context): Int = prefs(ctx).getInt(KEY_JITTER_PX, 3)
    fun getGestureLeadInPx(ctx: Context): Int = prefs(ctx).getInt(KEY_LEAD_IN_PX, 10)
    fun getGestureAvoidRadiusPx(ctx: Context): Int = prefs(ctx).getInt(KEY_AVOID_RADIUS_PX, 110).coerceAtLeast(110)

    fun getA11ySpeedProfile(ctx: Context): Int {
        val stored = prefs(ctx).getInt(KEY_A11Y_SPEED_PROFILE, A11Y_PROFILE_BALANCED)
            .coerceIn(A11Y_PROFILE_BALANCED, A11Y_PROFILE_FLASH)
        if (stored == A11Y_PROFILE_FLASH && !ActiveDeviceConfig.isFlashSpeedProfileEnabledForActiveConfig(ctx)) {
            return A11Y_PROFILE_BALANCED
        }
        return stored
    }

    fun isFlashProfileAvailable(ctx: Context): Boolean =
        ActiveDeviceConfig.isFlashSpeedProfileEnabledForActiveConfig(ctx)
    fun getTimingConfig(ctx: Context): TimingConfig = TimingConfig(
        firstDelayMinMs   = getFirstDelayMinMs(ctx),
        firstDelayMaxMs   = getFirstDelayMaxMs(ctx),
        drawDurationMinMs = getDrawDurationMinMs(ctx),
        drawDurationMaxMs = getDrawDurationMaxMs(ctx),
        betweenDelayMinMs = getBetweenDelayMinMs(ctx),
        betweenDelayMaxMs = getBetweenDelayMaxMs(ctx),
        jitterPx          = getGestureJitterPx(ctx),
        leadInPx          = getGestureLeadInPx(ctx),
        avoidRadiusPx     = getGestureAvoidRadiusPx(ctx),
    )

    fun getTimingConfigForSequence(ctx: Context, glyphCount: Int, nodeCount: Int = 5): TimingConfig {
        val safeCount = glyphCount.coerceIn(1, 5)
        val timeLimitMs = timeLimitForGlyphCountMs(safeCount)
        val profile = getA11ySpeedProfile(ctx)
        val (bonusMin, bonusMax) = speedBonusForNodeCount(profile, nodeCount)
        val totalMinMs = (timeLimitMs * (1f - bonusMax / 100f)).toInt().coerceAtLeast(900)
        val totalMaxMs = (timeLimitMs * (1f - bonusMin / 100f)).toInt().coerceAtLeast(totalMinMs + 1)
        val highSpeed = bonusMax > 50
        val (firstMin, firstMax)   = if (highSpeed) 120 to 320 else 250 to 650
        val (betweenMin, betweenMax) = if (highSpeed) 60 to 150 else 120 to 280
        val pausesMin = betweenMin * (safeCount - 1)
        val pausesMax = betweenMax * (safeCount - 1)
        val chainOverhead = STROKE_CHAIN_OVERHEAD_MS * safeCount
        val fixedOverhead = chainOverhead + FIRST_GLYPH_GATE_RESERVE_MS
        val drawBudgetMin = (totalMinMs - firstMax - pausesMax - fixedOverhead)
            .coerceAtLeast(safeCount * MIN_DRAW_DURATION_MS)
        val drawBudgetMax = (totalMaxMs - firstMin - pausesMin - fixedOverhead)
            .coerceAtLeast(drawBudgetMin + safeCount * 80)
        val drawMin = (drawBudgetMin / safeCount).coerceIn(MIN_DRAW_DURATION_MS, 2500)
        val drawMax = max(drawMin + 200, drawBudgetMax / safeCount).coerceIn(drawMin + 200, 3200)
        return TimingConfig(
            firstDelayMinMs = firstMin, firstDelayMaxMs = firstMax,
            drawDurationMinMs = drawMin, drawDurationMaxMs = drawMax,
            betweenDelayMinMs = betweenMin, betweenDelayMaxMs = betweenMax,
            jitterPx = getGestureJitterPx(ctx),
            leadInPx = getGestureLeadInPx(ctx),
            avoidRadiusPx = getGestureAvoidRadiusPx(ctx),
        )
    }
    private fun timeLimitForGlyphCountMs(glyphCount: Int): Int = when (glyphCount.coerceIn(1, 5)) {
        1 -> 20_000; 2 -> 20_000; 3 -> 18_000; 4 -> 16_000; else -> 15_000
    }

    fun speedBonusForNodeCount(profile: Int, nodeCount: Int): Pair<Int, Int> = when (profile) {
        A11Y_PROFILE_FLASH -> when {
            nodeCount <= 15 -> 55 to 90
            nodeCount <= 25 -> 50 to 85
            else            -> 45 to 80
        }
        else -> when {
            nodeCount <= 15 -> 35 to 85
            nodeCount <= 25 -> 30 to 75
            else            -> 25 to 70
        }
    }
    fun speedBonusRange(profile: Int): Pair<Int, Int> = when (profile) {
        A11Y_PROFILE_FLASH -> 45 to 90
        else               -> 25 to 85
    }

    fun speedBonusTiers(ctx: Context, profile: Int): List<Triple<String, Int, Int>> = listOf(
        Triple(ctx.getString(R.string.speed_tier_small),  speedBonusForNodeCount(profile, 10).first, speedBonusForNodeCount(profile, 10).second),
        Triple(ctx.getString(R.string.speed_tier_medium), speedBonusForNodeCount(profile, 20).first, speedBonusForNodeCount(profile, 20).second),
        Triple(ctx.getString(R.string.speed_tier_large),  speedBonusForNodeCount(profile, 30).first, speedBonusForNodeCount(profile, 30).second),
    )
    fun profileName(ctx: Context, profile: Int): String = ctx.getString(
        if (profile == A11Y_PROFILE_FLASH) R.string.profile_flash else R.string.profile_balanced
    )
    fun profileLabel(ctx: Context, profile: Int): String =
        ctx.getString(R.string.profile_suffix_node_adaptive, profileName(ctx, profile))

    fun shouldDisableJitterForGlyph(label: String): Boolean =
        NO_JITTER_GLYPHS.any { it.equals(label, ignoreCase = true) }
    fun unlockA11y(ctx: Context) { prefs(ctx).edit().putBoolean(KEY_A11Y_UNLOCKED, true).apply() }
    fun unlockAndEnableA11y(ctx: Context) {
        prefs(ctx).edit()
            .putBoolean(KEY_A11Y_UNLOCKED, true)
            .putBoolean(KEY_A11Y_ENABLED, true)
            .putBoolean(KEY_A11Y_PASSWORD_ACCEPTED, true)
            .apply()
    }
    fun disableA11yButKeepPasswordAccepted(ctx: Context) {
        prefs(ctx).edit().putBoolean(KEY_A11Y_UNLOCKED, false).putBoolean(KEY_A11Y_ENABLED, false).apply()
    }
    fun lockAndDisableA11y(ctx: Context) {
        prefs(ctx).edit()
            .putBoolean(KEY_A11Y_UNLOCKED, false)
            .putBoolean(KEY_A11Y_ENABLED, false)
            .putBoolean(KEY_A11Y_PASSWORD_ACCEPTED, false)
            .apply()
    }

    fun unlockDebug(ctx: Context) {
        prefs(ctx).edit().putBoolean(KEY_DEBUG_UNLOCKED, true).putBoolean(KEY_DEBUG_ENABLED, true).apply()
    }
    fun setDebugEnabled(ctx: Context, enabled: Boolean) { prefs(ctx).edit().putBoolean(KEY_DEBUG_ENABLED, enabled).apply() }
    fun setDebugScreenshotsEnabled(ctx: Context, enabled: Boolean) { prefs(ctx).edit().putBoolean(KEY_DEBUG_SCREENSHOTS_ENABLED, enabled).apply() }
    fun save(
        ctx: Context,
        color: Int, thickness: Int, mini: Boolean, overlayGlyph: Boolean,
        timeout: Int, lightMode: Boolean, miniGlyphColor: Int, largeGlyphInstant: Boolean,
        promptCaptureRestart: Boolean, debugEnabled: Boolean,
        a11ySpeedProfile: Int, a11yEnabled: Boolean,
        firstDelayMinMs: Int, firstDelayMaxMs: Int, drawDurationMinMs: Int, drawDurationMaxMs: Int,
        betweenDelayMinMs: Int, betweenDelayMaxMs: Int, jitterPx: Int, leadInPx: Int, avoidRadiusPx: Int,
    ) {
        val requestedProfile = a11ySpeedProfile.coerceIn(A11Y_PROFILE_BALANCED, A11Y_PROFILE_FLASH)
        val effectiveProfile = if (requestedProfile == A11Y_PROFILE_FLASH && !isFlashProfileAvailable(ctx))
            A11Y_PROFILE_BALANCED else requestedProfile
        prefs(ctx).edit()
            .putInt(KEY_COLOR, color).putInt(KEY_THICKNESS, thickness)
            .putBoolean(KEY_MINI, mini).putBoolean(KEY_OVERLAY_GLYPH, overlayGlyph)
            .putInt(KEY_TIMEOUT, timeout).putBoolean(KEY_LIGHT_MODE, lightMode)
            .putInt(KEY_MINI_COLOR, miniGlyphColor).putBoolean(KEY_LARGE_GLYPH_INSTANT, largeGlyphInstant)
            .putBoolean(KEY_PROMPT_CAPTURE_RESTART, promptCaptureRestart)
            .putBoolean(KEY_DEBUG_ENABLED, debugEnabled)
            .putInt(KEY_A11Y_SPEED_PROFILE, effectiveProfile)
            .putBoolean(KEY_A11Y_ENABLED, a11yEnabled && isA11yUnlocked(ctx))
            .putInt(KEY_FIRST_DELAY_MIN, min(firstDelayMinMs, firstDelayMaxMs))
            .putInt(KEY_FIRST_DELAY_MAX, max(firstDelayMinMs, firstDelayMaxMs))
            .putInt(KEY_DRAW_DURATION_MIN, min(drawDurationMinMs, drawDurationMaxMs))
            .putInt(KEY_DRAW_DURATION_MAX, max(drawDurationMinMs, drawDurationMaxMs))
            .putInt(KEY_BETWEEN_DELAY_MIN, min(betweenDelayMinMs, betweenDelayMaxMs))
            .putInt(KEY_BETWEEN_DELAY_MAX, max(betweenDelayMinMs, betweenDelayMaxMs))
            .putInt(KEY_JITTER_PX, jitterPx.coerceAtLeast(0))
            .putInt(KEY_LEAD_IN_PX, leadInPx.coerceAtLeast(0))
            .putInt(KEY_AVOID_RADIUS_PX, avoidRadiusPx.coerceAtLeast(110))
            .apply()
    }
    fun resolveColor(s: Int): Int = when (s) {
        COLOR_BLUE -> Color.rgb(0, 194, 255); COLOR_GREEN -> Color.rgb(40, 244, 40)
        COLOR_RED -> Color.rgb(255, 0, 0); else -> Color.rgb(255, 220, 120)
    }
    fun resolveMiniColor(s: Int): Int = when (s) {
        MINI_COLOR_WHITE -> Color.argb(240, 255, 255, 255)
        MINI_COLOR_LIGHT_GRAY -> Color.argb(240, 190, 190, 190)
        else -> Color.argb(220, 255, 255, 255)
    }
    fun resolveGlowColor(s: Int): Int = when (s) {
        COLOR_BLUE -> Color.argb(180, 0, 194, 255); COLOR_GREEN -> Color.argb(180, 40, 244, 40)
        COLOR_RED -> Color.argb(180, 255, 0, 0); else -> Color.argb(180, 255, 198, 92)
    }
    private const val BASE_STROKE = 5f
    fun resolveStroke(t: Int): Float = when (t) { THICK_MEDIUM -> BASE_STROKE * 2f; THICK_LARGE -> BASE_STROKE * 3f; else -> BASE_STROKE }
    fun resolveGlowStroke(t: Int): Float = resolveStroke(t) * 2.8f
    fun speedBonusForGlyphAndProfile(ctx: Context, profile: Int, nodeCount: Int): Pair<Int, Int> =
        speedBonusForNodeCount(profile, nodeCount)
    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
