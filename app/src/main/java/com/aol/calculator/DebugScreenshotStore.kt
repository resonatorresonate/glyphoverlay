package com.aol.calculator

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Environment
import androidx.core.content.FileProvider
import com.aol.calculator.config.AppIdentity
import com.aol.calculator.config.DeviceConfig
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread
import kotlin.math.max
import kotlin.math.min

object DebugScreenshotStore {
    private const val DIR_NAME  = "debug_screenshots"
    private const val ZIP_NAME  = "glyphoverlay_debug_screenshots.zip"
    private const val SHOT_COUNT = 3
    fun isAvailable(): Boolean = BuildConfig.DEBUG || BuildConfig.FEATURE_DEV_TOOLS
    fun isEnabled(context: Context): Boolean =
        isAvailable() && GlyphSettings.isDebugScreenshotsEnabled(context)
    fun clearSession(context: Context) {
        clear(context)
    }

    fun clear(context: Context): Int {
        val dir = screenshotDir(context)
        dir.mkdirs()
        val files = dir.listFiles()?.filter { it.isFile } ?: emptyList()
        files.forEach { runCatching { it.delete() } }
        CrashLogger.event(context, "Debug screenshot session cleared: ${files.size} file(s)")
        return files.size
    }
    fun saveDetectionSnapshot(
        context: Context,
        source: Bitmap,
        config: DeviceConfig,
        stateLabel: String,
        bitset: Int,
        frameCount: Int,
        detail: String,
        shotIndex: Int,
    ) {
        if (!isEnabled(context)) return
        val idx = shotIndex.coerceIn(0, SHOT_COUNT - 1)
        val sourceCopy = try {
            source.copy(Bitmap.Config.ARGB_8888, true)
        } catch (t: Throwable) {
            CrashLogger.warning(context, "Debug screenshot copy failed: ${t.message}")
            return
        }
        thread(name = "GlyphDebugScreenshotWriter") {
            try {
                val dir = screenshotDir(context)
                dir.mkdirs()
                val safeState = stateLabel.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                val annotatedFull = annotateFrame(
                    bitmap = sourceCopy.copy(Bitmap.Config.ARGB_8888, true),
                    config = config,
                    stateLabel = stateLabel,
                    bitset = bitset,
                    frameCount = frameCount,
                    detail = detail,
                    offsetX = 0, offsetY = 0,
                    cropLabel = "FULL shot$idx",
                )
                writePng(File(dir, "session_shot_${idx}_full.png"), annotatedFull)
                val annotatedGlyph = createAnnotatedGlyphCrop(
                    sourceCopy, config, stateLabel, bitset, frameCount, detail, idx,
                )
                writePng(File(dir, "session_shot_${idx}_glyph.png"), annotatedGlyph)
                CrashLogger.event(context, "Debug shot $idx saved: $safeState frame=$frameCount")
            } catch (t: Throwable) {
                CrashLogger.warning(context, "Debug screenshot save failed: ${t.message}")
            } finally {
                runCatching { sourceCopy.recycle() }
            }
        }
    }

    fun exportZip(context: Context): File? {
        val dir = screenshotDir(context)
        val files = dir.listFiles()
            ?.filter { it.isFile && it.extension.equals("png", ignoreCase = true) }
            ?.sortedBy { it.name }
            ?: emptyList()
        if (files.isEmpty()) return null
        val zipFile = File(context.cacheDir, ZIP_NAME)
        if (zipFile.exists()) zipFile.delete()
        ZipOutputStream(FileOutputStream(zipFile)).use { zip ->
            files.forEach { file ->
                zip.putNextEntry(ZipEntry(file.name))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
            val logText = CrashLogger.read(context)
            if (logText.isNotBlank()) {
                zip.putNextEntry(ZipEntry("crash_event_log.txt"))
                zip.write(logText.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            val screenData = ScreenDataGrabber.grab(context)
            zip.putNextEntry(ZipEntry("screen_data.txt"))
            zip.write(screenData.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        CrashLogger.event(context, "Debug ZIP exported: ${files.size} file(s)")
        return zipFile
    }
    fun shareUri(context: Context, file: File) =
        FileProvider.getUriForFile(context, AppIdentity.fileProviderAuthority(context), file)
    private fun screenshotDir(context: Context): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
            ?: File(context.filesDir, "pictures")
        return File(base, DIR_NAME)
    }
    private fun createAnnotatedGlyphCrop(
        source: Bitmap,
        config: DeviceConfig,
        stateLabel: String,
        bitset: Int,
        frameCount: Int,
        detail: String,
        shotIndex: Int,
    ): Bitmap {
        val margin = max(140, config.glyphRadius * 4)
        val rect = Rect(
            (config.glyphMinX - margin).coerceAtLeast(0),
            (min(config.stateActiveY, config.glyphMinY) - margin).coerceAtLeast(0),
            (config.glyphMaxX + margin).coerceAtMost(source.width),
            (config.glyphMaxY + margin).coerceAtMost(source.height),
        )
        val crop = Bitmap.createBitmap(
            source, rect.left, rect.top,
            rect.width().coerceAtLeast(1), rect.height().coerceAtLeast(1),
        ).copy(Bitmap.Config.ARGB_8888, true)
        return annotateFrame(
            crop, config, stateLabel, bitset, frameCount, detail,
            rect.left, rect.top, "GLYPH_CROP shot$shotIndex",
        )
    }
    private fun annotateFrame(
        bitmap: Bitmap,
        config: DeviceConfig,
        stateLabel: String,
        bitset: Int,
        frameCount: Int,
        detail: String,
        offsetX: Int,
        offsetY: Int,
        cropLabel: String,
    ): Bitmap {
        val canvas = Canvas(bitmap)
        val textSize = max(18f, bitmap.width / 48f)
        val smallSize = max(13f, textSize * 0.62f)
        val stroke = max(2.0f, bitmap.width / 430f)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = stroke
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; this.textSize = textSize
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val smallText = Paint(textPaint).apply { this.textSize = smallSize }
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(195, 0, 0, 0); style = Paint.Style.FILL
        }
        fun tx(x: Int): Float = (x - offsetX).toFloat()
        fun ty(y: Int): Float = (y - offsetY).toFloat()
        fun inside(x: Float, y: Float) = x >= 0f && y >= 0f && x <= bitmap.width.toFloat() && y <= bitmap.height.toFloat()
        fun brightness(pixel: Int) = (Color.red(pixel) + Color.green(pixel) + Color.blue(pixel)) / 3
        fun sampleSafe(x: Int, y: Int): Int? {
            val sx = x.coerceIn(0, bitmap.width + offsetX - 1) - offsetX
            val sy = y.coerceIn(0, bitmap.height + offsetY - 1) - offsetY
            if (sx !in 0 until bitmap.width || sy !in 0 until bitmap.height) return null
            return bitmap.getPixel(sx, sy)
        }
        fun avgNodeBrightness(node: Int): Int {
            val cx = config.nodeX(node); val cy = config.nodeY(node)
            val r = config.glyphDetectionSampleRadius.coerceAtLeast(0)
            var sum = 0; var count = 0
            for (dy in -r..r) for (dx in -r..r) {
                val p = sampleSafe(cx + dx, cy + dy) ?: continue
                sum += brightness(p); count++
            }
            return if (count == 0) 0 else sum / count
        }
        fun hLine(y: Int, color: Int, label: String) {
            val yy = ty(y)
            if (yy < 0f || yy > bitmap.height.toFloat()) return
            strokePaint.color = color; strokePaint.strokeWidth = stroke
            canvas.drawLine(0f, yy, bitmap.width.toFloat(), yy, strokePaint)
            smallText.color = color
            canvas.drawText("$label=$y", 6f, (yy - 7f).coerceIn(smallSize + 4f, bitmap.height - 8f), smallText)
        }
        fun vLine(x: Int, color: Int, label: String) {
            val xx = tx(x)
            if (xx < 0f || xx > bitmap.width.toFloat()) return
            strokePaint.color = color; strokePaint.strokeWidth = stroke
            canvas.drawLine(xx, 0f, xx, bitmap.height.toFloat(), strokePaint)
            smallText.color = color
            canvas.drawText("$label=$x", (xx + 5f).coerceIn(4f, bitmap.width - 160f), bitmap.height - 12f, smallText)
        }

        val slotActiveB = IntArray(9)
        val slotStateB  = IntArray(9)
        for (i in 0..8) {
            val rawX = (config.stateMaxX * i / 8f + config.stateMinX * (8 - i) / 8f).toInt()
            slotActiveB[i] = sampleSafe(rawX, config.stateActiveY)?.let { brightness(it) } ?: 0
            slotStateB[i]  = sampleSafe(rawX, config.stateY)?.let { brightness(it) } ?: 0
        }
        val nodeB = IntArray(DeviceConfig.NODE_COUNT) { avgNodeBrightness(it) }
        val header = listOf(
            "F#$frameCount [$cropLabel] ${config.name} state=$stateLabel",
            "stateY=${config.stateY} activeY=${config.stateActiveY} inputY=${config.stateInputY} glyphY=${config.glyphMinY}-${config.glyphMaxY}",
            "bits=${bitset.toString(2).padStart(DeviceConfig.NODE_COUNT, '0')} nodes=${Integer.bitCount(bitset)} on>=${config.glyphDetectionOnThreshold} off<=${config.glyphDetectionOffThreshold} sampleR=${config.glyphDetectionSampleRadius}",
            detail.take(130),
        )
        val headerHeight = ((textSize + 7f) * header.size + 16f).toInt().coerceAtMost(bitmap.height / 3)
        canvas.drawRect(0f, 0f, bitmap.width.toFloat(), headerHeight.toFloat(), bgPaint)
        header.forEachIndexed { i, line ->
            canvas.drawText(line, 8f, 10f + (i + 1) * (textSize + 7f), textPaint)
        }
        hLine(config.stateY, Color.rgb(150, 150, 255), "stateY")
        hLine(config.stateActiveY, Color.YELLOW, "stateActiveY")
        hLine(config.stateInputY, Color.rgb(255, 145, 0), "stateInputY")
        vLine(config.stateMinX, Color.rgb(255, 70, 70), "stateMinX")
        vLine(config.stateMaxX, Color.rgb(255, 70, 70), "stateMaxX")
        for (i in 0..8) {
            val rawX = config.stateMaxX * i / 8f + config.stateMinX * (8 - i) / 8f
            val x = rawX - offsetX.toFloat()
            val activeY = (config.stateActiveY - offsetY).toFloat()
            val stateY  = (config.stateY - offsetY).toFloat()
            val activeB = slotActiveB[i]
            val stateB  = slotStateB[i]
            strokePaint.color = Color.MAGENTA; strokePaint.strokeWidth = stroke * 1.2f
            if (inside(x, activeY)) {
                canvas.drawCircle(x, activeY, max(7f, stroke * 2.5f), strokePaint)
                smallText.color = Color.MAGENTA
                canvas.drawText("$i:${activeB}/${stateB}", x + 5f, activeY - 7f, smallText)
            }
            fillPaint.color = Color.argb(220, 150, 150, 255)
            if (inside(x, stateY)) canvas.drawCircle(x, stateY, max(4f, stroke * 1.6f), fillPaint)
        }
        strokePaint.color = Color.CYAN; strokePaint.strokeWidth = stroke * 1.4f
        canvas.drawRect(tx(config.glyphMinX), ty(config.glyphMinY), tx(config.glyphMaxX), ty(config.glyphMaxY), strokePaint)
        val nodeNames = listOf("UL", "LL", "MUL", "MLL", "TOP", "CTR", "BOT", "MUR", "MLR", "UR", "LR")
        for (i in 0 until DeviceConfig.NODE_COUNT) {
            val x = tx(config.nodeX(i)); val y = ty(config.nodeY(i))
            if (x < -config.glyphRadius || y < -config.glyphRadius ||
                x > bitmap.width + config.glyphRadius || y > bitmap.height + config.glyphRadius) continue
            val isOn = (bitset and (1 shl i)) != 0
            val avg = nodeB[i]
            val color = if (isOn) Color.WHITE else Color.rgb(0, 255, 0)
            strokePaint.color = color; strokePaint.strokeWidth = stroke * 1.6f
            canvas.drawCircle(x, y, config.glyphRadius.toFloat(), strokePaint)

            strokePaint.color = Color.MAGENTA; strokePaint.strokeWidth = stroke
            canvas.drawCircle(x, y, config.glyphDetectionSampleRadius.coerceAtLeast(1).toFloat(), strokePaint)

            fillPaint.color = color
            canvas.drawCircle(x, y, max(4f, stroke * 2.2f), fillPaint)
            smallText.color = color
            val nodeName = nodeNames.getOrElse(i) { "N$i" }
            canvas.drawText("$nodeName($avg${if (isOn) ",ON" else ""})", x + config.glyphRadius + 6f, y - 6f, smallText)
        }
        strokePaint.color = Color.argb(230, 255, 70, 70); strokePaint.strokeWidth = stroke * 1.1f
        config.edgeFixpoints.forEach { e ->
            if (listOf(e.fromNode, e.toNode, e.viaFromNode, e.viaToNode).any { it !in 0 until DeviceConfig.NODE_COUNT }) return@forEach
            val ax = tx(config.nodeX(e.fromNode)); val ay = ty(config.nodeY(e.fromNode))
            val bx = tx(config.nodeX(e.toNode)); val by = ty(config.nodeY(e.toNode))
            val vx0 = config.nodeX(e.viaFromNode); val vy0 = config.nodeY(e.viaFromNode)
            val vx1 = config.nodeX(e.viaToNode); val vy1 = config.nodeY(e.viaToNode)
            val fx = tx((vx0 + (vx1 - vx0) * e.t).toInt())
            val fy = ty((vy0 + (vy1 - vy0) * e.t).toInt())
            canvas.drawLine(ax, ay, fx, fy, strokePaint)
            canvas.drawLine(fx, fy, bx, by, strokePaint)
            fillPaint.color = Color.rgb(255, 70, 70)
            canvas.drawCircle(fx, fy, max(5f, stroke * 2.2f), fillPaint)
            smallText.color = Color.rgb(255, 120, 120)
            canvas.drawText("${e.fromNode}->${e.toNode}", fx + 6f, fy - 5f, smallText)
        }
        val footerHeight = (smallSize * 3.2f).toInt().coerceAtLeast(54)
        val footerTop = (bitmap.height - footerHeight).coerceAtLeast(headerHeight + 2)
        canvas.drawRect(0f, footerTop.toFloat(), bitmap.width.toFloat(), bitmap.height.toFloat(), bgPaint)
        smallText.color = Color.WHITE
        canvas.drawText(
            "green/white=node + avg brightness | magenta=sample radius | cyan=glyph bounds | yellow/blue/orange=state scan",
            8f, footerTop + smallSize + 8f, smallText,
        )
        return bitmap
    }
    private fun writePng(file: File, bitmap: Bitmap) {
        FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        runCatching { bitmap.recycle() }
    }
}
