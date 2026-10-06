package com.example.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import com.example.R

@SuppressLint("ViewConstructor")
class FloatingBallView(
    context: Context,
    private val windowManager: WindowManager,
    private val onBallClick: () -> Unit,
    private val onPositionChanged: (Int, Int) -> Unit
) : FrameLayout(context) {

    private val ballRoot: FrameLayout
    private val ballIcon: ImageView

    val layoutParams: WindowManager.LayoutParams

    private var initialX = 0
    private var initialY = 0
    private var initialTouchX = 0f
    private var initialTouchY = 0f
    private var isDragging = false
    private val touchSlop = 16f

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

        layoutParams = WindowManager.LayoutParams(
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
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = layoutParams.x
                    initialY = layoutParams.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    ballRoot.animate().scaleX(0.92f).scaleY(0.92f).setDuration(100).start()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - initialTouchX
                    val dy = event.rawY - initialTouchY

                    if (!isDragging && (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop)) {
                        isDragging = true
                    }

                    if (isDragging) {
                        layoutParams.x = (initialX + dx).toInt()
                        layoutParams.y = (initialY + dy).toInt()
                        updateViewLayout()
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    ballRoot.animate().scaleX(1.0f).scaleY(1.0f).setDuration(150).start()
                    if (!isDragging) {
                        onBallClick()
                    } else {
                        snapToEdge()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun snapToEdge() {
        val displayMetrics = DisplayMetrics()
        windowManager.defaultDisplay.getMetrics(displayMetrics)
        val screenWidth = displayMetrics.widthPixels
        val ballWidth = width.takeIf { it > 0 } ?: 160

        val targetX = if (layoutParams.x + ballWidth / 2 < screenWidth / 2) {
            16
        } else {
            screenWidth - ballWidth - 16
        }

        val startX = layoutParams.x
        val animator = ValueAnimator.ofInt(startX, targetX).apply {
            duration = 250
            interpolator = OvershootInterpolator(1.2f)
            addUpdateListener { anim ->
                layoutParams.x = anim.animatedValue as Int
                updateViewLayout()
            }
        }
        animator.start()
        onPositionChanged(targetX, layoutParams.y)
    }

    fun setTranslating(isTranslating: Boolean) {
        if (isTranslating) {
            ballIcon.animate()
                .rotationBy(360f)
                .setDuration(800)
                .withEndAction {
                    if (isAttachedToWindow) {
                        setTranslating(true)
                    }
                }
                .start()
        } else {
            ballIcon.animate().cancel()
            ballIcon.rotation = 0f
        }
    }

    private fun updateViewLayout() {
        if (isAttachedToWindow) {
            try {
                windowManager.updateViewLayout(this, layoutParams)
            } catch (_: Exception) {}
        }
    }
}
