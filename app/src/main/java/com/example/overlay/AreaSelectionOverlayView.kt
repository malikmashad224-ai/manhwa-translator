package com.example.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

@SuppressLint("ViewConstructor")
class AreaSelectionOverlayView(
    context: Context,
    private val onAreaConfirmed: (Rect) -> Unit,
    private val onDismiss: () -> Unit
) : FrameLayout(context) {

    val layoutParams: WindowManager.LayoutParams

    private var startX = 0f
    private var startY = 0f
    private var currentX = 0f
    private var currentY = 0f
    private var isSelecting = false
    private val selectionRect = Rect()

    private val scrimPaint = Paint().apply {
        color = Color.parseColor("#99000000")
        style = Paint.Style.FILL
    }

    private val clearPaint = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }

    private val borderPaint = Paint().apply {
        color = Color.parseColor("#38bdf8")
        style = Paint.Style.STROKE
        strokeWidth = 4f * context.resources.displayMetrics.density
        pathEffect = DashPathEffect(floatArrayOf(16f, 10f), 0f)
    }

    private val cornerPaint = Paint().apply {
        color = Color.parseColor("#38bdf8")
        style = Paint.Style.FILL
    }

    private val controlLayout: LinearLayout

    init {
        setWillNotDraw(false)
        setLayerType(LAYER_TYPE_HARDWARE, null)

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
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

        // Control buttons
        controlLayout = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#EE1e293b"))
            val pad = (12 * context.resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
            visibility = View.GONE

            val cancelBtn = Button(context).apply {
                text = "✕ Cancel"
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.parseColor("#475569"))
                setOnClickListener { onDismiss() }
            }

            val hintText = TextView(context).apply {
                text = "  Select Area  "
                setTextColor(Color.parseColor("#94a3b8"))
                textSize = 14f
            }

            val confirmBtn = Button(context).apply {
                text = "✓ Translate"
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.parseColor("#2563eb"))
                setOnClickListener {
                    if (selectionRect.width() > 20 && selectionRect.height() > 20) {
                        onAreaConfirmed(Rect(selectionRect))
                    }
                }
            }

            addView(cancelBtn)
            addView(hintText)
            addView(confirmBtn)
        }

        val lp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = (40 * context.resources.displayMetrics.density).toInt()
        }
        addView(controlLayout, lp)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.x
                startY = event.y
                currentX = startX
                currentY = startY
                isSelecting = true
                controlLayout.visibility = View.GONE
                updateSelectionRect()
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (isSelecting) {
                    currentX = event.x
                    currentY = event.y
                    updateSelectionRect()
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (isSelecting) {
                    currentX = event.x
                    currentY = event.y
                    isSelecting = false
                    updateSelectionRect()
                    if (selectionRect.width() > 30 && selectionRect.height() > 30) {
                        controlLayout.visibility = View.VISIBLE
                    }
                    invalidate()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun updateSelectionRect() {
        val left = Math.min(startX, currentX).toInt()
        val top = Math.min(startY, currentY).toInt()
        val right = Math.max(startX, currentX).toInt()
        val bottom = Math.max(startY, currentY).toInt()
        selectionRect.set(left, top, right, bottom)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrimPaint)

        if (selectionRect.width() > 10 && selectionRect.height() > 10) {
            val rectF = RectF(selectionRect)
            canvas.drawRoundRect(rectF, 16f, 16f, clearPaint)
            canvas.drawRoundRect(rectF, 16f, 16f, borderPaint)

            // Draw corner handles
            val handleSize = 12f * context.resources.displayMetrics.density
            canvas.drawCircle(rectF.left, rectF.top, handleSize / 2, cornerPaint)
            canvas.drawCircle(rectF.right, rectF.top, handleSize / 2, cornerPaint)
            canvas.drawCircle(rectF.left, rectF.bottom, handleSize / 2, cornerPaint)
            canvas.drawCircle(rectF.right, rectF.bottom, handleSize / 2, cornerPaint)
        }
    }
}
