package com.example

import android.app.Application
import android.util.Log
import com.example.data.SettingsRepository
import com.google.firebase.FirebaseApp
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.analytics.ktx.analytics
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.google.firebase.crashlytics.ktx.crashlytics
import com.google.firebase.ktx.Firebase

class ManhwaTranslatorApp : Application() {

    companion object {
        private const val TAG = "ManhwaApp"
        // FIX: Make nullable to prevent crash if Firebase fails to init
        var analytics: FirebaseAnalytics? = null
            private set
        var crashlytics: FirebaseCrashlytics? = null
            private set
    }

    override fun onCreate() {
        super.onCreate()
        try {
            FirebaseApp.initializeApp(this)
            analytics = Firebase.analytics
            crashlytics = Firebase.crashlytics
            
            val settingsRepo = SettingsRepository.getInstance(this)
            crashlytics?.setCrashlyticsCollectionEnabled(settingsRepo.settings.value.crashReportingEnabled)
            analytics?.logEvent("app_opened", null)
            Log.d(TAG, "Firebase initialized successfully")
        } catch (e: Exception) {
            Log.e(TAG, "Firebase init failed. App will run without analytics.", e)
            // Gracefully degrade, no crash
            analytics = null
            crashlytics = null
        }
    }
}