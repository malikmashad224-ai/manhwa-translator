package com.example.model

import android.graphics.Color
import android.graphics.Rect

data class DialogueBox(
    val id: String,
    val rect: Rect,
    val originalText: String,
    var translatedText: String = "",
    val sourceLanguage: Language = Language.AUTO,
    var detectedLanguage: Language = Language.KOREAN,
    val confidence: Float = 0.95f,
    val backgroundColor: Int = Color.WHITE,
    val textColor: Int = Color.BLACK,
    val cornerRadius: Float = 24f,
    val isVertical: Boolean = false,
    val borderWidthPx: Float = 0f,
    val borderColor: Int = Color.TRANSPARENT,
    val originalFontSizePx: Float = 0f
) {
    val isDarkBackground: Boolean
        get() {
            if (Color.alpha(backgroundColor) == 0) return false
            val r = Color.red(backgroundColor)
            val g = Color.green(backgroundColor)
            val b = Color.blue(backgroundColor)
            val luminance = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
            return luminance < 0.5
        }

    val effectiveTextColor: Int
        get() {
            if (Color.alpha(backgroundColor) == 0) return Color.BLACK
            return if (isDarkBackground) Color.WHITE else Color.BLACK
        }
}