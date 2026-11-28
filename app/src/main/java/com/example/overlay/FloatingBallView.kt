package com.example.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import com.example.R
import kotlin.math.abs

@SuppressLint("ViewConstructor")
class FloatingBallView(
    context: Context,
    private val windowManager: WindowManager,
    private val onBallClick: () -> Unit,
    private val onPositionChanged: (Int, Int) -> Unit
) : FrameLayout(context) {

    private val ballRoot: FrameLayout
    private val ballIcon: ImageView

    // Renamed from layoutParams to avoid clash with View.getLayoutParams()
    val wmLayoutParams: WindowManager.LayoutParams

    private var initialX = 0
    private var initialY = 0
    private var initialTouchX = 0f
    private var initialTouchY = 0f
    private var isDragging = false
    private val touchSlop = 16f

    private var isSpinning = false
    private var snapAnimator: ValueAnimator? = null
    private var isSnapCancelled = false

    init {
        LayoutInflater.from(context).inflate(R.layout.layout_floating_ball, this, true)
        ballRoot = findViewById(R.id.floating_ball_root)
        ballIcon = findViewById(R.id.floating_ball_icon)

        val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        wmLayoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 80
            y = 400
        }

        setupTouchListener()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupTouchListener() {
        setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // Cancel any ongoing snap animation if user touches ball mid-snap
                    snapAnimator?.cancel()
                    initialX = wmLayoutParams.x
                    initialY = wmLayoutParams.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    ballRoot.animate().cancel()
                    ballRoot.animate().scaleX(0.92f).scaleY(0.92f).setDuration(100).start()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - initialTouchX
                    val dy = event.rawY - initialTouchY

                    if (!isDragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        isDragging = true
                    }

                    if (isDragging) {
                        val (_, screenHeight) = getScreenSize()
                        val density = context.resources.displayMetrics.density
                        val ballH = ballRoot.height.takeIf { it > 0 } ?: (64 * density).toInt()
                        val minY = (24 * density).toInt()
                        val maxY = screenHeight - ballH - (24 * density).toInt()

                        wmLayoutParams.x = (initialX + dx).toInt()
                        wmLayoutParams.y = (initialY + dy).toInt()
                            .coerceIn(minY, maxY.coerceAtLeast(minY))

                        updateViewLayout()
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    ballRoot.animate().cancel()
                    ballRoot.animate().scaleX(1.0f).scaleY(1.0f).setDuration(150).start()
                    if (!isDragging) {
                        onBallClick()
                    } else {
                        snapToEdge()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    ballRoot.animate().cancel()
                    ballRoot.animate().scaleX(1.0f).scaleY(1.0f).setDuration(150).start()
                    isDragging = false
                    snapAnimator?.cancel()
                    true
                }
                else -> false
            }
        }
    }

    fun updateSize(sizeDp: Int) {
        try {
            val density = context.resources.displayMetrics.density
            val sizePx = (sizeDp * density).toInt().coerceAtLeast(40)
            val lp = ballRoot.layoutParams
            lp.width = sizePx
            lp.height = sizePx
            ballRoot.layoutParams = lp
            ballRoot.requestLayout()

            val iconLp = ballIcon.layoutParams
            iconLp.width = (sizePx * 0.6f).toInt()
            iconLp.height = (sizePx * 0.6f).toInt()
            ballIcon.layoutParams = iconLp
        } catch (_: Exception) {}
    }

    fun updateAlpha(alpha: Float) {
        try {
            this.alpha = alpha.coerceIn(0.1f, 1f)
            invalidate()
        } catch (_: Exception) {}
    }

    private fun getScreenSize(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getMetrics(metrics)
            metrics.widthPixels to metrics.heightPixels
        }
    }

    private fun snapToEdge() {
        val (screenWidth, screenHeight) = getScreenSize()
        val density = context.resources.displayMetrics.density

        val ballWidth = when {
            width > 0 -> width
            ballRoot.width > 0 -> ballRoot.width
            else -> (64 * density).toInt()
        }

        val targetX = if (wmLayoutParams.x + ballWidth / 2 < screenWidth / 2) {
            (16 * density).toInt()
        } else {
            screenWidth - ballWidth - (16 * density).toInt()
        }

        val ballH = if (ballRoot.height > 0) ballRoot.height else ballWidth
        val minY = (24 * density).toInt()
        val maxY = screenHeight - ballH - (24 * density).toInt()
        val targetY = wmLayoutParams.y.coerceIn(minY, maxY.coerceAtLeast(minY))

        val startX = wmLayoutParams.x
        snapAnimator?.cancel()
        isSnapCancelled = false

        snapAnimator = ValueAnimator.ofInt(startX, targetX).apply {
            duration = 250
            interpolator = OvershootInterpolator(1.2f)
            addUpdateListener { anim ->
                wmLayoutParams.x = anim.animatedValue as Int
                wmLayoutParams.y = targetY
                updateViewLayout()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: Animator) {
                    isSnapCancelled = true
                }
                override fun onAnimationEnd(animation: Animator) {
                    if (!isSnapCancelled) {
                        onPositionChanged(targetX, targetY)
                    }
                }
            })
        }
        snapAnimator?.start()
    }

    fun setTranslating(isTranslating: Boolean) {
        // FIX: post to main thread — caller might be on background thread
        post {
            try {
                if (isTranslating) {
                    if (isSpinning) return@post
                    isSpinning = true
                    ballIcon.rotation = 0f
                    spinContinuously()
                } else {
                    isSpinning = false
                    ballIcon.animate().cancel()
                    ballIcon.rotation = 0f
                }
            } catch (_: Exception) {}
        }
    }

    private fun spinContinuously() {
        if (!isSpinning || !isAttachedToWindow) return
        ballIcon.animate().cancel()
        ballIcon.rotation = 0f
        ballIcon.animate()
            .rotationBy(360f)
            .setDuration(800)
            .setInterpolator(LinearInterpolator())
            .withEndAction {
                if (isSpinning && isAttachedToWindow) {
                    spinContinuously()
                }
            }
            .start()
    }

    fun setCaptureActive(isActive: Boolean) {
        post {
            try {
                if (isActive) {
                    ballIcon.clearColorFilter()
                } else {
                    ballIcon.setColorFilter(android.graphics.Color.parseColor("#EF4444"))
                }
            } catch (_: Exception) {}
        }
    }

    private fun updateViewLayout() {
        if (isAttachedToWindow) {
            try {
                windowManager.updateViewLayout(this, wmLayoutParams)
            } catch (_: Exception) {}
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        snapAnimator?.cancel()
        ballIcon.animate().cancel()
        isSpinning = false
    }
}