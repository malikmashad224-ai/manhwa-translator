package com.example.translation

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import android.util.LruCache
import com.example.analytics.AnalyticsTracker
import com.example.data.database.AppDatabase
import com.example.data.database.TranslationHistory
import com.example.model.DialogueBox
import com.example.model.Language
import com.example.model.UserSettings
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
        private const val DEFAULT_CACHE_SIZE = 500
        private const val DEFAULT_CONCURRENCY = 8
        private const val PROVIDER_GEMINI = "Gemini"
        private const val PROVIDER_GOOGLE = "Google"
        private const val BATCH_SIZE = 25
    }

    private val cache = LruCache<String, String>(cacheSize)
    private val translationSemaphore = Semaphore(maxConcurrentRequests)

    @Volatile
    private var cachedGeminiService: GeminiTranslationService? = null
    @Volatile
    private var lastApiKey: String = ""

    private fun getService(settings: UserSettings): TranslationService {
        return if (settings.translationProvider.equals(PROVIDER_GEMINI, ignoreCase = true)) {
            val key = settings.customApiKey
            if (cachedGeminiService == null || key != lastApiKey) {
                lastApiKey = key
                cachedGeminiService = GeminiTranslationService(key)
            }
            cachedGeminiService!!
        } else {
            googleService
        }
    }

    private fun providerTag(settings: UserSettings): String =
        if (settings.translationProvider.equals(PROVIDER_GEMINI, ignoreCase = true)) {
            PROVIDER_GEMINI
        } else {
            PROVIDER_GOOGLE
        }

    suspend fun translateDialogues(
        dialogues: List<DialogueBox>,
        settings: UserSettings
    ): List<DialogueBox> {
        if (dialogues.isEmpty()) return emptyList()

        val startTime = System.currentTimeMillis()
        val service = getService(settings)
        val targetLang = settings.targetLanguage
        val provider = providerTag(settings)

        val cacheKeys = dialogues.map { d ->
            val src = if (d.sourceLanguage == Language.AUTO) d.detectedLanguage else d.sourceLanguage
            buildCacheKey(provider, src.code, targetLang.code, d.originalText.trim())
        }

        val cachedMap = mutableMapOf<Int, String>()
        val toTranslateIndices = mutableListOf<Int>()

        dialogues.forEachIndexed { i, d ->
            val cached = cache.get(cacheKeys[i])
            if (!cached.isNullOrEmpty()) {
                cachedMap[i] = cached
            } else if (d.originalText.isNotBlank()) {
                toTranslateIndices.add(i)
            }
        }

        val newlyTranslated = mutableMapOf<Int, String>()

        if (toTranslateIndices.isNotEmpty()) {
            if (service is GeminiTranslationService) {
                toTranslateIndices.chunked(BATCH_SIZE).forEach { chunk ->
                    val chunkTexts = chunk.map { dialogues[it].originalText.trim() }
                    val result = service.translateBatch(chunkTexts, targetLang)
                    val translations = result.getOrNull()

                    if (translations != null && translations.size == chunk.size) {
                        chunk.forEachIndexed { k, idx ->
                            newlyTranslated[idx] = translations[k]
                        }
                    } else {
                        Log.w(TAG, "Batch chunk failed, falling back to parallel individual calls")
                        coroutineScope {
                            chunk.map { idx ->
                                async {
                                    val d = dialogues[idx]
                                    val src = if (d.sourceLanguage == Language.AUTO) d.detectedLanguage else d.sourceLanguage
                                    val r = translationSemaphore.withPermit {
                                        service.translate(d.originalText, src, targetLang)
                                    }
                                    idx to r.getOrNull()
                                }
                            }.awaitAll().forEach { (idx, text) ->
                                if (!text.isNullOrEmpty()) newlyTranslated[idx] = text
                            }
                        }
                    }
                }
            } else {
                coroutineScope {
                    toTranslateIndices.map { idx ->
                        async {
                            val d = dialogues[idx]
                            val src = if (d.sourceLanguage == Language.AUTO) d.detectedLanguage else d.sourceLanguage
                            val r = translationSemaphore.withPermit {
                                service.translate(d.originalText, src, targetLang)
                            }
                            idx to r.getOrNull()
                        }
                    }.awaitAll().forEach { (idx, text) ->
                        if (!text.isNullOrEmpty()) {
                            newlyTranslated[idx] = text
                        }
                    }
                }
            }

            newlyTranslated.forEach { (idx, text) ->
                cache.put(cacheKeys[idx], text)
                if (context != null && text.isNotEmpty() && text != dialogues[idx].originalText) {
                    val d = dialogues[idx]
                    val src = if (d.sourceLanguage == Language.AUTO) d.detectedLanguage else d.sourceLanguage
                    persistHistory(
                        context, d.originalText.trim(), text,
                        src.code, targetLang.code
                    )
                }
            }
        }

        val result = dialogues.mapIndexed { i, d ->
            val translated = cachedMap[i]
                ?: newlyTranslated[i]
                ?: d.originalText
            d.copy(translatedText = translated)
        }

        AnalyticsTracker.trackFeatureSuccess(
            "translation",
            System.currentTimeMillis() - startTime,
            "${dialogues.size} dialogues (${cachedMap.size} cached, ${newlyTranslated.size} new)"
        )

        return result
    }

    suspend fun translateImageWithGemini(
        bitmap: Bitmap,
        settings: UserSettings
    ): Result<List<DialogueBox>> {
        val apiKey = settings.customApiKey
        if (apiKey.isBlank()) {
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

    fun clearCache() {
        cache.evictAll()
    }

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
            Log.w(TAG, "Failed to persist history", e)
        }
    }
}