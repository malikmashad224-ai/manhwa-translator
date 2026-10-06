package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.example.model.Language
import com.example.model.UserSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsRepository(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<UserSettings> = _settings.asStateFlow()

    private fun loadSettings(): UserSettings {
        return UserSettings(
            sourceLanguage = Language.fromCode(prefs.getString(KEY_SOURCE_LANG, "ko")),
            targetLanguage = Language.fromCode(prefs.getString(KEY_TARGET_LANG, "en")),
            autoTranslate = prefs.getBoolean(KEY_AUTO_TRANSLATE, false),
            autoTranslateDelayMs = prefs.getLong(KEY_AUTO_DELAY, 2500L),
            floatingBallEnabled = prefs.getBoolean(KEY_FLOATING_BALL, false),
            floatingBallSizeDp = prefs.getInt(KEY_BALL_SIZE, 56),
            floatingBallAlpha = prefs.getFloat(KEY_BALL_ALPHA, 0.9f),
            floatingBallX = prefs.getInt(KEY_BALL_X, 100),
            floatingBallY = prefs.getInt(KEY_BALL_Y, 300),
            maskOriginalText = prefs.getBoolean(KEY_MASK_ORIGINAL, true),
            preserveDialogueStyle = prefs.getBoolean(KEY_PRESERVE_STYLE, true),
            ocrSensitivity = prefs.getFloat(KEY_OCR_SENSITIVITY, 0.7f),
            enhanceContrast = prefs.getBoolean(KEY_ENHANCE_CONTRAST, true),
            upscaleSmallText = prefs.getBoolean(KEY_UPSCALE_SMALL, true),
            adBlockerEnabled = prefs.getBoolean(KEY_AD_BLOCKER, true),
            translationProvider = prefs.getString(KEY_TRANSLATION_PROVIDER, "Google") ?: "Google",
            customApiKey = prefs.getString(KEY_CUSTOM_API_KEY, "") ?: "",
            matchOriginalFontSize = prefs.getBoolean(KEY_MATCH_FONT, true),
            readerModeEnabled = prefs.getBoolean(KEY_READER_MODE, false),
            onboardingCompleted = prefs.getBoolean(KEY_ONBOARDING, false),
            crashReportingEnabled = prefs.getBoolean(KEY_CRASH_REPORTING, true),
            adBlockMode = prefs.getString(KEY_AD_BLOCK_MODE, "balanced") ?: "balanced"
        )
    }

    fun updateSettings(transform: (UserSettings) -> UserSettings) {
        val updated = transform(_settings.value)
        _settings.value = updated
        saveSettings(updated)
    }

    private fun saveSettings(s: UserSettings) {
        prefs.edit()
            .putString(KEY_SOURCE_LANG, s.sourceLanguage.code)
            .putString(KEY_TARGET_LANG, s.targetLanguage.code)
            .putBoolean(KEY_AUTO_TRANSLATE, s.autoTranslate)
            .putLong(KEY_AUTO_DELAY, s.autoTranslateDelayMs)
            .putBoolean(KEY_FLOATING_BALL, s.floatingBallEnabled)
            .putInt(KEY_BALL_SIZE, s.floatingBallSizeDp)
            .putFloat(KEY_BALL_ALPHA, s.floatingBallAlpha)
            .putInt(KEY_BALL_X, s.floatingBallX)
            .putInt(KEY_BALL_Y, s.floatingBallY)
            .putBoolean(KEY_MASK_ORIGINAL, s.maskOriginalText)
            .putBoolean(KEY_PRESERVE_STYLE, s.preserveDialogueStyle)
            .putFloat(KEY_OCR_SENSITIVITY, s.ocrSensitivity)
            .putBoolean(KEY_ENHANCE_CONTRAST, s.enhanceContrast)
            .putBoolean(KEY_UPSCALE_SMALL, s.upscaleSmallText)
            .putBoolean(KEY_AD_BLOCKER, s.adBlockerEnabled)
            .putString(KEY_TRANSLATION_PROVIDER, s.translationProvider)
            .putString(KEY_CUSTOM_API_KEY, s.customApiKey)
            .putBoolean(KEY_MATCH_FONT, s.matchOriginalFontSize)
            .putBoolean(KEY_READER_MODE, s.readerModeEnabled)
            .putBoolean(KEY_ONBOARDING, s.onboardingCompleted)
            .putBoolean(KEY_CRASH_REPORTING, s.crashReportingEnabled)
            .putString(KEY_AD_BLOCK_MODE, s.adBlockMode)
            .apply()
    }

    fun setFloatingBallPosition(x: Int, y: Int) {
        updateSettings { it.copy(floatingBallX = x, floatingBallY = y) }
    }

    fun setFloatingBallEnabled(enabled: Boolean) {
        updateSettings { it.copy(floatingBallEnabled = enabled) }
    }

    fun setAutoTranslate(enabled: Boolean) {
        updateSettings { it.copy(autoTranslate = enabled) }
    }

    fun setSourceLanguage(language: Language) {
        updateSettings { it.copy(sourceLanguage = language) }
    }

    fun setTargetLanguage(language: Language) {
        updateSettings { it.copy(targetLanguage = language) }
    }

    fun setAdBlockerEnabled(enabled: Boolean) {
        updateSettings { it.copy(adBlockerEnabled = enabled) }
    }

    fun setReaderModeEnabled(enabled: Boolean) {
        updateSettings { it.copy(readerModeEnabled = enabled) }
    }

    fun setOnboardingCompleted(completed: Boolean) {
        updateSettings { it.copy(onboardingCompleted = completed) }
    }

    fun setCrashReportingEnabled(enabled: Boolean) {
        updateSettings { it.copy(crashReportingEnabled = enabled) }
    }

    fun setAdBlockMode(mode: String) {
        updateSettings { it.copy(adBlockMode = mode) }
    }

    /**
     * Save the last active tab ID so it can be restored on next launch.
     */
    fun setLastActiveTabId(id: String) {
        prefs.edit().putString(KEY_LAST_ACTIVE_TAB_ID, id).apply()
    }

    /**
     * Get the last active tab ID. Returns empty string if none saved.
     */
    fun getLastActiveTabId(): String {
        return prefs.getString(KEY_LAST_ACTIVE_TAB_ID, "") ?: ""
    }

    fun saveLastVisitedUrl(url: String) {
        prefs.edit().putString(KEY_LAST_VISITED_URL, url).apply()
    }

    fun getLastVisitedUrl(): String {
        return prefs.getString(KEY_LAST_VISITED_URL, "") ?: ""
    }

    companion object {
        private const val PREFS_NAME = "manhwa_translator_prefs"
        private const val KEY_SOURCE_LANG = "source_lang"
        private const val KEY_TARGET_LANG = "target_lang"
        private const val KEY_AUTO_TRANSLATE = "auto_translate"
        private const val KEY_AUTO_DELAY = "auto_delay"
        private const val KEY_FLOATING_BALL = "floating_ball"
        private const val KEY_BALL_SIZE = "ball_size"
        private const val KEY_BALL_ALPHA = "ball_alpha"
        private const val KEY_BALL_X = "ball_x"
        private const val KEY_BALL_Y = "ball_y"
        private const val KEY_MASK_ORIGINAL = "mask_original"
        private const val KEY_PRESERVE_STYLE = "preserve_style"
        private const val KEY_OCR_SENSITIVITY = "ocr_sensitivity"
        private const val KEY_ENHANCE_CONTRAST = "enhance_contrast"
        private const val KEY_UPSCALE_SMALL = "upscale_small"
        private const val KEY_AD_BLOCKER = "ad_blocker"
        private const val KEY_TRANSLATION_PROVIDER = "translation_provider"
        private const val KEY_CUSTOM_API_KEY = "custom_api_key"
        private const val KEY_MATCH_FONT = "match_original_font_size"
        private const val KEY_READER_MODE = "reader_mode_enabled"
        private const val KEY_ONBOARDING = "onboarding_completed"
        private const val KEY_CRASH_REPORTING = "crash_reporting_enabled"
        private const val KEY_AD_BLOCK_MODE = "ad_block_mode"
        private const val KEY_LAST_ACTIVE_TAB_ID = "last_active_tab_id"
        private const val KEY_LAST_VISITED_URL = "last_visited_url"

        @Volatile
        private var INSTANCE: SettingsRepository? = null

        fun getInstance(context: Context): SettingsRepository {
            return INSTANCE ?: synchronized(this) {
                val instance = SettingsRepository(context.applicationContext)
                INSTANCE = instance
                instance
            }
        }
    }
}
