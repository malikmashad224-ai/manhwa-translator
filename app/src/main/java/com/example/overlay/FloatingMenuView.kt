package com.example.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import com.example.R

@SuppressLint("ViewConstructor")
class FloatingMenuView(
    context: Context,
    private val onAutoTranslateToggle: (Boolean) -> Unit,
    private val onFullScreenTranslate: () -> Unit,
    private val onAreaTranslate: () -> Unit,
    private val onDismiss: () -> Unit
) : FrameLayout(context) {

    val layoutParams: WindowManager.LayoutParams
    private val tvAutoTranslateStatus: TextView
    private val btnAutoTranslate: View
    private val btnFullScreen: View
    private val btnArea: View

    private var isAutoTranslateActive: Boolean = false
    private var isBusy: Boolean = false
    private var hasDismissed: Boolean = false

    init {
        LayoutInflater.from(context).inflate(R.layout.layout_floating_menu, this, true)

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
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        btnAutoTranslate = findViewById(R.id.btnAutoTranslate)
        btnFullScreen = findViewById(R.id.btnFullScreenTranslate)
        btnArea = findViewById(R.id.btnAreaTranslate)
        tvAutoTranslateStatus = findViewById(R.id.tvAutoTranslateStatus)

        btnAutoTranslate.setOnClickListener {
            if (isBusy) return@setOnClickListener
            isAutoTranslateActive = !isAutoTranslateActive
            updateAutoTranslateUi()
            dismissSafely()
            post { onAutoTranslateToggle(isAutoTranslateActive) }
        }

        btnFullScreen.setOnClickListener {
            if (isBusy) return@setOnClickListener
            setBusy(true)
            dismissSafely()
            post { onFullScreenTranslate() }
        }

        btnArea.setOnClickListener {
            if (isBusy) return@setOnClickListener
            setBusy(true)
            dismissSafely()
            post { onAreaTranslate() }
        }

        setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE) {
                dismissSafely()
                true
            } else {
                false
            }
        }
    }

    private fun dismissSafely() {
        if (hasDismissed) return
        hasDismissed = true
        onDismiss()
        postDelayed({
            if (isAttachedToWindow) {
                onDismiss()
            }
        }, 300)
    }

    fun setAutoTranslateState(active: Boolean) {
        isAutoTranslateActive = active
        updateAutoTranslateUi()
    }

    fun setBusy(busy: Boolean) {
        isBusy = busy
        btnAutoTranslate.isEnabled = !busy
        btnFullScreen.isEnabled = !busy
        btnArea.isEnabled = !busy
    }

    private fun updateAutoTranslateUi() {
        if (isAutoTranslateActive) {
            tvAutoTranslateStatus.text = "ACTIVE (Translating periodically)"
            tvAutoTranslateStatus.setTextColor(Color.parseColor("#4ade80"))
        } else {
            tvAutoTranslateStatus.text = "Translate periodically"
            tvAutoTranslateStatus.setTextColor(Color.parseColor("#9ca3af"))
        }
    }

    fun positionNear(ballX: Int, ballY: Int, screenWidth: Int, screenHeight: Int) {
        val density = context.resources.displayMetrics.density
        val menuWidth = (230 * density).toInt()

        measure(
            View.MeasureSpec.makeMeasureSpec(menuWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val menuHeight = measuredHeight

        layoutParams.x = if (ballX + menuWidth > screenWidth) {
            (ballX - menuWidth).coerceAtLeast(16)
        } else {
            (ballX + (70 * density).toInt())
                .coerceAtMost(screenWidth - menuWidth - 16)
        }

        layoutParams.y = ballY.coerceIn(40, (screenHeight - menuHeight - 40).coerceAtLeast(40))
    }
}