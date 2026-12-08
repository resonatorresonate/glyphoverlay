package com.aol.calculator
import com.aol.calculator.config.DeviceConfig

import android.content.Context
import android.graphics.*
import android.view.View

class OverlayView(context: Context) : View(context) {

    private var config: DeviceConfig? = null
    private var glyphSequence: List<GlyphData.Glyph?> = emptyList()
    private var currentGlyphIndex = -1

    private val glyphPaintCore = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val glyphPaintMid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val glyphPaintOuter = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val nodePaintCore = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val glyphPaintSmall = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(220, 255, 255, 255); strokeWidth = 2.5f
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val nodePaintSmall = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(220, 255, 255, 255); style = Paint.Style.FILL
    }

    private val matrix = Matrix()

    private fun applySettings() {
        val c = GlyphSettings.getColor(context)
        val t = GlyphSettings.getThickness(context)
        val mini = GlyphSettings.resolveMiniColor(GlyphSettings.getMiniGlyphColor(context))
        val core  = GlyphSettings.resolveColor(c)
        val glow  = GlyphSettings.resolveGlowColor(c)
        val stroke = GlyphSettings.resolveStroke(t)
        glyphPaintCore.color       = core
        glyphPaintCore.strokeWidth = stroke
        glyphPaintMid.color        = Color.argb(120, Color.red(glow), Color.green(glow), Color.blue(glow))
        glyphPaintMid.strokeWidth  = stroke * 4f
        glyphPaintOuter.color      = Color.argb(50, Color.red(glow), Color.green(glow), Color.blue(glow))
        glyphPaintOuter.strokeWidth = stroke * 9f
        nodePaintCore.color        = core
        glyphPaintSmall.color = mini
        nodePaintSmall.color = mini
    }

    fun setGlyphData(cfg: DeviceConfig, sequence: List<GlyphData.Glyph?>, startIndex: Int = -1): Int {
        val index = if (startIndex in sequence.indices && sequence[startIndex] != null) startIndex else -1
        val changed = config !== cfg || glyphSequence != sequence || currentGlyphIndex != index
        applySettings()
        config = cfg
        glyphSequence = sequence
        currentGlyphIndex = index
        if (changed) postInvalidateOnAnimation()
        return index
    }
    fun updateCurrentIndex(index: Int) {
        if (index != currentGlyphIndex) {
            currentGlyphIndex = index
            postInvalidateOnAnimation()
        }
    }
    fun hide() {
        if (glyphSequence.isEmpty() && currentGlyphIndex == -1) return
        glyphSequence = emptyList()
        currentGlyphIndex = -1
        invalidate()
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cfg = config ?: return
        if (glyphSequence.isEmpty()) return
        val currentGlyph = glyphSequence.getOrNull(currentGlyphIndex)
        if (currentGlyph != null && GlyphSettings.getOverlayGlyph(context)) {
            drawGlyphOnNodes(canvas, currentGlyph, cfg, 1f)
        }

        if (GlyphSettings.getMiniGlyphs(context)) {
            drawSequenceInSlots(canvas, cfg)
        }
    }

    private fun nodeX(cfg: DeviceConfig, n: Int) = cfg.nodeX(n).toFloat()
    private fun nodeY(cfg: DeviceConfig, n: Int) = cfg.nodeY(n).toFloat()
    private fun drawGlyphOnNodes(canvas: Canvas, glyph: GlyphData.Glyph, cfg: DeviceConfig,
                                  progress: Float) {
        val seq = glyph.sequence
        if (seq.isEmpty()) return
        val path = buildPathOnNodes(seq, cfg, progress)
        canvas.drawPath(path, glyphPaintOuter)
        canvas.drawPath(path, glyphPaintMid)
        canvas.drawPath(path, glyphPaintCore)
        val totalSteps = seq.size - 1
        val stepsDrawn = (progress * totalSteps).toInt().coerceAtMost(totalSteps)
        val visited = (0..stepsDrawn).map { seq[it] }.toSet()
        val outerR = glyphPaintOuter.strokeWidth / 2f
        val midR   = glyphPaintMid.strokeWidth   / 2f
        val coreR  = glyphPaintCore.strokeWidth  / 2f
        for (n in visited) {
            val nx = nodeX(cfg, n); val ny = nodeY(cfg, n)
            nodePaintCore.color = glyphPaintOuter.color
            canvas.drawCircle(nx, ny, outerR, nodePaintCore)
            nodePaintCore.color = glyphPaintMid.color
            canvas.drawCircle(nx, ny, midR, nodePaintCore)
            nodePaintCore.color = GlyphSettings.resolveColor(GlyphSettings.getColor(context))
            canvas.drawCircle(nx, ny, maxOf(coreR, 8f), nodePaintCore)
        }
    }
    private fun buildPathOnNodes(seq: IntArray, cfg: DeviceConfig, progress: Float): Path {
        val path = Path()
        val totalSteps = seq.size - 1
        val stepsDrawn = progress * totalSteps
        val fullSteps  = stepsDrawn.toInt()
        val partial    = stepsDrawn - fullSteps
        path.moveTo(nodeX(cfg, seq[0]), nodeY(cfg, seq[0]))
        for (i in 0 until fullSteps.coerceAtMost(totalSteps)) {
            path.lineTo(nodeX(cfg, seq[i + 1]), nodeY(cfg, seq[i + 1]))
        }
        if (fullSteps < totalSteps && partial > 0f) {
            val ax = nodeX(cfg, seq[fullSteps]);   val ay = nodeY(cfg, seq[fullSteps])
            val bx = nodeX(cfg, seq[fullSteps+1]); val by = nodeY(cfg, seq[fullSteps+1])
            path.lineTo(ax + (bx - ax) * partial, ay + (by - ay) * partial)
        }
        return path
    }
    private fun drawSequenceInSlots(canvas: Canvas, cfg: DeviceConfig) {
        val total = glyphSequence.size
        val stepW = (cfg.stateMaxX - cfg.stateMinX).toFloat() / 8f
        val halfSize = stepW * 0.40f
        glyphSequence.forEachIndexed { i, glyph ->
            if (glyph == null) return@forEachIndexed
            val si = (5 - total) + i * 2
            val cx = cfg.stateMinX + stepW * si
            val cy = cfg.miniGlyphY.toFloat()
            val rect = RectF(cx - halfSize, cy - halfSize, cx + halfSize, cy + halfSize)
            drawGlyphInRect(canvas, glyph, rect, glyphPaintSmall, nodePaintSmall, 1f)
        }
    }
    private fun drawGlyphInRect(canvas: Canvas, glyph: GlyphData.Glyph, destRect: RectF,
                                 linePaint: Paint, dotPaint: Paint, progress: Float) {
        val seq = glyph.sequence
        if (seq.isEmpty()) return
        val raw = DeviceConfig.RAW_POSITIONS
        val totalSteps = seq.size - 1
        val stepsDrawn = progress * totalSteps
        val fullSteps  = stepsDrawn.toInt()
        val partial    = stepsDrawn - fullSteps
        fun rx(n: Int) = raw[n * 2]
        fun ry(n: Int) = raw[n * 2 + 1]
        val path = Path()
        path.moveTo(rx(seq[0]), ry(seq[0]))
        for (i in 0 until fullSteps.coerceAtMost(totalSteps)) {
            path.lineTo(rx(seq[i + 1]), ry(seq[i + 1]))
        }
        if (fullSteps < totalSteps && partial > 0f) {
            val ax = rx(seq[fullSteps]); val ay = ry(seq[fullSteps])
            val bx = rx(seq[fullSteps + 1]); val by = ry(seq[fullSteps + 1])
            path.lineTo(ax + (bx - ax) * partial, ay + (by - ay) * partial)
        }
        matrix.setRectToRect(RectF(0f, 0f, 1f, 1f), destRect, Matrix.ScaleToFit.FILL)
        path.transform(matrix)
        canvas.drawPath(path, linePaint)
        val dotR = (destRect.width() * 0.06f).coerceAtLeast(3f)
        for (n in (0..fullSteps.coerceAtMost(totalSteps)).map { seq[it] }.toSet()) {
            canvas.drawCircle(destRect.left + rx(n) * destRect.width(),
                              destRect.top  + ry(n) * destRect.height(), dotR, dotPaint)
        }
    }
}
