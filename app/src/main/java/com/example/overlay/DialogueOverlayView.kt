package com.example.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.text.StaticLayout
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.example.model.DialogueBox
import com.example.translation.FontSizeMatcher
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Paragraph-level translation overlay.
 * Each DialogueBox is one paragraph (several OCR lines merged). Translated text is wrapped
 * inside the box and the font size is fitted to it, capped by the original font size.
 */
@SuppressLint("ViewConstructor")
class DialogueOverlayView(
    context: Context,
    private var dialogues: List<DialogueBox>,
    private val onDismiss: () -> Unit,
    private var backgroundBitmap: Bitmap? = null,
    private val isFullPage: Boolean = false,
    private val targetLanguageCode: String = "en"
) : FrameLayout(context) {

    companion object {
        private const val SCROLL_SLOP_PX = 20f
        private const val MAX_TEXTURE_DIM = 2048
        private const val TAP_SLOP_DP = 6f
        private const val INNER_PAD_DP = 3f

        /** Stop growing the box once the font reaches this share of the original size. */
        private const val GOOD_ENOUGH_RATIO = 0.8f

        /** (horizontal, vertical) growth fractions tried in order. */
        private val GROW_STEPS = arrayOf(
            floatArrayOf(0f, 0f),
            floatArrayOf(0.08f, 0.20f),
            floatArrayOf(0.16f, 0.45f)
        )
    }

    val layoutParams: WindowManager.LayoutParams

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val showOriginalSet = mutableSetOf<String>()
    private val topBar: LinearLayout

    private var initialTouchY = 0f
    private var scrollOffset = 0f
    private var maxScrollOffset = 0f
    private var downTouchY = 0f
    private var downScrollOffset = 0f
    private var isScrollDragging = false

    private val loc = IntArray(2)
    private val screenSize: Pair<Int, Int> = realScreenSize(context)

    private val cachedBlocks = mutableMapOf<String, CachedBlock>()
    private var backgroundStrips: List<BitmapStrip> = emptyList()

    private data class BitmapStrip(val bitmap: Bitmap, val yOffset: Int, val owned: Boolean)

    private data class CachedBlock(
        val bgRect: RectF,
        val layout: StaticLayout,
        val textX: Float,
        val textY: Float
    )

    init {
        setWillNotDraw(false)

        val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        layoutParams = WindowManager.LayoutParams(
            screenSize.first,
            screenSize.second,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        topBar = if (isFullPage) buildFullPageTopBar(context) else buildRegularTopBar(context)

        val lp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            topMargin = (36 * context.resources.displayMetrics.density).toInt()
        }
        addView(topBar, lp)

        applyBackgroundBitmap(backgroundBitmap)
    }

    private fun realScreenSize(ctx: Context): Pair<Int, Int> {
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.maximumWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val m = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(m)
            m.widthPixels to m.heightPixels
        }
    }

    // ------------------------------------------------------------------
    // Top bars
    // ------------------------------------------------------------------

    private fun buildRegularTopBar(context: Context): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#D90f172a"))
            val pad = (8 * context.resources.displayMetrics.density).toInt()
            setPadding(pad * 2, pad, pad * 2, pad)

            val tvInfo = TextView(context).apply {
                text = "⚡ ${dialogues.size} (Scroll or tap outside to close)"
                setTextColor(Color.parseColor("#38bdf8"))
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
            }
            val padPx = (48 * context.resources.displayMetrics.density).toInt()
            val closeBtn = TextView(context).apply {
                text = "  ✕ Close  "
                setTextColor(Color.WHITE)
                textSize = 12f
                gravity = Gravity.CENTER
                minWidth = padPx
                minHeight = padPx
                setOnClickListener { onDismiss() }
            }
            addView(tvInfo)
            addView(closeBtn)
        }
    }

    private fun buildFullPageTopBar(context: Context): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#E60f172a"))
            val pad = (10 * context.resources.displayMetrics.density).toInt()
            val minTouchPx = (48 * context.resources.displayMetrics.density).toInt()
            setPadding(pad * 2, pad, pad * 2, pad)

            val tvInfo = TextView(context).apply {
                text = "📄 Full Page — ${dialogues.size} blocks"
                setTextColor(Color.parseColor("#38bdf8"))
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
            }
            val spacer = TextView(context).apply {
                text = "   "
                setTextColor(Color.WHITE)
                textSize = 12f
            }
            val closeBtn = TextView(context).apply {
                text = "  ✕  "
                setTextColor(Color.WHITE)
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                minWidth = minTouchPx
                minHeight = minTouchPx
                setBackgroundColor(Color.parseColor("#DC2626"))
                setPadding(pad, pad / 2, pad, pad / 2)
                setOnClickListener { onDismiss() }
            }
            addView(tvInfo)
            addView(spacer, LinearLayout.LayoutParams(0, 0, 1f))
            addView(closeBtn)
        }
    }

    // ------------------------------------------------------------------
    // Public API
    // ------------------------------------------------------------------

    fun updateDialogues(newDialogues: List<DialogueBox>, newBitmap: Bitmap? = null) {
        dialogues = newDialogues
        if (newBitmap != null) {
            val prevBmp = backgroundBitmap
            if (newBitmap !== prevBmp) {
                recycleStrips()
                if (prevBmp != null && !prevBmp.isRecycled) {
                    try { prevBmp.recycle() } catch (_: Throwable) {}
                }
            }
            backgroundBitmap = newBitmap
            applyBackgroundBitmap(newBitmap)
            recalcScrollBounds()
        }
        showOriginalSet.clear()
        cachedBlocks.clear()
        val tv = topBar.getChildAt(0) as? TextView
        tv?.text = if (isFullPage) "📄 Full Page — ${dialogues.size} blocks"
        else "⚡ ${dialogues.size} (Scroll or tap outside to close)"
        invalidate()
    }

    // ------------------------------------------------------------------
    // Background bitmap handling
    // ------------------------------------------------------------------

    private fun recycleStrips() {
        for (strip in backgroundStrips) {
            if (strip.owned && !strip.bitmap.isRecycled) {
                try { strip.bitmap.recycle() } catch (_: Throwable) {}
            }
        }
        backgroundStrips = emptyList()
    }

    fun releaseResources() {
        recycleStrips()
        val bmp = backgroundBitmap
        backgroundBitmap = null
        if (bmp != null && !bmp.isRecycled) {
            try { bmp.recycle() } catch (_: Throwable) {}
        }
        cachedBlocks.clear()
        showOriginalSet.clear()
    }

    private fun applyBackgroundBitmap(bmp: Bitmap?) {
        recycleStrips()

        if (bmp == null || bmp.isRecycled) return
        val w = bmp.width
        val h = bmp.height
        if (w <= 0 || h <= 0) return

        var source = bmp
        var sourceIsOwned = false

        if (w > MAX_TEXTURE_DIM) {
            val scale = MAX_TEXTURE_DIM.toFloat() / w
            val newH = (h * scale).toInt().coerceAtLeast(1)
            source = Bitmap.createScaledBitmap(bmp, MAX_TEXTURE_DIM, newH, true)
            sourceIsOwned = true
        }

        val srcW = source.width
        val srcH = source.height

        if (srcH <= MAX_TEXTURE_DIM) {
            backgroundStrips = listOf(BitmapStrip(source, 0, sourceIsOwned))
            return
        }

        val strips = mutableListOf<BitmapStrip>()
        var y = 0
        while (y < srcH) {
            val stripH = minOf(MAX_TEXTURE_DIM, srcH - y)
            val strip = Bitmap.createBitmap(source, 0, y, srcW, stripH)
            strips.add(BitmapStrip(strip, y, true))
            y += stripH
        }
        backgroundStrips = strips

        if (sourceIsOwned) {
            try { source.recycle() } catch (_: Throwable) {}
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        releaseResources()
    }

    private fun recalcScrollBounds() {
        if (!isFullPage) return
        val bmpHeight = backgroundBitmap?.takeIf { !it.isRecycled }?.height ?: 0
        val viewHeight = height.takeIf { it > 0 } ?: screenSize.second
        maxScrollOffset = (bmpHeight - viewHeight).coerceAtLeast(0).toFloat()
        if (scrollOffset > maxScrollOffset) scrollOffset = maxScrollOffset
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        recalcScrollBounds()
        cachedBlocks.clear()
    }

    // ------------------------------------------------------------------
    // Touch
    // ------------------------------------------------------------------

    private fun invalidateCacheFor(boxId: String) {
        cachedBlocks.keys.removeAll { it.startsWith("${boxId}_") }
    }

    /** View-local touch -> world coordinates (same space as DialogueBox.rect). */
    private fun worldX(viewX: Float): Float {
        getLocationOnScreen(loc)
        return viewX + loc[0]
    }

    private fun worldY(viewY: Float): Float {
        getLocationOnScreen(loc)
        return viewY + loc[1] + (if (isFullPage) scrollOffset else 0f)
    }

    private fun hitTest(x: Float, y: Float): DialogueBox? {
        val slop = TAP_SLOP_DP * context.resources.displayMetrics.density
        for (i in dialogues.indices.reversed()) {
            val r = dialogues[i].rect
            if (x >= r.left - slop && x <= r.right + slop &&
                y >= r.top - slop && y <= r.bottom + slop
            ) return dialogues[i]
        }
        return null
    }

    private fun toggleOriginal(box: DialogueBox) {
        if (!showOriginalSet.remove(box.id)) showOriginalSet.add(box.id)
        invalidateCacheFor(box.id)
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        return if (isFullPage) handleFullPageTouch(event) else handleRegularTouch(event)
    }

    private fun handleRegularTouch(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                initialTouchY = event.y
                hitTest(worldX(event.x), worldY(event.y))?.let { toggleOriginal(it) }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(event.y - initialTouchY) > 50f) onDismiss()
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (abs(event.y - initialTouchY) < 20f &&
                    hitTest(worldX(event.x), worldY(event.y)) == null
                ) onDismiss()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun handleFullPageTouch(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                downTouchY = event.y
                downScrollOffset = scrollOffset
                isScrollDragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = event.y - downTouchY
                if (!isScrollDragging && abs(dy) > SCROLL_SLOP_PX) isScrollDragging = true
                if (isScrollDragging) {
                    scrollOffset = (downScrollOffset - dy).coerceIn(0f, maxScrollOffset)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!isScrollDragging) {
                    hitTest(worldX(event.x), worldY(event.y))?.let { toggleOriginal(it) }
                }
                isScrollDragging = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    // ------------------------------------------------------------------
    // Drawing
    // ------------------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        // The overlay window may not start at screen (0,0) (status bar / cutout).
        // DialogueBox rects are in SCREEN space, so shift the canvas by the window origin.
        getLocationOnScreen(loc)
        canvas.save()
        canvas.translate(
            -loc[0].toFloat(),
            -loc[1].toFloat() - (if (isFullPage) scrollOffset else 0f)
        )
        drawBackgroundAndText(canvas)
        canvas.restore()
    }

    private fun drawBackgroundAndText(canvas: Canvas) {
        val viewH = height.takeIf { it > 0 } ?: screenSize.second
        val visibleTop = (if (isFullPage) scrollOffset else 0f) + loc[1]
        val visibleBottom = visibleTop + viewH

        for (strip in backgroundStrips) {
            if (strip.bitmap.isRecycled) continue
            val stripTop = strip.yOffset.toFloat()
            val stripBottom = stripTop + strip.bitmap.height
            if (stripBottom <= visibleTop || stripTop >= visibleBottom) continue
            canvas.drawBitmap(strip.bitmap, 0f, stripTop, null)
        }

        for (box in dialogues) {
            val r = box.rect
            val slack = r.height()
            if (r.bottom + slack < visibleTop || r.top - slack > visibleBottom) continue

            val showOriginal = showOriginalSet.contains(box.id)
            val key = "${box.id}_${showOriginal}_${box.translatedText.hashCode()}"
            val block = cachedBlocks[key] ?: buildBlock(box, showOriginal, key) ?: continue

            if (Color.alpha(box.backgroundColor) != 0) {
                bgPaint.color = box.backgroundColor
                val radius = min(box.cornerRadius, block.bgRect.height() / 2f)
                canvas.drawRoundRect(block.bgRect, radius, radius, bgPaint)
            }

            canvas.save()
            canvas.translate(block.textX, block.textY)
            block.layout.paint.color = box.effectiveTextColor
            block.layout.draw(canvas)
            canvas.restore()
        }
    }

    private fun grow(r: Rect, fx: Float, fy: Float, maxW: Int, maxH: Int): Rect {
        val dx = (r.width() * fx / 2f).toInt()
        val dy = (r.height() * fy / 2f).toInt()
        return Rect(
            max(0, r.left - dx),
            max(0, r.top - dy),
            min(maxW, r.right + dx),
            min(maxH, r.bottom + dy)
        )
    }

    private fun buildBlock(box: DialogueBox, showOriginal: Boolean, key: String): CachedBlock? {
        val density = context.resources.displayMetrics.density

        val raw = if (showOriginal) box.originalText
        else box.translatedText.ifBlank { box.originalText }
        val text = raw.replace(Regex("\\s*[\\r\\n]+\\s*"), " ").trim()
        if (text.isEmpty()) return null

        val base = box.rect
        if (base.width() <= 1 || base.height() <= 1) return null

        // Font size cap: original size, adjusted for the language pair
        val orig = if (box.originalFontSizePx > 0f) box.originalFontSizePx
        else FontSizeMatcher.estimateOriginalFontSizePx(base, box.originalText)
        val cap = if (showOriginal) orig
        else FontSizeMatcher.computeTargetFontSizePx(
            orig, box.detectedLanguage.code, targetLanguageCode
        )

        val bmp = backgroundBitmap?.takeIf { !it.isRecycled }
        val worldW = bmp?.width ?: screenSize.first
        val worldH = bmp?.height ?: screenSize.second
        val pad = INNER_PAD_DP * density

        var rect = base
        var fit: FontSizeMatcher.FitResult? = null
        for (step in GROW_STEPS) {
            rect = grow(base, step[0], step[1], worldW, worldH)
            val f = FontSizeMatcher.fitToBox(
                text,
                (rect.width() - 2 * pad).toInt(),
                (rect.height() - 2 * pad).toInt(),
                cap,
                Typeface.DEFAULT_BOLD
            )
            fit = f
            if (f.fits && f.sizePx >= cap * GOOD_ENOUGH_RATIO) break
        }
        val result = fit ?: return null

        val layout = result.layout
        val textH = layout.height.toFloat()
        val bgH = max(rect.height().toFloat(), textH + 2 * pad)
        val cy = rect.exactCenterY()

        val block = CachedBlock(
            bgRect = RectF(rect.left.toFloat(), cy - bgH / 2f, rect.right.toFloat(), cy + bgH / 2f),
            layout = layout,
            textX = rect.left + pad,
            textY = cy - textH / 2f
        )
        cachedBlocks[key] = block
        return block
    }
}