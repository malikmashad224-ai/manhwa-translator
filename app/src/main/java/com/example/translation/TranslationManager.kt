package com.example.translation

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import android.util.LruCache
import com.example.data.database.AppDatabase
import com.example.data.database.TranslationHistory
import com.example.model.DialogueBox
import com.example.model.Language
import com.example.model.UserSettings
import com.example.analytics.AnalyticsTracker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

class TranslationManager(
    private val context: Context? = null,
    private val googleService: GoogleTranslateService = GoogleTranslateService(),
    cacheSize: Int = DEFAULT_CACHE_SIZE,
    maxConcurrentRequests: Int = DEFAULT_CONCURRENCY
) {
    companion object {
        private const val TAG = "TranslationManager"
        private const val DEFAULT_CACHE_SIZE = 200
        private const val DEFAULT_CONCURRENCY = 3

        private const val PROVIDER_GEMINI = "Gemini"
        private const val PROVIDER_GOOGLE = "Google"
    }

    // ---- Configuration ---------------------------------------------------
    private val cache = LruCache<String, String>(cacheSize)
    private val translationSemaphore = Semaphore(maxConcurrentRequests)

    // =====================================================================
    //  SERVICE SELECTION
    // =====================================================================
    private fun getService(settings: UserSettings): TranslationService {
        return if (settings.translationProvider.equals(PROVIDER_GEMINI, ignoreCase = true)) {
            GeminiTranslationService(settings.customApiKey)
        } else {
            googleService
        }
    }

    /** Normalised provider name for cache-keying. Never null. */
    private fun providerTag(settings: UserSettings): String =
        if (settings.translationProvider.equals(PROVIDER_GEMINI, ignoreCase = true)) {
            PROVIDER_GEMINI
        } else {
            PROVIDER_GOOGLE
        }

    // =====================================================================
    //  PUBLIC API — BATCH TEXT TRANSLATION
    // =====================================================================
    suspend fun translateDialogues(
        dialogues: List<DialogueBox>,
        settings: UserSettings
    ): List<DialogueBox> {
        if (dialogues.isEmpty()) return emptyList()

        val startTime = System.currentTimeMillis()
        val service = getService(settings)
        val targetLang = settings.targetLanguage
        val provider = providerTag(settings)

        val result = try {
            coroutineScope {
                dialogues.map { dialogue ->
                    async { translateSingle(dialogue, service, targetLang, provider) }
                }.awaitAll()
            }
        } catch (e: Exception) {
            AnalyticsTracker.trackFeatureFail("translation", e.message ?: "unknown")
            throw e
        }

        AnalyticsTracker.trackFeatureSuccess(
            "translation",
            System.currentTimeMillis() - startTime,
            "${dialogues.size} dialogues"
        )
        return result
    }

    // =====================================================================
    //  SINGLE-DIALOGUE PIPELINE
    // =====================================================================
    private suspend fun translateSingle(
        dialogue: DialogueBox,
        service: TranslationService,
        targetLang: Language,
        provider: String
    ): DialogueBox {
        val text = dialogue.originalText.trim()
        if (text.isEmpty()) return dialogue   // nothing to translate

        val effectiveSource = if (dialogue.sourceLanguage == Language.AUTO) {
            dialogue.detectedLanguage
        } else {
            dialogue.sourceLanguage
        }

        // FIX #1: provider is part of the cache key.
        val cacheKey = buildCacheKey(provider, effectiveSource.code, targetLang.code, text)

        val translatedText = cache.get(cacheKey) ?: run {
            val result = try {
                translationSemaphore.withPermit {
                    service.translate(text, effectiveSource, targetLang)
                }
            } catch (ce: CancellationException) {
                // FIX #5: never swallow coroutine cancellation.
                throw ce
            } catch (e: Exception) {
                // FIX #6: protect the whole batch from one bad call.
                Log.w(TAG, "Translation threw for: \"$text\"", e)
                AnalyticsTracker.trackFeatureFail("translation", e.message ?: "unknown")
                Result.failure(e)
            }

            val fresh = result.getOrNull()?.trim().orEmpty()

            // FIX #7: only cache successful, non-empty translations.
            if (fresh.isNotEmpty()) {
                cache.put(cacheKey, fresh)
                fresh
            } else {
                // Fall back to the original text — still delivered downstream.
                text
            }
        }

        // Persist to history — but only if we actually translated something.
        if (context != null && translatedText.isNotEmpty() && translatedText != text) {
            persistHistory(
                context = context,
                sourceText = text,
                translatedText = translatedText,
                sourceLang = effectiveSource.code,
                targetLang = targetLang.code
            )
        }

        return dialogue.copy(translatedText = translatedText)
    }

    // =====================================================================
    //  PUBLIC API — IMAGE (GEMINI VISION)
    // =====================================================================
    suspend fun translateImageWithGemini(
        bitmap: Bitmap,
        settings: UserSettings
    ): Result<List<DialogueBox>> {
        // FIX #2: validate API key before hitting the network.
        val apiKey = settings.customApiKey
        if (apiKey.isNullOrBlank()) {
            return Result.failure(
                IllegalStateException("Gemini API key is missing. Add it in Settings.")
            )
        }

        return try {
            GeminiTranslationService(apiKey)
                .translateImage(bitmap, settings.targetLanguage)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.e(TAG, "Gemini image translation failed", e)
            Result.failure(e)
        }
    }

    // =====================================================================
    //  CACHE MANAGEMENT
    // =====================================================================
    fun clearCache() {
        cache.evictAll()
    }

    // =====================================================================
    //  INTERNAL HELPERS
    // =====================================================================
    private fun buildCacheKey(
        provider: String,
        sourceCode: String,
        targetCode: String,
        text: String
    ): String = "$provider|$sourceCode->$targetCode|$text"

    private suspend fun persistHistory(
        context: Context,
        sourceText: String,
        translatedText: String,
        sourceLang: String,
        targetLang: String
    ) {
        try {
            AppDatabase.getInstance(context).translationDao().insertHistory(
                TranslationHistory(
                    sourceText = sourceText,
                    translatedText = translatedText,
                    sourceLang = sourceLang,
                    targetLang = targetLang
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            // FIX #3: log instead of silently swallowing.
            Log.w(TAG, "Failed to persist translation history", e)
        }
    }
}