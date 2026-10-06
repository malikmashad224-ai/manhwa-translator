package com.example.model

data class UserSettings(
    val sourceLanguage: Language = Language.KOREAN,
    val targetLanguage: Language = Language.ENGLISH,
    val autoTranslate: Boolean = false,
    val autoTranslateDelayMs: Long = 2500L,
    val floatingBallEnabled: Boolean = false,
    val floatingBallSizeDp: Int = 56,
    val floatingBallAlpha: Float = 0.9f,
    val floatingBallX: Int = 100,
    val floatingBallY: Int = 300,
    val maskOriginalText: Boolean = true,
    val preserveDialogueStyle: Boolean = true,
    val ocrSensitivity: Float = 0.7f,
    val enhanceContrast: Boolean = true,
    val upscaleSmallText: Boolean = true,
    val adBlockerEnabled: Boolean = true,
    val translationProvider: String = "Google",
    val customApiKey: String = "",
    val matchOriginalFontSize: Boolean = true,
    val readerModeEnabled: Boolean = false,
    val onboardingCompleted: Boolean = false,
    val crashReportingEnabled: Boolean = true,
    val adBlockMode: String = "balanced"
)

data class AccountProfile(
    val username: String = "WebtoonReader",
    val email: String = "user@manhwatranslator.app",
    val isPro: Boolean = true,
    val dialoguesTranslated: Int = 142,
    val chaptersRead: Int = 28,
    val adsBlocked: Int = 412,
    val memberSince: String = "September 2026"
)

sealed interface TranslationState {
    data object Idle : TranslationState
    data object Capturing : TranslationState
    data object ProcessingOcr : TranslationState
    data object Translating : TranslationState
    data class Success(val dialogues: List<DialogueBox>, val timestamp: Long = System.currentTimeMillis()) : TranslationState
    data class Error(val message: String) : TranslationState
}
