package com.example.translation

import android.graphics.Rect
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlin.math.ceil

object FontSizeMatcher {

    private const val MIN_PX = 8f
    private const val MAX_PX = 96f
    private const val LINE_HEIGHT_FACTOR = 1.2f

    data class FitResult(
        val sizePx: Float,
        val layout: StaticLayout,
        val fits: Boolean
    )

    /** Relative advance width of a char in "em" (CJK is roughly square, Latin narrower). */
    private fun charWidthEm(c: Char): Float = when {
        c.code in 0x3040..0x30FF || c.code in 0x4E00..0x9FFF ||
            c.code in 0xAC00..0xD7A3 || c.code in 0x3400..0x4DBF -> 1.0f
        c.isWhitespace() -> 0.3f
        else -> 0.55f
    }

    /**
     * Estimates the original font size by simulating wrapping:
     * finds the LARGEST size where the text, wrapped at the box width,
     * fits inside the box height. Works even when OCR gives no '\n'.
     */
    fun estimateOriginalFontSizePx(rect: Rect, originalText: String): Float {
        if (rect.height() <= 0 || rect.width() <= 0 || originalText.isBlank()) return 16f

        val lines = originalText.split('\n').filter { it.isNotBlank() }
        val lineWidthsEm = lines.map { line -> line.sumOf { charWidthEm(it).toDouble() }.toFloat() }

        val w = rect.width().toFloat()
        val h = rect.height().toFloat()

        var size = minOf(h, MAX_PX)
        while (size >= MIN_PX) {
            val totalLines = lineWidthsEm.sumOf { em ->
                ceil((em * size) / w).toInt().coerceAtLeast(1).toDouble()
            }
            if (totalLines * size * LINE_HEIGHT_FACTOR <= h) return size
            size -= 1f
        }
        return MIN_PX
    }

    /** Starting point for the translated text (used as an upper cap in fitToBox). */
    fun computeTargetFontSizePx(
        estimatedOriginalPx: Float,
        sourceLanguage: String,
        targetLanguage: String
    ): Float {
        val src = sourceLanguage.lowercase().substringBefore("-")
        val tgt = targetLanguage.lowercase().substringBefore("-")
        if (src == tgt) return estimatedOriginalPx.coerceIn(MIN_PX, MAX_PX)

        val cjk = src == "ko" || src == "ja" || src == "zh"
        val ratio = when {
            cjk && tgt == "en" -> 1.0f   // fitToBox will shrink if needed
            cjk && (tgt == "ur" || tgt == "ar" || tgt == "hi") -> 0.9f
            cjk -> 0.95f
            src == "en" && (tgt == "ko" || tgt == "ja" || tgt == "zh") -> 1.10f
            src == "en" && (tgt == "ur" || tgt == "ar") -> 0.95f
            else -> 1.0f
        }
        return (estimatedOriginalPx * ratio).coerceIn(MIN_PX, MAX_PX)
    }

    /**
     * Finds the largest font size (<= maxSizePx) at which [text], wrapped to
     * [boxWidth], fits in [boxHeight]. Binary search, 0.5px precision.
     * If even MIN_PX doesn't fit, returns fits = false so the caller can
     * grow the box (e.g. up to 15% or to the screen edge).
     */
    fun fitToBox(
        text: String,
        boxWidth: Int,
        boxHeight: Int,
        maxSizePx: Float,
        typeface: Typeface = Typeface.DEFAULT_BOLD,
        alignment: Layout.Alignment = Layout.Alignment.ALIGN_CENTER
    ): FitResult {
        val width = boxWidth.coerceAtLeast(1)
        val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply { this.typeface = typeface }

        fun build(size: Float): StaticLayout {
            paint.textSize = size
            return StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setAlignment(alignment)
                .setLineSpacing(0f, 1.0f)
                .setIncludePad(false)
                .build()
        }

        // Words that must never be split across lines (skip CJK, which has no spaces).
        val words = text.split(Regex("\\s+")).filter { w ->
            w.isNotEmpty() && w.none { it.code >= 0x2E80 }
        }

        fun wordsFit(size: Float): Boolean {
            paint.textSize = size
            for (w in words) if (paint.measureText(w) > width) return false
            return true
        }

        fun ok(size: Float): Boolean = wordsFit(size) && build(size).height <= boxHeight

        var lo = MIN_PX
        var hi = maxSizePx.coerceIn(MIN_PX, MAX_PX)

        if (ok(hi)) return FitResult(hi, build(hi), true)
        if (!ok(lo)) return FitResult(lo, build(lo), false)

        while (hi - lo > 0.5f) {
            val mid = (lo + hi) / 2f
            if (ok(mid)) lo = mid else hi = mid
        }
        return FitResult(lo, build(lo), true)
    }

    /** Grows a rect by [fraction] on each axis (centered), clamped to the screen. */
    fun growRect(rect: Rect, fraction: Float, screenW: Int, screenH: Int): Rect {
        val dx = (rect.width() * fraction / 2f).toInt()
        val dy = (rect.height() * fraction / 2f).toInt()
        return Rect(
            (rect.left - dx).coerceAtLeast(0),
            (rect.top - dy).coerceAtLeast(0),
            (rect.right + dx).coerceAtMost(screenW),
            (rect.bottom + dy).coerceAtMost(screenH)
        )
    }
}