package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.SettingsRepository
import com.example.inpainting.InpaintingManager
import com.example.model.DialogueBox
import com.example.ocr.DialogueBoxDetector
import com.example.overlay.AreaSelectionOverlayView
import com.example.overlay.DialogueOverlayView
import com.example.analytics.AnalyticsTracker
import com.example.overlay.FloatingBallView
import com.example.overlay.FloatingMenuView
import com.example.translation.TranslationManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class FloatingOverlayService : Service() {

    companion object {
        private const val TAG = "FloatingOverlaySvc"
        @Volatile var instance: FloatingOverlayService? = null
        const val CHANNEL_ID = "manhwa_translator_overlay"
        const val NOTIFICATION_ID = 1001

        const val ACTION_START = "com.example.service.ACTION_START"
        const val ACTION_STOP = "com.example.service.ACTION_STOP"
        const val ACTION_FULL_TRANSLATE = "com.example.service.ACTION_FULL_TRANSLATE"
        const val ACTION_TOGGLE_AUTO = "com.example.service.ACTION_TOGGLE_AUTO"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        private const val FRAME_WAIT_TIMEOUT_MS = 3000L
        private const val FINGERPRINT_SIMILARITY_THRESHOLD = 6
        private const val POST_OVERLAY_SETTLE_MS = 350L

        fun start(context: Context, resultCode: Int = 0, resultData: Intent? = null) {
            val intent = Intent(context, FloatingOverlayService::class.java).apply {
                action = ACTION_START
                if (resultCode != 0 && resultData != null) {
                    putExtra(EXTRA_RESULT_CODE, resultCode)
                    putExtra(EXTRA_RESULT_DATA, resultData)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, FloatingOverlayService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var windowManager: WindowManager
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var detector: DialogueBoxDetector
    private lateinit var translationManager: TranslationManager
    private lateinit var inpaintingManager: InpaintingManager

    private var floatingBallView: FloatingBallView? = null
    private var floatingMenuView: FloatingMenuView? = null
    private var areaSelectionView: AreaSelectionOverlayView? = null
    private var dialogueOverlayView: DialogueOverlayView? = null

    private var mediaProjectionManager: MediaProjectionManager? = null
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var mediaProjectionCallback: MediaProjection.Callback? = null

    private var screenDensity = 0
    private var screenWidth = 1080
    private var screenHeight = 2400

    @Volatile private var isProjectionAlive = false
    @Volatile private var isTranslating = false
    private var autoTranslateJob: Job? = null
    private var isAutoTranslating = false

    @Volatile private var lastTranslatedFingerprint: Long? = null
    @Volatile private var isDialogueOverlayVisible = false

    override fun onCreate() {
        super.onCreate()
        instance = this
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        settingsRepository = SettingsRepository.getInstance(this)
        detector = DialogueBoxDetector()
        translationManager = TranslationManager(this)
        inpaintingManager = InpaintingManager(applicationContext)
        mediaProjectionManager =
            getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager

        updateScreenMetrics()
        createNotificationChannel()
        startForegroundServiceNotification()
    }

    @Suppress("DEPRECATION")
    private fun updateScreenMetrics() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val windowMetrics = windowManager.currentWindowMetrics
            val bounds = windowMetrics.bounds
            screenWidth = bounds.width()
            screenHeight = bounds.height()
            screenDensity = resources.configuration.densityDpi
        } else {
            val metrics = DisplayMetrics()
            windowManager.defaultDisplay.getRealMetrics(metrics)
            screenWidth = metrics.widthPixels
            screenHeight = metrics.heightPixels
            screenDensity = metrics.densityDpi
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START
        Log.d(TAG, "onStartCommand action=$action")

        when (action) {
            ACTION_STOP -> {
                AnalyticsTracker.trackOverlayStopped()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_START -> {
                val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
                @Suppress("DEPRECATION")
                val resultData = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    intent?.getParcelableExtra(EXTRA_RESULT_DATA)
                }

                startForegroundServiceNotification()

                if (resultCode != 0 && resultData != null) {
                    initMediaProjection(resultCode, resultData)
                } else {
                    Log.w(TAG, "No MediaProjection data. Capture will be unavailable.")
                }

                showFloatingBall()
                AnalyticsTracker.trackOverlayStarted()

                if (resultCode == 0 && resultData == null && intent == null) {
                    showBallToast("Reopen the app to grant screen-capture permission.")
                }
            }

            ACTION_FULL_TRANSLATE -> triggerFullTranslate()
            ACTION_TOGGLE_AUTO -> setAutoTranslate(!isAutoTranslating)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        instance = null
        autoTranslateJob?.cancel()
        serviceScope.cancel()

        removeFloatingMenu()
        removeAreaSelect()
        removeDialogueOverlay()

        floatingBallView?.let { view ->
            try {
                if (view.isAttachedToWindow) {
                    windowManager.removeView(view)
                }
            } catch (e: Exception) {
                Log.w(TAG, "ball remove", e)
                AnalyticsTracker.trackError("onDestroy", e)
            }
            floatingBallView = null
        }

        releaseProjection()
    }

    fun translateBitmapFromExternal(bitmap: Bitmap) {
        val startTime = System.currentTimeMillis()
        // Hide ball immediately so it doesn't show up during processing
        hideBallTemporarily()
        isTranslating = true
        serviceScope.launch {
            try {
                // Small delay to make sure ball is fully removed
                kotlinx.coroutines.delay(200)
                val settings = settingsRepository.settings.value
                val detected = withContext(Dispatchers.Default) {
                    detector.detectDialogueBoxes(bitmap, settings, null)
                }
                if (detected.isEmpty()) {
                    if (!isDialogueOverlayVisible) {
                        restoreBallIfHidden()
                    }
                    return@launch
                }
                val translated = withContext(Dispatchers.IO) {
                    translationManager.translateDialogues(detected, settings)
                }
                val rects = translated.map { it.rect }
                val modifiedBitmap = if (rects.isEmpty()) bitmap
                    else inpaintingManager.inpaintMultiple(bitmap, rects)
                showDialogueOverlay(translated, modifiedBitmap)
                AnalyticsTracker.trackFeatureSuccess(
                    "translate_page",
                    System.currentTimeMillis() - startTime,
                    "${translated.size} boxes"
                )
            } catch (e: Exception) {
                Log.e(TAG, "external translate failed", e)
                AnalyticsTracker.trackError("translate_page", e)
                if (!isDialogueOverlayVisible) {
                    restoreBallIfHidden()
                }
            } finally {
                isTranslating = false
            }
        }
    }

    fun dismissOverlayThenTranslate(bitmap: Bitmap) {
        removeDialogueOverlay()
        translateBitmapFromExternal(bitmap)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun initMediaProjection(resultCode: Int, data: Intent) {
        if (isProjectionAlive && mediaProjection != null) {
            Log.d(TAG, "MediaProjection is already active, skipping re-init")
            return
        }
        try {
            startForegroundServiceNotification()
            releaseProjection()

            val projection = mediaProjectionManager?.getMediaProjection(resultCode, data)
            if (projection == null) {
                Log.e(TAG, "getMediaProjection returned null")
                return
            }
            mediaProjection = projection

            val cb = object : MediaProjection.Callback() {
                override fun onStop() {
                    Log.w(TAG, "MediaProjection onStop — projection is now dead")
                    isProjectionAlive = false
                    releaseProjection()
                    mainHandler.post {
                        showBallToast("Screen capture stopped. Reopen the app to re-enable.")
                        updateNotification("Screen capture unavailable")
                    }
                }
            }
            mediaProjectionCallback = cb
            projection.registerCallback(cb, Handler(Looper.getMainLooper()))

            updateScreenMetrics()

            val reader = ImageReader.newInstance(
                screenWidth, screenHeight,
                PixelFormat.RGBA_8888,
                2
            )
            imageReader = reader

            virtualDisplay = projection.createVirtualDisplay(
                "ManhwaScreenCapture",
                screenWidth, screenHeight, screenDensity,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null, null
            )

            // Safely nudge the VirtualDisplay size if needed without illegal lockCanvas
            try {
                virtualDisplay?.resize(screenWidth, screenHeight, screenDensity)
            } catch (e: Exception) {
                Log.w(TAG, "VirtualDisplay resize nudge failed", e)
            }

            isProjectionAlive = virtualDisplay != null && imageReader != null
            Log.d(TAG, "MediaProjection ready: alive=$isProjectionAlive")
        } catch (e: Exception) {
            Log.e(TAG, "initMediaProjection failed", e)
            AnalyticsTracker.trackError("initMediaProjection", e)
            isProjectionAlive = false
        }
    }

    private fun releaseProjection() {
        try {
            virtualDisplay?.release()
        } catch (e: Exception) {
            Log.w(TAG, "vd release", e)
            AnalyticsTracker.trackError("releaseProjection", e)
        }
        virtualDisplay = null

        try {
            imageReader?.close()
        } catch (e: Exception) {
            Log.w(TAG, "ir close", e)
            AnalyticsTracker.trackError("releaseProjection", e)
        }
        imageReader = null

        mediaProjectionCallback?.let {
            try {
                mediaProjection?.unregisterCallback(it)
            } catch (e: Exception) {
                Log.w(TAG, "cb unreg", e)
                AnalyticsTracker.trackError("releaseProjection", e)
            }
        }
        mediaProjectionCallback = null

        try {
            mediaProjection?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "mp stop", e)
            AnalyticsTracker.trackError("releaseProjection", e)
        }
        mediaProjection = null
        isProjectionAlive = false
    }

    private suspend fun captureScreen(): Bitmap? = withContext(Dispatchers.Default) {
        // ---- Try MediaProjection first ----
        val mediaBitmap = captureViaMediaProjection()
        if (mediaBitmap != null) return@withContext mediaBitmap

        // ---- Fallback: Try again after a short delay ----
        Log.w(TAG, "MediaProjection capture failed, retrying after 300ms...")
        delay(300)
        val retryBitmap = captureViaMediaProjection()
        if (retryBitmap != null) return@withContext retryBitmap

        Log.e(TAG, "captureScreen: all attempts failed")
        null
    }

    private suspend fun captureViaMediaProjection(): Bitmap? = withContext(Dispatchers.Default) {
        val reader = imageReader
        if (reader == null || !isProjectionAlive) {
            Log.w(TAG, "captureViaMediaProjection: imageReader null or projection dead")
            return@withContext null
        }

        val deadline = System.currentTimeMillis() + FRAME_WAIT_TIMEOUT_MS
        var image: android.media.Image? = null

        // Try to acquire the latest available image immediately
        try {
            image = reader.acquireLatestImage()
        } catch (e: Exception) {
            AnalyticsTracker.trackError("captureViaMediaProjection", e)
        }

        // If no frame is immediately available, wait up to deadline for one to arrive
        if (image == null) {
            while (System.currentTimeMillis() < deadline) {
                image = try {
                    reader.acquireLatestImage()
                } catch (e: Exception) {
                    Log.e(TAG, "acquireLatestImage threw", e)
                    AnalyticsTracker.trackError("captureViaMediaProjection", e)
                    null
                }
                if (image != null) break
                Thread.sleep(50)
            }
        }

        if (image == null) {
            Log.w(TAG, "captureViaMediaProjection: no frame within timeout")
            return@withContext null
        }

        var bitmap: Bitmap? = null
        try {
            val planes = image.planes
            val buffer = planes[0].buffer
            val pixelStride = planes[0].pixelStride
            val rowStride = planes[0].rowStride
            val rowPadding = rowStride - pixelStride * screenWidth

            val padded = Bitmap.createBitmap(
                screenWidth + rowPadding / pixelStride,
                screenHeight,
                Bitmap.Config.ARGB_8888
            )
            padded.copyPixelsFromBuffer(buffer)

            bitmap = if (rowPadding > 0) {
                val cropped = Bitmap.createBitmap(padded, 0, 0, screenWidth, screenHeight)
                padded.recycle()
                cropped
            } else padded
        } catch (e: Exception) {
            Log.e(TAG, "captureViaMediaProjection copy failed", e)
            AnalyticsTracker.trackError("captureViaMediaProjection", e)
            bitmap?.recycle()
            bitmap = null
        } finally {
            try { image.close() } catch (_: Exception) {}
        }
        bitmap
    }

    private fun computeFingerprint(bitmap: Bitmap): Long {
        var small: Bitmap? = null
        return try {
            small = Bitmap.createScaledBitmap(bitmap, 16, 16, true)
            val pixels = IntArray(16 * 16)
            small.getPixels(pixels, 0, 16, 0, 0, 16, 16)

            var sum = 0L
            for (p in pixels) {
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                sum += (r * 299 + g * 587 + b * 114) / 1000
            }
            val avg = sum / 256

            var hash = 0L
            for (i in 0 until 64) {
                val p = pixels[i]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val brightness = (r * 299 + g * 587 + b * 114) / 1000
                if (brightness > avg) {
                    hash = hash or (1L shl i)
                }
            }
            hash
        } catch (e: Exception) {
            Log.w(TAG, "computeFingerprint failed", e)
            AnalyticsTracker.trackError("computeFingerprint", e)
            System.nanoTime()
        } finally {
            try {
                small?.recycle()
            } catch (_: Exception) {
            }
        }
    }

    private fun hammingDistance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    private fun isSameScreenAsLastTranslated(fingerprint: Long): Boolean {
        val last = lastTranslatedFingerprint ?: return false
        val dist = hammingDistance(last, fingerprint)
        Log.d(TAG, "Fingerprint dist=$dist (threshold=$FINGERPRINT_SIMILARITY_THRESHOLD)")
        return dist <= FINGERPRINT_SIMILARITY_THRESHOLD
    }

    private fun showFloatingBall() {
        if (floatingBallView != null) return
        val s = settingsRepository.settings.value

        val ball = FloatingBallView(
            context = this,
            windowManager = windowManager,
            onBallClick = { toggleFloatingMenu() },
            onPositionChanged = { x, y -> settingsRepository.setFloatingBallPosition(x, y) }
        )
        ball.layoutParams.x = s.floatingBallX
        ball.layoutParams.y = s.floatingBallY
        ball.alpha = s.floatingBallAlpha

        try {
            windowManager.addView(ball, ball.layoutParams)
            floatingBallView = ball
        } catch (e: Exception) {
            Log.e(TAG, "addView ball failed", e)
            AnalyticsTracker.trackError("showFloatingBall", e)
        }
    }

    private fun hideBallTemporarily() {
        floatingBallView?.let { view ->
            try {
                if (view.isAttachedToWindow) {
                    windowManager.removeView(view)
                }
            } catch (e: Exception) {
                Log.w(TAG, "ball hide failed", e)
                AnalyticsTracker.trackError("hideBallTemporarily", e)
            }
            floatingBallView = null
        }
    }

    private fun restoreBallIfHidden() {
        if (floatingBallView == null) {
            showFloatingBall()
        }
    }

    private fun toggleFloatingMenu() {
        if (floatingMenuView != null) {
            removeFloatingMenu()
            return
        }

        val ball = floatingBallView ?: return
        updateScreenMetrics()

        val menu = FloatingMenuView(
            context = this,
            onAutoTranslateToggle = { active -> setAutoTranslate(active) },
            onFullScreenTranslate = { triggerFullTranslate() },
            onAreaTranslate = { triggerAreaSelect() },
            onDismiss = { removeFloatingMenu() }
        )
        menu.setAutoTranslateState(isAutoTranslating)
        menu.positionNear(ball.layoutParams.x, ball.layoutParams.y, screenWidth, screenHeight)

        try {
            windowManager.addView(menu, menu.layoutParams)
            floatingMenuView = menu
        } catch (e: Exception) {
            Log.e(TAG, "addView menu failed", e)
            AnalyticsTracker.trackError("toggleFloatingMenu", e)
        }
    }

    private fun removeFloatingMenu() {
        floatingMenuView?.let { view ->
            try {
                if (view.isAttachedToWindow) {
                    windowManager.removeView(view)
                }
            } catch (e: Exception) {
                Log.w(TAG, "menu remove failed", e)
                AnalyticsTracker.trackError("removeFloatingMenu", e)
            }
            floatingMenuView = null
        }
    }

    /**
     * Manual "Translate Full Screen" — dedup skip karega (force translate).
     * Public so it can be called from the browser's "Translate Page" button.
     */
    fun triggerFullTranslate() {
        val startTime = System.currentTimeMillis()
        // Step 1: Remove menu FIRST
        removeFloatingMenu()

        if (!isProjectionAlive) {
            AnalyticsTracker.trackFeatureFail("full_translate", "projection_dead")
            showBallToast("Screen capture not ready.")
            return
        }
        if (isTranslating) return
        isTranslating = true

        // Step 2: Hide the ball
        hideBallTemporarily()
        updateNotification("Translating full screen...")

        serviceScope.launch {
            try {
                // Step 3: Wait for UI to actually disappear from screen
                kotlinx.coroutines.delay(500)

                // Step 4: Capture (screen is now clean)
                val bitmap = captureScreen()
                if (bitmap == null) {
                    AnalyticsTracker.trackFeatureFail("screen_capture", "no_frame")
                    showBallToast("Capture failed.")
                    return@launch
                }
                AnalyticsTracker.trackFeatureSuccess(
                    "screen_capture", 
                    System.currentTimeMillis() - startTime,
                    "${bitmap.width}x${bitmap.height}"
                )
                processAndDisplayTranslation(bitmap, null, forceTranslate = true)
                AnalyticsTracker.trackFeatureSuccess(
                    "full_translate",
                    System.currentTimeMillis() - startTime
                )
                updateNotification("Translated screen")
            } catch (e: CancellationException) {
                // Ignore
            } catch (e: Exception) {
                AnalyticsTracker.trackFeatureFail(
                    "full_translate",
                    e.message ?: "unknown",
                    System.currentTimeMillis() - startTime
                )
                showBallToast("Translate error")
            } finally {
                isTranslating = false
                if (!isDialogueOverlayVisible) {
                    restoreBallIfHidden()
                }
            }
        }
    }

    private fun triggerAreaSelect() {
        removeFloatingMenu()
        if (areaSelectionView != null) return

        if (!isProjectionAlive) {
            showBallToast("Screen capture not ready. Reopen the app.")
            return
        }

        // Hide ball while user selects area
        hideBallTemporarily()

        val areaView = AreaSelectionOverlayView(
            context = this,
            onAreaConfirmed = { rect ->
                removeAreaSelect()
                if (isTranslating) return@AreaSelectionOverlayView
                isTranslating = true

                serviceScope.launch {
                    try {
                        // Wait for area selection view to disappear
                        kotlinx.coroutines.delay(500)

                        val bitmap = captureScreen()
                        if (bitmap == null) {
                            showBallToast("Capture failed. Try scrolling first.")
                        } else {
                            val translated = processAndDisplayTranslation(bitmap, rect, forceTranslate = true)
                            AnalyticsTracker.trackAreaTranslate(translated.size)
                        }
                    } catch (e: CancellationException) {
                        // Ignore
                    } catch (e: Exception) {
                        Log.e(TAG, "area translate failed", e)
                        AnalyticsTracker.trackError("triggerAreaSelect", e)
                        showBallToast("Translate error: ${e.message}")
                    } finally {
                        isTranslating = false
                        if (!isDialogueOverlayVisible) {
                            restoreBallIfHidden()
                        }
                    }
                }
            },
            onDismiss = {
                removeAreaSelect()
                restoreBallIfHidden()
            }
        )

        try {
            windowManager.addView(areaView, areaView.layoutParams)
            areaSelectionView = areaView
        } catch (e: Exception) {
            Log.e(TAG, "addView area failed", e)
            restoreBallIfHidden()
        }
    }

    private fun removeAreaSelect() {
        areaSelectionView?.let { view ->
            try {
                if (view.isAttachedToWindow) {
                    windowManager.removeView(view)
                }
            } catch (e: Exception) {
                Log.w(TAG, "area remove failed", e)
                AnalyticsTracker.trackError("removeAreaSelect", e)
            }
            areaSelectionView = null
        }
    }

    private fun setAutoTranslate(enabled: Boolean) {
        isAutoTranslating = enabled
        settingsRepository.setAutoTranslate(enabled)
        AnalyticsTracker.trackAutoTranslateToggle(enabled)
        updateNotification(if (enabled) "Auto-Translate Active" else "Ready to translate")
        floatingMenuView?.setAutoTranslateState(enabled)

        autoTranslateJob?.cancel()
        if (!enabled) {
            lastTranslatedFingerprint = null
            return
        }

        if (!isProjectionAlive) {
            showBallToast("Screen capture not ready. Reopen the app.")
            isAutoTranslating = false
            return
        }

        val delayMs = settingsRepository.settings.value.autoTranslateDelayMs
        autoTranslateJob = serviceScope.launch {
            while (isActive) {
                try {
                    delay(delayMs)
                    if (isTranslating) continue
                    if (isDialogueOverlayVisible) continue
                    isTranslating = true
                    try {
                        // Hide ball before capture so it doesn't appear in screenshot
                        if (!isDialogueOverlayVisible) {
                            hideBallTemporarily()
                        }
                        // Wait for UI to actually disappear from the screen
                        kotlinx.coroutines.delay(500)
                        val bitmap = captureScreen() ?: continue

                        val fp = withContext(Dispatchers.Default) {
                            computeFingerprint(bitmap)
                        }
                        if (isSameScreenAsLastTranslated(fp)) {
                            Log.d(TAG, "Auto: same screen, skipping translation")
                            continue
                        }

                        processAndDisplayTranslation(bitmap, null, forceTranslate = false)
                        lastTranslatedFingerprint = fp
                    } finally {
                        isTranslating = false
                        if (!isDialogueOverlayVisible) {
                            restoreBallIfHidden()
                        }
                    }
                } catch (e: CancellationException) {
                    break
                } catch (e: Exception) {
                    Log.e(TAG, "auto translate iteration failed", e)
                    AnalyticsTracker.trackError("setAutoTranslate", e)
                }
            }
        }
    }

    private suspend fun processAndDisplayTranslation(
        bitmap: Bitmap,
        cropRect: Rect?,
        forceTranslate: Boolean
    ): List<DialogueBox> {
        val settings = settingsRepository.settings.value

        val detected = withContext(Dispatchers.Default) {
            detector.detectDialogueBoxes(bitmap, settings, cropRect)
        }
        Log.d(TAG, "Detected ${detected.size} boxes")
        if (detected.isEmpty()) {
            return emptyList()
        }

        val translated = withContext(Dispatchers.IO) {
            translationManager.translateDialogues(detected, settings)
        }
        Log.d(TAG, "Translated ${translated.size} boxes")

        val rects = translated.map { it.rect }
        val modifiedBitmap = if (rects.isEmpty()) bitmap
            else inpaintingManager.inpaintMultiple(bitmap, rects)

        showDialogueOverlay(translated, modifiedBitmap)

        if (forceTranslate) {
            lastTranslatedFingerprint = withContext(Dispatchers.Default) {
                computeFingerprint(bitmap)
            }
        }

        vibrateBriefly()
        return translated
    }

    private fun showDialogueOverlay(dialogues: List<DialogueBox>, modifiedBitmap: Bitmap? = null) {
        hideBallTemporarily()
        isDialogueOverlayVisible = true

        if (dialogueOverlayView != null) {
            dialogueOverlayView?.updateDialogues(dialogues, modifiedBitmap)
            floatingBallView?.visibility = android.view.View.GONE
            return
        }
        val overlay = DialogueOverlayView(
            context = this,
            dialogues = dialogues,
            onDismiss = { removeDialogueOverlay() },
            backgroundBitmap = modifiedBitmap
        )
        try {
            windowManager.addView(overlay, overlay.layoutParams)
            dialogueOverlayView = overlay
            floatingBallView?.visibility = android.view.View.GONE
        } catch (e: Exception) {
            Log.e(TAG, "addView overlay failed", e)
            AnalyticsTracker.trackError("showDialogueOverlay", e)
            isDialogueOverlayVisible = false
            restoreBallIfHidden()
        }
    }

    private fun removeDialogueOverlay() {
        dialogueOverlayView?.let { view ->
            try {
                if (view.isAttachedToWindow) {
                    windowManager.removeView(view)
                }
            } catch (e: Exception) {
                Log.w(TAG, "overlay remove failed", e)
                AnalyticsTracker.trackError("removeDialogueOverlay", e)
            }
            dialogueOverlayView = null
        }
        floatingBallView?.visibility = android.view.View.VISIBLE
        isDialogueOverlayVisible = false

        mainHandler.postDelayed({
            if (!isDialogueOverlayVisible) {
                restoreBallIfHidden()
            }
        }, POST_OVERLAY_SETTLE_MS)
    }

    private fun startForegroundServiceNotification() {
        val notification = buildNotification("Manhwa Translator Active", isAutoTranslating)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(statusText: String, autoActive: Boolean): Notification {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingLaunch = PendingIntent.getActivity(
            this, 0, launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val translateIntent = Intent(this, FloatingOverlayService::class.java).apply {
            action = ACTION_FULL_TRANSLATE
        }
        val pendingTranslate = PendingIntent.getService(
            this, 1, translateIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = Intent(this, FloatingOverlayService::class.java).apply {
            action = ACTION_STOP
        }
        val pendingStop = PendingIntent.getService(
            this, 2, stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val toggleAutoIntent = Intent(this, FloatingOverlayService::class.java).apply {
            action = ACTION_TOGGLE_AUTO
        }
        val pendingToggle = PendingIntent.getService(
            this, 3, toggleAutoIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val autoTitle = if (autoActive) "Auto: ON" else "Auto: OFF"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Manhwa Translator")
            .setContentText(statusText)
            .setSmallIcon(R.drawable.ic_floating_translate)
            .setContentIntent(pendingLaunch)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(R.drawable.ic_floating_translate, "Translate", pendingTranslate)
            .addAction(0, autoTitle, pendingToggle)
            .addAction(0, "Stop", pendingStop)
            .build()
    }

    private fun updateNotification(status: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(status, isAutoTranslating))
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Manhwa Floating Translator",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Foreground service notification for floating translator overlay"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun vibrateBriefly() {
        try {
            val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(
                    VibrationEffect.createOneShot(30, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(30)
            }
        } catch (e: Exception) {
            Log.w(TAG, "vibrate failed", e)
            AnalyticsTracker.trackError("vibrateBriefly", e)
        }
    }

    private fun showBallToast(msg: String) {
        Log.w(TAG, "user-visible: $msg")
        mainHandler.post {
            try {
                Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
            }
        }
    }
}