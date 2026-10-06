package com.example.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.example.model.DialogueBox
import com.example.translation.FontSizeMatcher

@SuppressLint("ViewConstructor")
class DialogueOverlayView(
    context: Context,
    private var dialogues: List<DialogueBox>,
    private val onDismiss: () -> Unit,
    private var backgroundBitmap: Bitmap? = null
) : FrameLayout(context) {

    companion object {
        // A box is treated as a "wide narration panel" if it's 
        // significantly wider than tall AND larger than a minimum size.
        private const val NARRATION_ASPECT_RATIO = 2.5f
        private const val NARRATION_MIN_WIDTH_PX = 400
    }

    val layoutParams: WindowManager.LayoutParams

    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }

    private val showOriginalSet = mutableSetOf<String>()
    private val topBar: LinearLayout

    private var initialTouchY = 0f

    init {
        setWillNotDraw(false)

        val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

        topBar = LinearLayout(context).apply {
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
            val closeBtn = TextView(context).apply {
                text = "  ✕ Close  "
                setTextColor(Color.WHITE)
                textSize = 12f
                setOnClickListener { onDismiss() }
            }
            addView(tvInfo)
            addView(closeBtn)
        }

        val lp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            topMargin = (36 * context.resources.displayMetrics.density).toInt()
        }
        addView(topBar, lp)
    }

    fun updateDialogues(newDialogues: List<DialogueBox>, newBitmap: Bitmap? = null) {
        dialogues = newDialogues
        if (newBitmap != null) backgroundBitmap = newBitmap
        showOriginalSet.clear()
        val tv = topBar.getChildAt(0) as? TextView
        tv?.text = "⚡ ${dialogues.size} (Scroll or tap outside to close)"
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                initialTouchY = event.y
                val x = event.x.toInt()
                val y = event.y.toInt()
                for (box in dialogues) {
                    if (box.rect.contains(x, y)) {
                        if (showOriginalSet.contains(box.id)) {
                            showOriginalSet.remove(box.id)
                        } else {
                            showOriginalSet.add(box.id)
                        }
                        invalidate()
                        break
                    }
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (Math.abs(event.y - initialTouchY) > 50f) {
                    onDismiss()
                    return true
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (Math.abs(event.y - initialTouchY) < 20f) {
                    val x = event.x.toInt()
                    val y = event.y.toInt()
                    var inside = false
                    for (box in dialogues) {
                        if (box.rect.contains(x, y)) { inside = true; break }
                    }
                    if (!inside) onDismiss()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        backgroundBitmap?.let { bmp ->
            canvas.drawBitmap(bmp, 0f, 0f, null)
        }

        val density = context.resources.displayMetrics.density

        for (box in dialogues) {
            val rectF = RectF(box.rect)
            val showOriginal = showOriginalSet.contains(box.id)
            val textToDraw = if (showOriginal) box.originalText
                else box.translatedText.ifEmpty { box.originalText }

            val isNarration = isNarrationPanel(box)

            // Web/narration: use smaller horizontal padding
            val padX = if (isNarration) (8 * density).toInt() else (12 * density).toInt()
            val padY = if (isNarration) (4 * density).toInt() else (8 * density).toInt()

            val availableWidth = (rectF.width() - padX * 2).toInt().coerceAtLeast(20)
            val availableHeight = (rectF.height() - padY * 2).toInt().coerceAtLeast(16)

            val fontSize = calculateOptimalFontSize(
                textToDraw,
                availableWidth,
                availableHeight,
                density,
                box.originalFontSizePx,
                box.detectedLanguage.code,
                "en",
                isNarration
            )
            textPaint.textSize = fontSize
            textPaint.color = box.effectiveTextColor
            textPaint.typeface = pickTypeface(
                languageCode = "en",
                isNarration = isNarration,
                isBold = !isNarration
            )

            // Narration: left/center alignment depending on box; bubbles: center
            val alignment = if (isNarration) Layout.Alignment.ALIGN_NORMAL
                else Layout.Alignment.ALIGN_CENTER

            val layout = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                StaticLayout.Builder.obtain(
                    textToDraw, 0, textToDraw.length, textPaint, availableWidth
                )
                    .setAlignment(alignment)
                    .setLineSpacing(0f, lineSpacingMultiplier(isNarration))
                    .setIncludePad(false)
                    .build()
            } else {
                @Suppress("DEPRECATION")
                StaticLayout(
                    textToDraw, textPaint, availableWidth,
                    alignment, lineSpacingMultiplier(isNarration), 0f, false
                )
            }

            canvas.save()
            val startX = rectF.left + padX
            val startY = rectF.top + (rectF.height() - layout.height) / 2f
            canvas.translate(startX, startY)
            layout.draw(canvas)
            canvas.restore()
        }
    }

    /**
     * Pick the best Typeface based on language and box shape.
     * English translations get a slightly narrower font so they fit.
     */
    private fun pickTypeface(
        languageCode: String,
        isNarration: Boolean,
        isBold: Boolean
    ): Typeface {
        val base = when (languageCode.lowercase()) {
            "ko", "ja", "zh" -> Typeface.SANS_SERIF
            "ar", "fa", "ur" -> Typeface.SANS_SERIF
            else -> Typeface.SANS_SERIF
        }
        val style = if (isBold) Typeface.BOLD else Typeface.NORMAL
        return Typeface.create(base, style)
    }

    /**
     * Compute optimal line spacing. Comics use tight spacing.
     */
    private fun lineSpacingMultiplier(isNarration: Boolean): Float {
        return if (isNarration) 1.25f else 1.10f
    }

    /**
     * Detect if a box is a narration panel (wide, short, large) 
     * vs a speech bubble (small, roundish).
     */
    private fun isNarrationPanel(box: DialogueBox): Boolean {
        val w = box.rect.width().toFloat()
        val h = box.rect.height().toFloat()
        if (h <= 0f) return false
        val aspect = w / h
        return aspect > NARRATION_ASPECT_RATIO || w > NARRATION_MIN_WIDTH_PX * 1.5f
    }

    private fun calculateOptimalFontSize(
        text: String, width: Int, height: Int, density: Float,
        originalFontSizePx: Float,
        sourceLanguageCode: String,
        targetLanguageCode: String,
        isNarration: Boolean
    ): Float {
        // Base font size from original detection
        val baseFontSize = if (originalFontSizePx > 0f) {
            FontSizeMatcher.computeTargetFontSizePx(
                originalFontSizePx, sourceLanguageCode, targetLanguageCode
            )
        } else {
            (if (isNarration) 22f else 18f) * density
        }

        // For narration panels, allow slightly larger text
        val maxAllowed = baseFontSize * (if (isNarration) 1.4f else 1.2f)

        // Character density: longer text needs smaller font to fit
        val charCount = text.length
        val areaApprox = width * height
        val densityFactor = when {
            charCount > 120 -> 0.75f
            charCount > 80 -> 0.85f
            charCount > 50 -> 0.95f
            else -> 1.0f
        }

        var size = maxAllowed * densityFactor
        val minSize = (if (isNarration) 12f else 10f) * density

        while (size > minSize) {
            textPaint.textSize = size
            val layout = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                StaticLayout.Builder.obtain(text, 0, text.length, textPaint, width)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setIncludePad(false)
                    .build()
            } else {
                @Suppress("DEPRECATION")
                StaticLayout(
                    text, textPaint, width,
                    Layout.Alignment.ALIGN_CENTER, 1.15f, 0f, false
                )
            }
            if (layout.height <= height && layout.width <= width) return size
            size -= 1f * density
        }
        return minSize
    }
}