package com.example.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect

object BitmapUtils {

    fun upscaleBitmap(src: Bitmap, scaleFactor: Float): Bitmap {
        if (scaleFactor <= 1.0f) return src
        val width = (src.width * scaleFactor).toInt().coerceAtLeast(1)
        val height = (src.height * scaleFactor).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, width, height, true)
    }

    fun enhanceContrast(src: Bitmap, contrast: Float = 1.4f, brightness: Float = -10f): Bitmap {
        val result = Bitmap.createBitmap(src.width, src.height, src.config ?: Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val cm = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, brightness,
                0f, contrast, 0f, 0f, brightness,
                0f, 0f, contrast, 0f, brightness,
                0f, 0f, 0f, 1f, 0f
            )
        )
        paint.colorFilter = ColorMatrixColorFilter(cm)
        canvas.drawBitmap(src, 0f, 0f, paint)
        return result
    }

    /**
     * Smart background color sampler that adapts to BOTH light and dark 
     * regions. 
     *
     * - Light regions (speech bubbles, web pages): picks brightest cluster.
     * - Dark regions (narration panels, dark gradients): picks darkest cluster.
     *
     * The choice is based on the pixel distribution across the whole rect.
     */
    fun sampleBackgroundColor(bitmap: Bitmap, rect: Rect): Int {
        val left = rect.left.coerceIn(0, bitmap.width - 1)
        val top = rect.top.coerceIn(0, bitmap.height - 1)
        val right = rect.right.coerceIn(left, bitmap.width - 1)
        val bottom = rect.bottom.coerceIn(top, bitmap.height - 1)

        val w = right - left
        val h = bottom - top
        if (w <= 4 || h <= 4) return Color.WHITE

        // Sample corners first (they're least likely to have text)
        val cornerColor = sampleCorners(bitmap, left, top, right, bottom)
        val bgLum = getLuminance(cornerColor)
        val isDarkBg = bgLum < 0.4

        // Shrink 12% inward
        val shrinkX = (w * 0.12f).toInt().coerceAtLeast(2)
        val shrinkY = (h * 0.12f).toInt().coerceAtLeast(2)
        val innerLeft = (left + shrinkX).coerceAtMost(right - 1)
        val innerTop = (top + shrinkY).coerceAtMost(bottom - 1)
        val innerRight = (right - shrinkX).coerceAtLeast(innerLeft + 1)
        val innerBottom = (bottom - shrinkY).coerceAtLeast(innerTop + 1)

        // 7x7 grid sample
        val samples = mutableListOf<Int>()
        val gridSize = 7
        for (gy in 0 until gridSize) {
            for (gx in 0 until gridSize) {
                val x = innerLeft + ((innerRight - innerLeft) * gx) / (gridSize - 1)
                val y = innerTop + ((innerBottom - innerTop) * gy) / (gridSize - 1)
                if (x in 0 until bitmap.width && y in 0 until bitmap.height) {
                    samples.add(bitmap.getPixel(x, y))
                }
            }
        }
        if (samples.isEmpty()) return cornerColor

        val sortedByLum = samples.sortedBy { getLuminance(it) }

        val pool: List<Int> = if (isDarkBg) {
            // Dark background → pick the DARKEST half (text is light)
            sortedByLum.take((sortedByLum.size / 2).coerceAtLeast(1))
        } else {
            // Light background → pick the BRIGHTEST half (text is dark)
            sortedByLum.takeLast((sortedByLum.size / 2).coerceAtLeast(1))
                .filter { it != Color.WHITE }
                .ifEmpty {
                    sortedByLum.takeLast((sortedByLum.size / 2).coerceAtLeast(1))
                }
        }

        var totalR = 0L
        var totalG = 0L
        var totalB = 0L
        for (c in pool) {
            totalR += Color.red(c)
            totalG += Color.green(c)
            totalB += Color.blue(c)
        }
        val n = pool.size
        return Color.rgb((totalR / n).toInt(), (totalG / n).toInt(), (totalB / n).toInt())
    }

    /**
     * Samples the 4 corners of the rect — usually background, not text.
     */
    private fun sampleCorners(
        bitmap: Bitmap, left: Int, top: Int, right: Int, bottom: Int
    ): Int {
        val offset = 4
        val pts = listOf(
            (left + offset).coerceIn(0, bitmap.width - 1) to
                    (top + offset).coerceIn(0, bitmap.height - 1),
            (right - offset).coerceIn(0, bitmap.width - 1) to
                    (top + offset).coerceIn(0, bitmap.height - 1),
            (left + offset).coerceIn(0, bitmap.width - 1) to
                    (bottom - offset).coerceIn(0, bitmap.height - 1),
            (right - offset).coerceIn(0, bitmap.width - 1) to
                    (bottom - offset).coerceIn(0, bitmap.height - 1)
        )
        var r = 0L; var g = 0L; var b = 0L
        var count = 0
        for ((x, y) in pts) {
            val c = bitmap.getPixel(x, y)
            r += Color.red(c); g += Color.green(c); b += Color.blue(c)
            count++
        }
        return if (count == 0) Color.WHITE
        else Color.rgb((r / count).toInt(), (g / count).toInt(), (b / count).toInt())
    }

    /**
     * Text color: adapts to background brightness.
     * Light bg → dark text, dark bg → light text.
     */
    fun sampleTextColor(bitmap: Bitmap, rect: Rect, bgColor: Int): Int {
        val bgLum = getLuminance(bgColor)
        return if (bgLum > 0.5) Color.BLACK else Color.WHITE
    }

    fun getLuminance(color: Int): Double {
        val r = Color.red(color) / 255.0
        val g = Color.green(color) / 255.0
        val b = Color.blue(color) / 255.0
        return 0.299 * r + 0.587 * g + 0.114 * b
    }

    /**
     * Check if the rect region is mostly dark. Used to decide UI style.
     */
    fun isDarkRegion(bitmap: Bitmap, rect: Rect): Boolean {
        val c = sampleBackgroundColor(bitmap, rect)
        return getLuminance(c) < 0.4
    }
}