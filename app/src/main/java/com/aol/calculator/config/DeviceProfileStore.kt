package com.aol.calculator.config

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.aol.calculator.CrashLogger
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object DeviceProfileStore {
    private const val PROFILE_FILE = "device_profile.json"
    private const val VERSION = 1
    private const val EXPORT_FILE = "device_profile_export.json"
    @Volatile private var cached: DeviceConfig? = null
    @Volatile private var cacheValid = false
    fun hasProfile(ctx: Context): Boolean = profileFile(ctx).exists()
    fun load(ctx: Context): DeviceConfig? {
        if (cacheValid) return cached
        synchronized(this) {
            if (cacheValid) return cached
            val f = profileFile(ctx)
            val result = if (!f.exists()) null else runCatching { parse(f.readText()) }
                .getOrElse { t ->
                    CrashLogger.warning(ctx, "Failed to load device profile: ${t.message}")
                    null
                }
            cached = result
            cacheValid = true
            return result
        }
    }
    private fun invalidateCache() {
        synchronized(this) {
            cached = null
            cacheValid = false
        }
    }
    fun importFromUri(ctx: Context, uri: Uri): Result<DeviceConfig> = runCatching {
        val json = ctx.contentResolver.openInputStream(uri)
            ?.bufferedReader()
            ?.use { it.readText() }
            ?: throw IllegalArgumentException("Datei ist leer oder nicht lesbar")
        save(ctx, json).getOrThrow()
    }
    fun save(ctx: Context, json: String): Result<DeviceConfig> = runCatching {
        val cfg = parse(json)
        profileFile(ctx).writeText(json)
        invalidateCache()
        CrashLogger.event(ctx, "Device profile imported: ${cfg.name}")
        cfg
    }

    fun clear(ctx: Context) {
        profileFile(ctx).delete()
        invalidateCache()
        CrashLogger.event(ctx, "Device profile removed")
    }
    fun toJson(cfg: DeviceConfig): String = JSONObject().apply {
        put("version", VERSION)
        put("name", cfg.name)
        put("screenWidth", cfg.screenWidth)
        put("screenHeight", cfg.screenHeight)
        put("stateHalfWidth", (cfg.screenWidth / 2 - cfg.stateMinX) / 2)
        put("stateActiveY", cfg.stateActiveY)
        put("stateY", cfg.stateY)
        put("stateInputY", cfg.stateInputY)
        put("miniGlyphY", cfg.miniGlyphY)
        put("glyphMinX_raw", cfg.glyphMinX - cfg.glyphRadius)
        put("glyphMinY_raw", cfg.glyphMinY - cfg.glyphRadius)
        put("glyphMaxY_raw", cfg.glyphMaxY + cfg.glyphRadius)
        put("glyphRadius_raw", cfg.glyphRadius * 2)
        put("glyphDetectionOnThreshold", cfg.glyphDetectionOnThreshold)
        put("glyphDetectionOffThreshold", cfg.glyphDetectionOffThreshold)
        put("glyphDetectionSampleRadius", cfg.glyphDetectionSampleRadius)
        put("glyphDetectionStableFrames", cfg.glyphDetectionStableFrames)
        put("features", JSONObject().apply {
            put("glyphA11yEnabled", cfg.features.glyphA11yEnabled)
            put("flashSpeedProfileEnabled", cfg.features.flashSpeedProfileEnabled)
            put("devToolsEnabled", cfg.features.devToolsEnabled)
            put("crashLogExportEnabled", cfg.features.crashLogExportEnabled)
        })
        put("edgeFixpoints", JSONArray().apply {
            cfg.edgeFixpoints.forEach { fp ->
                put(JSONObject().apply {
                    put("fromNode", fp.fromNode)
                    put("toNode", fp.toNode)
                    put("viaFromNode", fp.viaFromNode)
                    put("viaToNode", fp.viaToNode)
                    put("t", fp.t.toDouble())
                })
            }
        })
    }.toString(2)
    fun shareIntent(ctx: Context, cfg: DeviceConfig): Intent {
        val file = File(ctx.cacheDir, EXPORT_FILE)
        file.writeText(toJson(cfg))
        val uri = FileProvider.getUriForFile(
            ctx, AppIdentity.fileProviderAuthority(ctx), file
        )
        return Intent.createChooser(
            Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_SUBJECT, "GlyphOverlay device profile ${cfg.name}")
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, "Export device profile"
        )
    }
    fun parse(json: String): DeviceConfig {
        val root = JSONObject(json)
        val version = root.optInt("version", VERSION)
        require(version == VERSION) { "Unbekannte Version $version (erwartet $VERSION)" }
        val name = root.reqString("name").trim()
        require(name.isNotEmpty()) { "Feld 'name' ist leer" }
        require(name.length <= 64) { "Feld 'name' ist zu lang (max. 64 Zeichen)" }
        val screenWidth = root.reqInt("screenWidth")
        val screenHeight = root.reqInt("screenHeight")
        val stateHalfWidth = root.reqInt("stateHalfWidth")
        val stateActiveY = root.reqInt("stateActiveY")
        val stateY = root.reqInt("stateY")
        val stateInputY = root.reqInt("stateInputY")
        val miniGlyphY = root.optInt("miniGlyphY", -1)
        val glyphMinX = root.reqInt("glyphMinX_raw")
        val glyphMinY = root.reqInt("glyphMinY_raw")
        val glyphMaxY = root.reqInt("glyphMaxY_raw")
        val glyphRadiusRaw = root.reqInt("glyphRadius_raw")
        require(screenWidth in 200..20000) { "screenWidth=$screenWidth ist unplausibel" }
        require(screenHeight in 200..30000) { "screenHeight=$screenHeight ist unplausibel" }
        require(stateHalfWidth > 0) { "stateHalfWidth muss > 0 sein" }
        require(screenWidth / 2 - stateHalfWidth * 2 > 0) {
            "stateHalfWidth=$stateHalfWidth ist zu groß für screenWidth=$screenWidth"
        }
        require(stateActiveY in 0 until screenHeight) { "stateActiveY=$stateActiveY liegt außerhalb des Screens" }
        require(stateY in 0 until screenHeight) { "stateY=$stateY liegt außerhalb des Screens" }
        require(stateInputY in 0 until screenHeight) { "stateInputY=$stateInputY liegt außerhalb des Screens" }
        require(stateY < stateInputY) { "stateY muss kleiner als stateInputY sein" }
        require(stateActiveY < stateInputY) { "stateActiveY muss kleiner als stateInputY sein" }
        require(miniGlyphY == -1 || miniGlyphY in 0 until screenHeight) {
            "miniGlyphY=$miniGlyphY liegt außerhalb des Screens"
        }
        require(glyphRadiusRaw >= 2) { "glyphRadius_raw muss >= 2 sein" }
        require(glyphMinX >= 0) { "glyphMinX_raw muss >= 0 sein" }
        require(glyphMinY >= 0) { "glyphMinY_raw muss >= 0 sein" }
        require(glyphMaxY <= screenHeight) { "glyphMaxY_raw=$glyphMaxY liegt unterhalb des Screens" }
        val radius = glyphRadiusRaw / 2
        require(glyphMinX + radius < screenWidth / 2) {
            "glyphMinX_raw + Radius liegt hinter der Bildschirmmitte"
        }
        require(glyphMinY + radius < glyphMaxY - radius) {
            "glyphMinY_raw/glyphMaxY_raw ergeben keine gültige Glyph-Höhe"
        }
        val onThreshold = root.optInt("glyphDetectionOnThreshold", 220)
        val offThreshold = root.optInt("glyphDetectionOffThreshold", 120)
        require(onThreshold in 0..255) { "glyphDetectionOnThreshold muss 0..255 sein" }
        require(offThreshold in 0..255) { "glyphDetectionOffThreshold muss 0..255 sein" }
        val sampleRadius = root.optInt("glyphDetectionSampleRadius", 2)
        val stableFrames = root.optInt("glyphDetectionStableFrames", 2)
        require(sampleRadius in 0..16) { "glyphDetectionSampleRadius muss 0..16 sein" }
        require(stableFrames in 1..60) { "glyphDetectionStableFrames muss 1..60 sein" }

        val featuresJson = root.optJSONObject("features")
        val features = FeatureFlags(
            glyphA11yEnabled = featuresJson?.optBoolean("glyphA11yEnabled", true) ?: true,
            devToolsEnabled = featuresJson?.optBoolean("devToolsEnabled", true) ?: true,
            flashSpeedProfileEnabled = featuresJson?.optBoolean("flashSpeedProfileEnabled", true) ?: true,
            crashLogExportEnabled = featuresJson?.optBoolean("crashLogExportEnabled", true) ?: true,
        )
        val fixpoints = mutableListOf<EdgeFixpointOverride>()
        root.optJSONArray("edgeFixpoints")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val from = o.reqInt("fromNode")
                val to = o.reqInt("toNode")
                val viaFrom = o.reqInt("viaFromNode")
                val viaTo = o.reqInt("viaToNode")
                val t = o.optDouble("t", 0.5).toFloat()
                listOf(from, to, viaFrom, viaTo).forEach { node ->
                    require(node in 0 until DeviceConfig.NODE_COUNT) {
                        "edgeFixpoints[$i]: Knoten $node liegt außerhalb von 0..${DeviceConfig.NODE_COUNT - 1}"
                    }
                }
                require(t in 0f..1f) { "edgeFixpoints[$i]: t muss 0..1 sein" }
                fixpoints += EdgeFixpointOverride(from, to, viaFrom, viaTo, t)
            }
        }
        return DeviceConfig.fromPG(
            name = name,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            stateHalfWidth = stateHalfWidth,
            stateActiveY = stateActiveY,
            stateY = stateY,
            stateInputY = stateInputY,
            miniGlyphY = miniGlyphY,
            glyphMinX_raw = glyphMinX,
            glyphMinY_raw = glyphMinY,
            glyphMaxY_raw = glyphMaxY,
            glyphRadius_raw = glyphRadiusRaw,
            features = features,
            edgeFixpoints = fixpoints,
            glyphDetectionOnThreshold = onThreshold,
            glyphDetectionOffThreshold = offThreshold,
            glyphDetectionSampleRadius = sampleRadius,
            glyphDetectionStableFrames = stableFrames,
        )
    }
    private fun JSONObject.reqInt(key: String): Int {
        require(has(key)) { "Pflichtfeld '$key' fehlt" }
        return getInt(key)
    }
    private fun JSONObject.reqString(key: String): String {
        require(has(key)) { "Pflichtfeld '$key' fehlt" }
        return getString(key)
    }
    private fun profileFile(ctx: Context): File {
        val dir = File(ctx.filesDir, "device_profile").also { it.mkdirs() }
        return File(dir, PROFILE_FILE)
    }
}
