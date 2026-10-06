package com.example.analytics

import android.os.Bundle
import android.util.Log
import com.example.ManhwaTranslatorApp
import com.google.firebase.crashlytics.FirebaseCrashlytics

/**
 * Central tracker for feature status, user actions, and errors.
 * Everything sent here appears in Firebase Console → Analytics → Events.
 */
object AnalyticsTracker {

    private const val TAG = "AnalyticsTracker"

    /**
     * Send feature status. This is the MAIN event that shows in Firebase.
     *
     * @param feature    Feature name like "overlay", "ocr", "inpainting"
     * @param status     "ok" or "fail"
     * @param durationMs How long the operation took
     * @param detail     Optional detail like "26 boxes detected"
     */
    fun trackFeature(
        feature: String,
        status: String,
        durationMs: Long = 0,
        detail: String = ""
    ) {
        val b = Bundle().apply {
            putString("feature_name", feature)
            putString("status", status)
            putLong("duration_ms", durationMs)
            putString("detail", detail)
        }
        safeLog("feature_status", b)

        // Also log breadcrumb to Crashlytics
        breadcrumb("$feature: $status ($durationMs ms) $detail")
    }

    fun trackFeatureSuccess(feature: String, durationMs: Long = 0, detail: String = "") {
        trackFeature(feature, "ok", durationMs, detail)
    }

    fun trackFeatureFail(feature: String, error: String = "", durationMs: Long = 0) {
        trackFeature(feature, "fail", durationMs, error)
    }

    // ---- Existing events (keep them) ----

    fun trackFullScreenTranslate(characterCount: Int) {
        trackFeature("translate_full_screen", "ok", 0, "$characterCount chars")
    }

    fun trackAreaTranslate(characterCount: Int) {
        trackFeature("translate_area", "ok", 0, "$characterCount chars")
    }

    fun trackTranslatePage(characterCount: Int) {
        trackFeature("translate_page", "ok", 0, "$characterCount chars")
    }

    fun trackAutoTranslateToggle(enabled: Boolean) {
        val b = Bundle().apply { putString("state", if (enabled) "on" else "off") }
        safeLog("auto_translate_toggle", b)
    }

    fun trackReaderModeToggle(enabled: Boolean) {
        val b = Bundle().apply { putString("state", if (enabled) "on" else "off") }
        safeLog("reader_mode_toggle", b)
    }

    fun trackLanguageChange(source: String, target: String) {
        val b = Bundle().apply {
            putString("source", source)
            putString("target", target)
        }
        safeLog("language_change", b)
    }

    fun trackApiKeySet(provider: String) {
        val b = Bundle().apply { putString("provider", provider) }
        safeLog("api_key_set", b)
    }

    fun trackOverlayStarted() {
        trackFeature("overlay_service", "ok", 0, "started")
    }

    fun trackOverlayStopped() {
        trackFeature("overlay_service", "ok", 0, "stopped")
    }

    fun trackBookmarkAdded(category: String) {
        trackFeature("bookmark", "ok", 0, category)
    }

    fun trackBookmarkOpened() {
        trackFeature("bookmark_open", "ok")
    }

    fun trackError(context: String, error: Throwable) {
        try {
            FirebaseCrashlytics.getInstance().recordException(error)
            FirebaseCrashlytics.getInstance().log("Error in: $context")
        } catch (_: Exception) {}
        trackFeature(context, "fail", 0, error.message ?: "unknown")
    }

    fun setCrashKey(key: String, value: String) {
        try {
            FirebaseCrashlytics.getInstance().setCustomKey(key, value)
        } catch (_: Exception) {}
    }

    fun setCrashKey(key: String, value: Int) {
        try {
            FirebaseCrashlytics.getInstance().setCustomKey(key, value)
        } catch (_: Exception) {}
    }

    fun breadcrumb(message: String) {
        try {
            FirebaseCrashlytics.getInstance().log(message)
        } catch (_: Exception) {}
    }

    private fun safeLog(name: String, params: Bundle?) {
        try {
            ManhwaTranslatorApp.analytics.logEvent(name, params)
            Log.d(TAG, "Logged event: $name")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to log $name", e)
        }
    }
}
