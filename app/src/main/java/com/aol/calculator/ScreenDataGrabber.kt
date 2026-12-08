package com.aol.calculator

import android.content.Context
import android.os.Build
import android.view.WindowManager
import java.io.File

object ScreenDataGrabber {
    @Volatile var lastBitmapW:  Int = -1
    @Volatile var lastBitmapH:  Int = -1
    @Volatile var lastOverlayW: Int = -1
    @Volatile var lastOverlayH: Int = -1
    fun updateFromService(bitmapW: Int, bitmapH: Int, overlayW: Int, overlayH: Int) {
        lastBitmapW  = bitmapW;  lastBitmapH  = bitmapH
        lastOverlayW = overlayW; lastOverlayH = overlayH
    }
    fun grab(ctx: Context): String = buildString {
        appendLine("=== GlyphOverlay Screen Data ===")
        appendLine("Timestamp  : ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())}")
        appendLine("Device     : ${Build.MANUFACTURER} ${Build.MODEL}  (SDK ${Build.VERSION.SDK_INT})")
        appendLine()
        val dm = ctx.resources.displayMetrics
        appendLine("[Display Metrics]")
        appendLine("  densityDpi    : ${dm.densityDpi}")
        appendLine("  density       : ${dm.density}")
        appendLine("  scaledDensity : ${dm.scaledDensity}")
        appendLine("  widthPixels   : ${dm.widthPixels}")
        appendLine("  heightPixels  : ${dm.heightPixels}")
        appendLine()
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val cur = wm.currentWindowMetrics
            val max = wm.maximumWindowMetrics
            appendLine("[Window Metrics  (API 30+)]")
            appendLine("  currentWindowMetrics.bounds  : ${cur.bounds}")
            appendLine("  maximumWindowMetrics.bounds  : ${max.bounds}")
            appendLine("  realSizePx                   : ${max.bounds.width()}x${max.bounds.height()}")
            appendLine()
            val insets = cur.windowInsets
            val statusI  = insets.getInsets(android.view.WindowInsets.Type.statusBars())
            val navI     = insets.getInsets(android.view.WindowInsets.Type.navigationBars())
            val cutoutI  = insets.getInsets(android.view.WindowInsets.Type.displayCutout())
            appendLine("[Window Insets  (API 30+)]")
            appendLine("  statusBars      : top=${statusI.top}  bottom=${statusI.bottom}  left=${statusI.left}  right=${statusI.right}")
            appendLine("  navigationBars  : top=${navI.top}  bottom=${navI.bottom}  left=${navI.left}  right=${navI.right}")
            appendLine("  displayCutout   : top=${cutoutI.top}  bottom=${cutoutI.bottom}  left=${cutoutI.left}  right=${cutoutI.right}")
        } else {
            @Suppress("DEPRECATION")
            val realSize = android.graphics.Point().also { wm.defaultDisplay.getRealSize(it) }
            appendLine("[Window Metrics  (pre-API-30 fallback)]")
            appendLine("  realSizePx  : ${realSize.x}x${realSize.y}")
            appendLine("  NOTE: currentWindowMetrics / maximumWindowMetrics require API 30+")
        }
        appendLine()
        appendLine("[OverlayService Frame Data]")
        appendLine("  screenshotBitmap : ${if (lastBitmapW < 0) "not yet captured" else "${lastBitmapW}x${lastBitmapH}"}")
        appendLine("  overlayView      : ${if (lastOverlayW < 0) "not yet measured" else "${lastOverlayW}x${lastOverlayH}"}")
        if (lastBitmapW < 0) appendLine("  (start the overlay and trigger a detection to populate these values)")
    }
    fun saveToFile(ctx: Context): File {
        val file = File(ctx.cacheDir, "screen_data.txt")
        file.writeText(grab(ctx))
        CrashLogger.event(ctx, "Screen data snapshot saved")
        return file
    }
}
