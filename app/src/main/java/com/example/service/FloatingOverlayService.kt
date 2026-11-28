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
import com.example.browser.BrowserWebViewHolder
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
        const val ACTION_REGRANT = "com.example.service.ACTION_REGRANT"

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
    @Volatile private var isDestroyed = false
    private var autoTranslateJob: Job? = null
    private var isAutoTranslating = false

    @Volatile private var lastTranslatedFingerprint: Long? = null
    @Volatile private var isDialogueOverlayVisible = false

    override fun onCreate() {
        super.onCreate()
        instance = this
        isDestroyed = false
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

        observeSettingsChanges()
    }

    private fun observeSettingsChanges() {
        serviceScope.launch {
            try {
                settingsRepository.settings.collect { settings ->
                    floatingBallView?.let { ball ->
                        ball.updateSize(settings.floatingBallSizeDp)
                        ball.updateAlpha(settings.floatingBallAlpha)
                    }
                }
            } catch (e: CancellationException) {
            } catch (e: Exception) {
                Log.w(TAG, "observeSettingsChanges failed", e)
            }
        }
    }

    /**
     * Only keep boxes whose translation really differs from the original.
     * Boxes that failed to translate are left untouched on screen
     * (so the original text is never erased without a replacement).
     */
    private fun List<DialogueBox>.onlyReallyTranslated(): List<DialogueBox> = filter {
        it.translatedText.isNotBlank() &&
            !it.translatedText.trim().equals(it.originalText.trim(), ignoreCase = true)
    }

    @Suppress("DEPRECATION")
    private fun updateScreenMetrics() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // maximumWindowMetrics = the real display size, same as the screenshot
            val bounds = windowManager.maximumWindowMetrics.bounds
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
            }

            ACTION_FULL_TRANSLATE -> triggerFullTranslate()
            ACTION_TOGGLE_AUTO -> setAutoTranslate(!isAutoTranslating)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        isDestroyed = true
        instance = null
        autoTranslateJob?.cancel()
        serviceScope.cancel()

        removeFloatingMenu()
        removeAreaSelect()
        removeDialogueOverlay()

        floatingBallView?.let { view ->
            try {
                if (view.isAttachedToWindow) windowManager.removeView(view)
            } catch (e: Exception) {
                Log.w(TAG, "ball remove", e)
            }
            floatingBallView = null
        }

        releaseProjection()
    }

    fun translateBitmapFromExternal(bitmap: Bitmap) {
        val startTime = System.currentTimeMillis()
        hideBallTemporarily()
        isTranslating = true
        serviceScope.launch {
            try {
                delay(200)
                val settings = settingsRepository.settings.value
                val detected = withContext(Dispatchers.Default) {
                    detector.detectDialogueBoxes(bitmap, settings, null)
                }
                if (detected.isEmpty()) {
                    if (!isDialogueOverlayVisible) restoreBallIfHidden()
                    return@launch
                }
                val translated = withContext(Dispatchers.IO) {
                    translationManager.translateDialogues(detected, settings)
                }.onlyReallyTranslated()

                if (translated.isEmpty()) {
                    if (!isDialogueOverlayVisible) restoreBallIfHidden()
                    return@launch
                }

                val modifiedBitmap = applyMaskOrInpaint(bitmap, translated, settings)
                showDialogueOverlay(translated, modifiedBitmap)
                AnalyticsTracker.trackFeatureSuccess(
                    "translate_page",
                    System.currentTimeMillis() - startTime,
                    "${translated.size} boxes"
                )
            } catch (e: Exception) {
                Log.e(TAG, "external translate failed", e)
                AnalyticsTracker.trackError("translate_page", e)
                if (!isDialogueOverlayVisible) restoreBallIfHidden()
            } finally {
                isTranslating = false
            }
        }
    }

    fun dismissOverlayThenTranslate(bitmap: Bitmap) {
        removeDialogueOverlay()
        translateBitmapFromExternal(bitmap)
    }

    fun translateFullPage(bitmap: Bitmap) {
        val startTime = System.currentTimeMillis()
        hideBallTemporarily()
        isTranslating = true
        updateNotification("Translating full page...")

        serviceScope.launch {
            try {
                val settings = settingsRepository.settings.value
                val detected = withContext(Dispatchers.Default) {
                    detector.detectDialogueBoxes(bitmap, settings, null)
                }

                if (detected.isEmpty()) {
                    showBallToast("No text detected on full page")
                    bitmap.recycle()
                    if (!isDialogueOverlayVisible) restoreBallIfHidden()
                    return@launch
                }

                updateNotification("Translating ${detected.size} dialogues...")

                val translated = withContext(Dispatchers.IO) {
                    translationManager.translateDialogues(detected, settings)
                }.onlyReallyTranslated()

                if (translated.isEmpty()) {
                    showBallToast("Nothing to translate on this page")
                    try { bitmap.recycle() } catch (_: Exception) {}
                    if (!isDialogueOverlayVisible) restoreBallIfHidden()
                    return@launch
                }

                updateNotification("Inpainting...")

                val modifiedBitmap = applyMaskOrInpaint(bitmap, translated, settings).also { inpainted ->
                    if (inpainted !== bitmap) bitmap.recycle()
                }

                showDialogueOverlay(translated, modifiedBitmap, isFullPage = true)

                AnalyticsTracker.trackFeatureSuccess(
                    "translate_full_page",
                    System.currentTimeMillis() - startTime,
                    "${translated.size} dialogues"
                )
            } catch (e: CancellationException) {
                try { bitmap.recycle() } catch (_: Exception) {}
            } catch (e: Exception) {
                Log.e(TAG, "translateFullPage failed", e)
                AnalyticsTracker.trackError("translateFullPage", e)
                showBallToast("Full page failed: ${e.message}")
                try { bitmap.recycle() } catch (_: Exception) {}
                if (!isDialogueOverlayVisible) restoreBallIfHidden()
            } finally {
                isTranslating = false
            }
        }
    }

    fun updateFullPageProgress(current: Int, total: Int) {
        updateNotification("Capturing page $current/$total")
    }

    fun isCaptureAlive(): Boolean = isProjectionAlive

    override fun onBind(intent: Intent?): IBinder? = null

    private fun initMediaProjection(resultCode: Int, data: Intent) {
        if (isProjectionAlive && mediaProjection != null) return
        try {
            startForegroundServiceNotification()
            releaseProjection()

            val projection = mediaProjectionManager?.getMediaProjection(resultCode, data)
            if (projection == null) return
            mediaProjection = projection

            val cb = object : MediaProjection.Callback() {
                override fun onStop() {
                    Log.w(TAG, "MediaProjection onStop — projection dead")
                    isProjectionAlive = false
                    releaseProjection()
                    mainHandler.post {
                        floatingBallView?.setCaptureActive(false)
                        showBallToast("Screen capture stopped. Tap ball to reconnect.")
                        updateNotification("Screen capture unavailable")
                    }
                }
            }
            mediaProjectionCallback = cb
            projection.registerCallback(cb, Handler(Looper.getMainLooper()))

            updateScreenMetrics()
            val reader = ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 2)
            imageReader = reader

            virtualDisplay = projection.createVirtualDisplay(
                "ManhwaScreenCapture", screenWidth, screenHeight, screenDensity,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, null
            )

            try { virtualDisplay?.resize(screenWidth, screenHeight, screenDensity) } catch (_: Exception) {}

            isProjectionAlive = virtualDisplay != null && imageReader != null
            if (isProjectionAlive) {
                mainHandler.post {
                    floatingBallView?.setCaptureActive(true)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "initMediaProjection failed", e)
            isProjectionAlive = false
        }
    }

    private fun releaseProjection() {
        try { virtualDisplay?.release() } catch (_: Exception) {}
        virtualDisplay = null
        try { imageReader?.close() } catch (_: Exception) {}
        imageReader = null
        mediaProjectionCallback?.let {
            try { mediaProjection?.unregisterCallback(it) } catch (_: Exception) {}
        }
        mediaProjectionCallback = null
        try { mediaProjection?.stop() } catch (_: Exception) {}
        mediaProjection = null
        isProjectionAlive = false
    }

    private suspend fun captureScreen(): Bitmap? = withContext(Dispatchers.Default) {
        val mediaBitmap = captureViaMediaProjection()
        if (mediaBitmap != null) return@withContext mediaBitmap
        delay(300)
        val retry = captureViaMediaProjection()
        if (retry != null) return@withContext retry
        null
    }

    private suspend fun captureViaMediaProjection(): Bitmap? = withContext(Dispatchers.Default) {
        val reader = imageReader
        if (reader == null || !isProjectionAlive) return@withContext null

        val deadline = System.currentTimeMillis() + FRAME_WAIT_TIMEOUT_MS
        var image: android.media.Image? = null
        try { image = reader.acquireLatestImage() } catch (_: Exception) {}

        if (image == null) {
            while (System.currentTimeMillis() < deadline) {
                image = try { reader.acquireLatestImage() } catch (_: Exception) { null }
                if (image != null) break
                Thread.sleep(50)
            }
        }

        if (image == null) return@withContext null

        var bitmap: Bitmap? = null
        try {
            // Use the image's OWN size so the bitmap always matches the real frame
            val w = image.width
            val h = image.height
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowPadding = plane.rowStride - pixelStride * w

            val padded = Bitmap.createBitmap(
                w + rowPadding / pixelStride, h, Bitmap.Config.ARGB_8888
            )
            padded.copyPixelsFromBuffer(buffer)

            bitmap = if (rowPadding > 0) {
                val cropped = Bitmap.createBitmap(padded, 0, 0, w, h)
                padded.recycle()
                cropped
            } else padded
        } catch (e: Exception) {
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
                sum += (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
            }
            val avg = sum / 256
            var hash = 0L
            for (i in 0 until 64) {
                val p = pixels[i]
                val brightness = (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
                if (brightness > avg) hash = hash or (1L shl i)
            }
            hash
        } catch (e: Exception) {
            System.nanoTime()
        } finally {
            try { small?.recycle() } catch (_: Exception) {}
        }
    }

    private fun isSameScreenAsLastTranslated(fingerprint: Long): Boolean {
        val last = lastTranslatedFingerprint ?: return false
        return java.lang.Long.bitCount(last xor fingerprint) <= FINGERPRINT_SIMILARITY_THRESHOLD
    }

    private fun showFloatingBall() {
        if (floatingBallView != null) return
        val s = settingsRepository.settings.value

        val ball = FloatingBallView(
            context = this,
            windowManager = windowManager,
            onBallClick = {
                if (!isProjectionAlive) {
                    showBallToast("Restarting screen capture...")
                    val restartIntent = Intent(this, MainActivity::class.java).apply {
                        action = ACTION_REGRANT
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    }
                    startActivity(restartIntent)
                } else {
                    toggleFloatingMenu()
                }
            },
            onPositionChanged = { x, y -> settingsRepository.setFloatingBallPosition(x, y) }
        )
        ball.wmLayoutParams.x = s.floatingBallX
        ball.wmLayoutParams.y = s.floatingBallY
        ball.updateSize(s.floatingBallSizeDp)
        ball.updateAlpha(s.floatingBallAlpha)
        ball.setCaptureActive(isProjectionAlive)

        try {
            windowManager.addView(ball, ball.wmLayoutParams)
            floatingBallView = ball
        } catch (e: Exception) {
            Log.e(TAG, "addView ball failed", e)
        }
    }

    private fun hideBallTemporarily() {
        floatingBallView?.let { view ->
            try {
                if (view.isAttachedToWindow) windowManager.removeView(view)
            } catch (e: Exception) {
                Log.w(TAG, "ball hide failed", e)
            }
            floatingBallView = null
        }
    }

    private fun restoreBallIfHidden() {
        if (!isDestroyed && floatingBallView == null) showFloatingBall()
    }

    private fun toggleFloatingMenu() {
        if (floatingMenuView != null) { removeFloatingMenu(); return }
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
        menu.positionNear(ball.wmLayoutParams.x, ball.wmLayoutParams.y, screenWidth, screenHeight)

        try {
            windowManager.addView(menu, menu.layoutParams)
            floatingMenuView = menu
        } catch (e: Exception) {
            Log.e(TAG, "addView menu failed", e)
        }
    }

    private fun removeFloatingMenu() {
        floatingMenuView?.let { view ->
            try { if (view.isAttachedToWindow) windowManager.removeView(view) } catch (_: Exception) {}
            floatingMenuView = null
        }
    }

    fun triggerFullTranslate() {
        removeFloatingMenu()

        if (!isProjectionAlive) {
            showBallToast("Screen capture not ready.")
            return
        }
        if (isTranslating) return
        isTranslating = true

        hideBallTemporarily()
        updateNotification("Translating full screen...")

        serviceScope.launch {
            try {
                delay(500)
                val bitmap = captureScreen()
                if (bitmap == null) {
                    showBallToast("Capture failed.")
                    return@launch
                }
                processAndDisplayTranslation(bitmap, null, forceTranslate = true)
                updateNotification("Translated screen")
            } catch (e: CancellationException) {
            } catch (e: Exception) {
                showBallToast("Translate error")
            } finally {
                isTranslating = false
                if (!isDialogueOverlayVisible) restoreBallIfHidden()
            }
        }
    }

    private fun triggerAreaSelect() {
        removeFloatingMenu()
        if (areaSelectionView != null) return
        if (!isProjectionAlive) { showBallToast("Screen capture not ready."); return }
        hideBallTemporarily()

        val areaView = AreaSelectionOverlayView(
            context = this,
            onAreaConfirmed = { rect ->
                removeAreaSelect()
                if (isTranslating) return@AreaSelectionOverlayView
                isTranslating = true

                serviceScope.launch {
                    try {
                        delay(500)
                        val bitmap = captureScreen()
                        if (bitmap == null) showBallToast("Capture failed.")
                        else processAndDisplayTranslation(bitmap, rect, forceTranslate = true)
                    } catch (e: CancellationException) {
                    } catch (e: Exception) {
                        showBallToast("Translate error: ${e.message}")
                    } finally {
                        isTranslating = false
                        if (!isDialogueOverlayVisible) restoreBallIfHidden()
                    }
                }
            },
            onDismiss = { removeAreaSelect(); restoreBallIfHidden() }
        )

        try {
            windowManager.addView(areaView, areaView.layoutParams)
            areaSelectionView = areaView
        } catch (e: Exception) { restoreBallIfHidden() }
    }

    private fun removeAreaSelect() {
        areaSelectionView?.let { view ->
            try { if (view.isAttachedToWindow) windowManager.removeView(view) } catch (_: Exception) {}
            areaSelectionView = null
        }
    }

    private fun setAutoTranslate(enabled: Boolean) {
        isAutoTranslating = enabled
        settingsRepository.setAutoTranslate(enabled)
        updateNotification(if (enabled) "Auto-Translate Active" else "Ready to translate")
        floatingMenuView?.setAutoTranslateState(enabled)

        autoTranslateJob?.cancel()
        if (!enabled) { lastTranslatedFingerprint = null; return }
        if (!isProjectionAlive) { showBallToast("Screen capture not ready."); isAutoTranslating = false; return }

        val delayMs = settingsRepository.settings.value.autoTranslateDelayMs
        autoTranslateJob = serviceScope.launch {
            var consecutiveFailures = 0
            val maxFailures = 5
            while (isActive) {
                try {
                    delay(delayMs)
                    if (isTranslating || isDialogueOverlayVisible) continue
                    isTranslating = true
                    try {
                        if (!isDialogueOverlayVisible) hideBallTemporarily()
                        delay(500)
                        val bitmap = captureScreen()
                        if (bitmap == null) {
                            consecutiveFailures++
                            if (consecutiveFailures >= maxFailures) {
                                showBallToast("Auto-translate stopped: capture failing")
                                isAutoTranslating = false
                                settingsRepository.setAutoTranslate(false)
                                floatingMenuView?.setAutoTranslateState(false)
                                break
                            }
                            continue
                        }
                        consecutiveFailures = 0
                        val fp = withContext(Dispatchers.Default) { computeFingerprint(bitmap) }
                        // if (isSameScreenAsLastTranslated(fp)) continue
                        processAndDisplayTranslation(bitmap, null, forceTranslate = false)
                        lastTranslatedFingerprint = fp
                    } finally {
                        isTranslating = false
                        if (!isDialogueOverlayVisible) restoreBallIfHidden()
                    }
                } catch (e: CancellationException) { break }
                catch (e: Exception) {
                    consecutiveFailures++
                    if (consecutiveFailures >= maxFailures) {
                        isAutoTranslating = false
                        settingsRepository.setAutoTranslate(false)
                        break
                    }
                }
            }
        }
    }

    /** Screen-space bounds of the in-app browser's WebView, or null if it is not visible. */
    private fun webViewCropRect(): Rect? {
        return try {
            val wv = BrowserWebViewHolder.peek() ?: return null
            if (!wv.isAttachedToWindow || !wv.isShown) return null
            val loc = IntArray(2)
            wv.getLocationOnScreen(loc)
            val r = Rect(
                loc[0].coerceIn(0, screenWidth),
                loc[1].coerceIn(0, screenHeight),
                (loc[0] + wv.width).coerceIn(0, screenWidth),
                (loc[1] + wv.height).coerceIn(0, screenHeight)
            )
            if (r.width() > 100 && r.height() > 100) r else null
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun processAndDisplayTranslation(
        bitmap: Bitmap, cropRect: Rect?, forceTranslate: Boolean
    ): List<DialogueBox> {
        val settings = settingsRepository.settings.value
        // If the in-app browser is on screen, only scan the page area
        // (skips tabs, address bar, bottom bar and floating buttons).
        val effectiveCrop = cropRect ?: webViewCropRect()
        val detected = withContext(Dispatchers.Default) {
            detector.detectDialogueBoxes(bitmap, settings, effectiveCrop)
        }
        if (detected.isEmpty()) return emptyList()

        val translated = withContext(Dispatchers.IO) {
            translationManager.translateDialogues(detected, settings)
        }.onlyReallyTranslated()

        if (translated.isEmpty()) return emptyList()

        val modifiedBitmap = applyMaskOrInpaint(bitmap, translated, settings)

        showDialogueOverlay(translated, modifiedBitmap)

        if (forceTranslate) {
            lastTranslatedFingerprint = withContext(Dispatchers.Default) {
                computeFingerprint(bitmap)
            }
        }
        vibrateBriefly()
        return translated
    }

    private fun showDialogueOverlay(
        dialogues: List<DialogueBox>,
        modifiedBitmap: Bitmap? = null,
        isFullPage: Boolean = false
    ) {
        hideBallTemporarily()
        isDialogueOverlayVisible = true

        if (dialogueOverlayView != null) {
            try {
                if (dialogueOverlayView!!.isAttachedToWindow) windowManager.removeView(dialogueOverlayView)
            } catch (_: Exception) {}
            dialogueOverlayView = null
        }

        val overlay = DialogueOverlayView(
            context = this,
            dialogues = dialogues,
            onDismiss = { removeDialogueOverlay() },
            backgroundBitmap = modifiedBitmap,
            isFullPage = isFullPage,
            targetLanguageCode = settingsRepository.settings.value.targetLanguage.code
        )
        try {
            windowManager.addView(overlay, overlay.layoutParams)
            dialogueOverlayView = overlay
            floatingBallView?.visibility = android.view.View.GONE
        } catch (e: Exception) {
            Log.e(TAG, "addView overlay failed", e)
            isDialogueOverlayVisible = false
            restoreBallIfHidden()
        }
    }

    private fun removeDialogueOverlay() {
        dialogueOverlayView?.let { view ->
            try { if (view.isAttachedToWindow) windowManager.removeView(view) } catch (_: Exception) {}
            dialogueOverlayView = null
        }
        floatingBallView?.visibility = android.view.View.VISIBLE
        isDialogueOverlayVisible = false

        mainHandler.postDelayed({
            if (!isDestroyed && !isDialogueOverlayVisible) restoreBallIfHidden()
        }, POST_OVERLAY_SETTLE_MS)
    }

    private fun startForegroundServiceNotification() {
        val notification = buildNotification("Manhwa Translator Active", isAutoTranslating)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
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
        val stopIntent = Intent(this, FloatingOverlayService::class.java).apply { action = ACTION_STOP }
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
                CHANNEL_ID, "Manhwa Floating Translator", NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Foreground service notification"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun vibrateBriefly() {
        try {
            val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createOneShot(30, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION") vibrator?.vibrate(30)
            }
        } catch (_: Exception) {}
    }

    private fun applyMaskOrInpaint(bitmap: Bitmap, translated: List<DialogueBox>, settings: com.example.model.UserSettings): Bitmap {
        val rects = translated.map { it.rect }
        if (rects.isEmpty()) return bitmap
        return if (settings.maskOriginalText) {
            inpaintingManager.inpaintMultiple(bitmap, rects)
        } else {
            val output = bitmap.copy(Bitmap.Config.ARGB_8888, true)
            val canvas = android.graphics.Canvas(output)
            val paint = android.graphics.Paint()
            for (d in translated) {
                paint.color = d.backgroundColor
                canvas.drawRect(d.rect, paint)
            }
            output
        }
    }

    private fun showBallToast(msg: String) {
        mainHandler.post {
            try { Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show() } catch (_: Exception) {}
        }
    }
}