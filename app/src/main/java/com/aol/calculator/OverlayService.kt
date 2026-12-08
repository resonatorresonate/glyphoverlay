package com.aol.calculator
import com.aol.calculator.config.AppIdentity
import com.aol.calculator.config.DeviceConfig
import com.aol.calculator.config.DeviceProfileStore
import com.aol.calculator.config.PackageGate

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.graphics.Bitmap
import android.os.*
import android.util.Log
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*

class OverlayService : Service() {

    companion object {
        const val CHANNEL_ID              = "GlyphOverlayChannel"
        const val NOTIF_ID                = 1
        const val TAG                     = "GlyphOverlay"
        const val PHASE_LOG_MIN_INTERVAL_MS = 300L
    }

    private val closeReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) { stopSelf() }
    }

    private var mediaProjection: MediaProjection? = null
    private var imageReader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reuseBitmap: Bitmap? = null
    private lateinit var windowManager: WindowManager
    private var overlayView: OverlayView? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var detector: Detector? = null
    private var deviceConfig: DeviceConfig? = null

    private var screenWidth  = 0
    private var screenHeight = 0
    private var screenDpi    = 0
    private lateinit var detectionThread: HandlerThread
    private lateinit var detectionHandler: Handler
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var lastState: IngressState = IngressState.Inactive
    @Volatile private var overlayShown = false

    private var sequenceHandled = false
    private var currentSequenceDisplayAllowed = true
    private var lastPhaseLogMs   = 0L
    private var frameCount       = 0
    private var brightFrameCount = 0
    private var blackFrameCount  = 0
    private var debugShotsTaken          = 0
    private var debugSessionStartedAtMs  = 0L

    private val serviceScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var diagJob: Job? = null

    private val mediaProjectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            Log.d(TAG, "MediaProjection.onStop()")
            CrashLogger.warning(this@OverlayService, "MediaProjection stopped")
            if (GlyphSettings.getPromptCaptureRestart(this@OverlayService)) {
                GlyphSettings.setScreenCaptureStopped(this@OverlayService, true)
            }
            mainHandler.post {
                hideOverlay(); overlayView?.hide(); overlayShown = false
                releaseCapture()
                stopSelf()
            }
        }
    }
    override fun onCreate() {
        super.onCreate()
        CrashLogger.event(this, "OverlayService created")
        GlyphSettings.setOverlayServiceRunning(this, true)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
        detectionThread = HandlerThread("GlyphDetection").also { it.start() }
        detectionHandler = Handler(detectionThread.looper)
        DebugScreenshotStore.clearSession(this)
        if (PlatformCapabilities.supportsReceiverExportFlags()) {
            registerReceiver(closeReceiver, IntentFilter(AppIdentity.actionClose(packageName)), Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(closeReceiver, IntentFilter(AppIdentity.actionClose(packageName)))
        }
        if (PlatformCapabilities.supportsMediaProjectionForegroundServiceType()) {
            startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, buildNotification())
        }
        if (GlyphA11yBridge.isAvailable(this)) A11yWatchdog.start(this)
        BrainCheckStore.preload(this)
        diagJob = serviceScope.launch {
            while (isActive) {
                delay(10_000)
                Log.d(TAG, "DIAG: frames=$frameCount bright=$brightFrameCount black=$blackFrameCount state=${detector?.state}")
                if (GlyphA11yBridge.isAvailable(this@OverlayService)) A11yWatchdog.poll(this@OverlayService)
            }
        }
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (PackageGate.mustRename(this)) {
            CrashLogger.warning(this, "Package gate active — overlay refused to start")
            stopSelf()
            return START_NOT_STICKY
        }
        val resultCode = intent?.getIntExtra("resultCode", -1)
            ?: run { stopSelf(); return START_NOT_STICKY }
        CrashLogger.event(this, "OverlayService start command received")
        val data: Intent? = if (PlatformCapabilities.supportsTypedParcelableExtras())
            intent.getParcelableExtra("data", Intent::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra("data")
        if (data == null) { stopSelf(); return START_NOT_STICKY }
        if (PlatformCapabilities.supportsCurrentWindowMetrics()) {
            val wm = windowManager.currentWindowMetrics
            screenWidth = wm.bounds.width(); screenHeight = wm.bounds.height()
        } else {
            val dm = resources.displayMetrics
            screenWidth = dm.widthPixels; screenHeight = dm.heightPixels
        }
        screenDpi = resources.displayMetrics.densityDpi
        Log.d(TAG, "Screen: ${screenWidth}x${screenHeight} dpi=$screenDpi")
        CrashLogger.event(this, "Screen detected: ${screenWidth}x${screenHeight} dpi=$screenDpi")

        val loadedProfile = DeviceProfileStore.load(this)
        if (loadedProfile == null) {
            val reason = if (DeviceProfileStore.hasProfile(this))
                "Device profile file is invalid" else "No device profile loaded"
            Log.w(TAG, "$reason — refusing to start overlay")
            CrashLogger.warning(this, "$reason — overlay not started")
            stopSelf()
            return START_NOT_STICKY
        }
        deviceConfig = loadedProfile
        val cfg = loadedProfile
        Log.d(TAG, "Config: ${cfg.name}")
        CrashLogger.event(this, "DeviceConfig selected: ${cfg.name} (file)")
        if (cfg.screenWidth != screenWidth || cfg.screenHeight != screenHeight) {
            CrashLogger.warning(this, "Profile '${cfg.name}' is calibrated for ${cfg.screenWidth}x${cfg.screenHeight} but screen is ${screenWidth}x${screenHeight} — coordinates are absolute, recalibrate")
        }
        detector = Detector(deviceConfig!!).also { det ->
            det.onGlyphLearned = { pos, name, origin ->
                CrashLogger.event(this, "Glyph learned: slot $pos = $name ($origin)")
            }
            det.onRowRejected = { detail -> CrashLogger.warning(this, detail) }
        }
        addOverlayView()
        GlyphSettings.setScreenCaptureStopped(this, false)
        startCapture(resultCode, data)
        return START_NOT_STICKY
    }
    override fun onDestroy() {
        GlyphSettings.setOverlayServiceRunning(this, false)
        A11yWatchdog.stop(this)
        CrashLogger.event(this, "OverlayService destroyed")
        diagJob?.cancel(); serviceScope.cancel()
        runCatching { unregisterReceiver(closeReceiver) }
        releaseCapture()
        if (::detectionThread.isInitialized) detectionThread.quitSafely()
        IngressPresence.reset()
        overlayView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        overlayView = null
        detector = null
        super.onDestroy()
    }
    override fun onBind(intent: Intent?) = null

    private fun stopCapture() {
        runCatching { imageReader?.setOnImageAvailableListener(null, null) }
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { mediaProjection?.unregisterCallback(mediaProjectionCallback) }
        runCatching { mediaProjection?.stop() }
        mediaProjection = null
        runCatching { imageReader?.close() }
        imageReader = null
        reuseBitmap = null
    }

    private fun releaseCapture() {
        if (::detectionHandler.isInitialized) detectionHandler.post { stopCapture() }
        else stopCapture()
    }
    private fun startCapture(resultCode: Int, data: Intent) {
        releaseCapture()
        val mpManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = mpManager.getMediaProjection(resultCode, data) ?: run {
            CrashLogger.warning(this, "getMediaProjection returned null — no capture running")
            return
        }
        projection.registerCallback(mediaProjectionCallback, mainHandler)
        mediaProjection = projection
        val reader = ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        reader.setOnImageAvailableListener({ r ->
            val image: Image? = try { r.acquireLatestImage() } catch (_: Exception) { null }
            if (image != null) { try { processImage(image) } finally { image.close() } }
        }, detectionHandler)

        virtualDisplay = projection.createVirtualDisplay(
            "GlyphCapture", screenWidth, screenHeight, screenDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface, null, null
        )
        Log.d(TAG, "Capture started on detectionThread")
        CrashLogger.event(this, "Screen capture virtual display created")
    }
    private fun processImage(image: Image) {
        val bitmap = imageToBitmap(image) ?: return
        ScreenDataGrabber.updateFromService(bitmap.width, bitmap.height, overlayView?.width ?: -1, overlayView?.height ?: -1)
        frameCount++
        val centerPx = bitmap.getPixel(screenWidth / 2, screenHeight / 2)
        val brt = (Color.red(centerPx) + Color.green(centerPx) + Color.blue(centerPx)) / 3
        if (brt > 10) brightFrameCount++ else blackFrameCount++
        val det = detector ?: return
        det.detect(bitmap)
        val state = det.state
        if (state.isActive || frameCount % 300 == 0)
            Log.d(TAG, "F#$frameCount brt=$brt state=$state nodes=${det.debugNodes} bits=${det.debugBitset.toString(2)}")
        maybeSaveDebugScreenshot(bitmap, det, state, brt)

        val sequence = det.getGlyphSequence()
        mainHandler.post { handleStateChange(state, sequence) }
    }
    private fun maybeSaveDebugScreenshot(bitmap: Bitmap, det: Detector, state: IngressState, centerBrightness: Int) {
        if (!DebugScreenshotStore.isEnabled(this)) return
        if (!state.isActive) { debugShotsTaken = 0; return }
        if (debugShotsTaken >= 3) return
        val now = SystemClock.elapsedRealtime()
        if (debugShotsTaken == 0) debugSessionStartedAtMs = now
        else if (now - debugSessionStartedAtMs < debugShotsTaken * 1_000L) return
        val cfg = deviceConfig ?: return
        val stateLabel = when {
            state.isInput  -> "input_${state.getPos()}of${state.getTotal()}"
            state.isOutput -> "output_${state.getPos()}of${state.getTotal()}"
            else           -> "active"
        }
        DebugScreenshotStore.saveDetectionSnapshot(
            context = this, source = bitmap, config = cfg,
            stateLabel = stateLabel, bitset = det.debugBitset, frameCount = frameCount,
            detail = "shot=${debugShotsTaken} t+${now - debugSessionStartedAtMs}ms brt=$centerBrightness nodes=${det.debugNodes} bits=${det.debugBitset.toString(2)}",
            shotIndex = debugShotsTaken,
        )
        debugShotsTaken++
    }
    private fun handleStateChange(state: IngressState, sequence: List<GlyphData.Glyph?>) {
        val cfg = deviceConfig ?: return
        if (state != lastState && state.isActive &&
            !IngressPresence.isIngressVisible(this)) {
            Log.d(TAG, "Ingress not in foreground (${IngressPresence.source(this)}) — hiding overlay")
            CrashLogger.warning(
                this,
                "Overlay hidden: Ingress not in foreground via ${IngressPresence.source(this)} (state=$state)"
            )
            hideOverlay(); overlayView?.hide()
            overlayShown = false
            lastState = IngressState.Inactive
            return
        }
        if (state != lastState && state.isActive) {
            val nowMs = SystemClock.elapsedRealtime()
            if (nowMs - lastPhaseLogMs >= PHASE_LOG_MIN_INTERVAL_MS) {
                lastPhaseLogMs = nowMs
                CrashLogger.event(
                    this,
                    "Phase: ${if (state.isOutput) "OUTPUT" else "INPUT"} pos=${state.getPos()}/${state.getTotal()}"
                )
            }
        }
        if (state.isInput) {
            val inp = state as IngressState.Input
            if (!sequenceHandled) {
                handleInputPhase(cfg, sequence, inp)
            }
            if (currentSequenceDisplayAllowed) {
                overlayView?.setGlyphData(cfg, sequence, inp.inPos)
                if (!overlayShown) {
                    showOverlay()
                    overlayShown = true
                }
            } else if (overlayShown) {
                Log.d(TAG, "Brain-Check: overlay display skipped for this sequence")
                hideOverlay(); overlayView?.hide()
                overlayShown = false
            }
        } else if (state.isOutput) {
            sequenceHandled = false
            if (currentSequenceDisplayAllowed) {
                overlayView?.setGlyphData(cfg, sequence, -1)
                if (!overlayShown) {
                    showOverlay()
                    overlayShown = true
                }
            } else if (overlayShown) {
                hideOverlay(); overlayView?.hide()
                overlayShown = false
            }
        } else {
            if (overlayShown) {
                hideOverlay()
                overlayShown = false
            }
            overlayView?.hide()
        }
        lastState = state
    }
    private fun handleInputPhase(
        cfg: DeviceConfig,
        sequence: List<GlyphData.Glyph?>,
        inp: IngressState.Input,
    ) {
        if (sequence.none { it != null }) return
        sequenceHandled = true
        Log.d(TAG, "INPUT sequence: ${sequence.map { it?.name ?: "_" }}")
        CrashLogger.event(
            this,
            "Input sequence detected: ${sequence.map { it?.name ?: "_" }} pos=${inp.inPos}"
        )
        val names = sequence.filterNotNull().map { it.name }
        if (names.size == inp.inTotal) {
            AppIconManager.updateIcon(this)
        }
        currentSequenceDisplayAllowed = !BrainCheckCoordinator.decideDisplaySkip(
            this@OverlayService, sequence, inp.inTotal
        )
        if (!currentSequenceDisplayAllowed) {
            Log.d(TAG, "Brain-Check: overlay display skipped for this sequence")
        }
        if (GlyphA11yBridge.isEnabled(this@OverlayService)) {
            val skipDraw = BrainCheckCoordinator.decideA11ySkip(
                this@OverlayService, sequence, inp.inTotal
            )
            if (skipDraw) {
                Log.d(TAG, "Brain-Check: automatic drawing skipped for this sequence")
            } else {

                val completedNames = SequenceDB.complete(
                    sequence.map { it?.name }, inp.inTotal
                )
                val submitted = completedNames.mapNotNull { name ->
                    name?.let { n ->
                        GlyphData.glyphs.firstOrNull { it.name.equals(n, ignoreCase = true) }
                    }
                }
                if (submitted.size != inp.inTotal) {
                    CrashLogger.warning(
                        this,
                        "A11y submit incomplete: ${sequence.map { it?.name ?: "_" }} → ${submitted.map { it.name }}"
                    )
                }
                GlyphA11yBridge.submitGlyphs(this@OverlayService, cfg, submitted)
                Log.d(TAG, "Submitted ${submitted.size} glyph(s) to GlyphA11y bridge")
            }
        } else {
            Log.d(TAG, "Automatic drawing disabled or unavailable; overlay only")
        }
    }
    private fun overlayFlags(): Int =
        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
    private fun addOverlayView() {
        if (overlayView != null) return
        val view = OverlayView(this)
        val type = if (PlatformCapabilities.supportsApplicationOverlayWindowType())
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, type,
            overlayFlags(),
            PixelFormat.TRANSLUCENT
        ).also {
            it.alpha = 0f
            if (PlatformCapabilities.supportsDisplayCutoutMode())
                it.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        overlayParams = params
        windowManager.addView(view, params)
        overlayView = view
        CrashLogger.event(this, "Overlay window added (no FLAG_SECURE)")
        view.post {
            ScreenDataGrabber.updateFromService(-1, -1, view.width, view.height)
        }
    }
    private fun showOverlay() {
        val p = overlayParams ?: return
        val flags = overlayFlags()
        if (p.alpha == 1f && p.flags == flags) return
        p.alpha = 1f
        p.flags = flags
        try { windowManager.updateViewLayout(overlayView, p) } catch (_: Exception) {}
    }

    private fun hideOverlay() {
        val p = overlayParams ?: return
        if (p.alpha == 0f) return; p.alpha = 0f
        try { windowManager.updateViewLayout(overlayView, p) } catch (_: Exception) {}
    }
    private fun imageToBitmap(image: Image): Bitmap? {
        return try {
            val planes = image.planes; val buffer = planes[0].buffer
            val pStride = planes[0].pixelStride; val rStride = planes[0].rowStride
            val paddedW = screenWidth + (rStride - pStride * screenWidth) / pStride
            val bmp = reuseBitmap?.takeIf { it.width == paddedW && it.height == screenHeight && !it.isRecycled }
                ?: Bitmap.createBitmap(paddedW, screenHeight, Bitmap.Config.ARGB_8888).also { reuseBitmap = it }
            bmp.copyPixelsFromBuffer(buffer)
            if (paddedW != screenWidth) Bitmap.createBitmap(bmp, 0, 0, screenWidth, screenHeight) else bmp
        } catch (e: Exception) { Log.e(TAG, "imageToBitmap: ${e.message}"); null }
    }
    private fun createNotificationChannel() {
        if (PlatformCapabilities.supportsNotificationChannels()) {
            val ch = NotificationChannel(CHANNEL_ID, getString(R.string.notif_channel_overlay), NotificationManager.IMPORTANCE_LOW)
                .also { it.setShowBadge(false) }
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }
    private fun buildNotification(): Notification {
        val closePi = PendingIntent.getBroadcast(
            this, 0, Intent(AppIdentity.actionClose(packageName)).setPackage(packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val restartCapturePi = PendingIntent.getActivity(
            this, 1,
            Intent(this, MainActivity::class.java).apply {
                action = AppIdentity.actionScreenCapture(packageName)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notif_overlay_title))
            .setContentText(getString(R.string.notif_overlay_text))
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_camera, getString(R.string.notif_action_restart_capture), restartCapturePi)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.notif_action_close), closePi)
            .build()
    }
}
