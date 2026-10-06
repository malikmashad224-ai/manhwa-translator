package com.example.translation

import android.graphics.Rect

/**
 * Matches translated text font size to the original text size.
 * Uses bounding box height and estimated line count to guess the 
 * original font size, then applies a language ratio.
 */
object FontSizeMatcher {

    fun estimateOriginalFontSizePx(rect: Rect, originalText: String): Float {
        if (rect.height() <= 0) return 16f

        val explicitLines = originalText.count { it == '\n' } + 1
        val estimatedLines = if (explicitLines > 1) explicitLines
            else (rect.height() / 40f).toInt().coerceAtLeast(1)

        val avgLineHeightPx = rect.height().toFloat() / estimatedLines
        return (avgLineHeightPx * 0.7f).coerceIn(10f, 80f)
    }

    fun computeTargetFontSizePx(
        estimatedOriginalPx: Float,
        sourceLanguage: String,
        targetLanguage: String
    ): Float {
        val ratio = when {
            sourceLanguage.startsWith("ko") && targetLanguage.startsWith("en") -> 0.85f
            sourceLanguage.startsWith("ja") && targetLanguage.startsWith("en") -> 0.85f
            sourceLanguage.startsWith("zh") && targetLanguage.startsWith("en") -> 0.85f
            sourceLanguage.startsWith("en") && targetLanguage.startsWith("ko") -> 1.15f
            sourceLanguage.startsWith("en") && targetLanguage.startsWith("ja") -> 1.15f
            sourceLanguage == targetLanguage -> 1.0f
            else -> 0.9f
        }
        return (estimatedOriginalPx * ratio).coerceIn(10f, 80f)
    }
}
