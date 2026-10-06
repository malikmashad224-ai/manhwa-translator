package com.example.translation

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.example.BuildConfig
import com.example.model.DialogueBox
import com.example.model.Language
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

class GeminiTranslationService(
    private val customApiKey: String = "",
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
) : TranslationService {

    companion object {
        private const val TAG = "GeminiTranslation"
        private const val MODEL = "gemini-2.5-flash"
        private const val BASE_URL =
            "https://generativelanguage.googleapis.com/v1beta/models"
        private const val MIN_REQUEST_GAP_MS = 4000L
    }

    private val googleFallback = GoogleTranslateService(client)

    @Volatile
    private var lastRequestTime = 0L

    val apiKey: String
        get() {
            if (customApiKey.isNotBlank()) return customApiKey
            return try {
                val field = BuildConfig::class.java.getField("GEMINI_API_KEY")
                field.get(null) as? String ?: ""
            } catch (_: Exception) {
                ""
            }
        }

    // =====================================================================
    //  TEXT TRANSLATION
    // =====================================================================

    override suspend fun translate(
        text: String,
        sourceLang: Language,
        targetLang: Language
    ): Result<String> = withContext(Dispatchers.IO) {
        val key = apiKey
        if (key.isBlank()) {
            Log.w(TAG, "No API key → using Google Translate fallback")
            return@withContext googleFallback.translate(text, sourceLang, targetLang)
        }

        try {
            enforceRateLimit()

            Log.d(TAG, "Gemini request: \"${text.take(30)}...\"")

            val prompt = buildTranslationPrompt(text, targetLang)
            val response = callGeminiText(key, prompt)

            if (response != null && response.isNotEmpty()) {
                Log.d(TAG, "Gemini OK: \"${text.take(30)}...\" → \"${response.take(30)}...\"")
                Result.success(response)
            } else {
                Log.w(TAG, "Gemini empty response → fallback")
                googleFallback.translate(text, sourceLang, targetLang)
            }
        } catch (e: RateLimitException) {
            Log.w(TAG, "Rate limit hit → Google Translate fallback")
            googleFallback.translate(text, sourceLang, targetLang)
        } catch (e: Exception) {
            // Bug 3 fix: log karo, chupao mat
            Log.e(TAG, "Gemini failed for: \"$text\"", e)
            googleFallback.translate(text, sourceLang, targetLang)
        }
    }

    // =====================================================================
    //  IMAGE TRANSLATION (Gemini Vision)
    // =====================================================================

    suspend fun translateImage(
        bitmap: Bitmap,
        targetLang: Language
    ): Result<List<DialogueBox>> = withContext(Dispatchers.IO) {
        val key = apiKey
        if (key.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Gemini API key is required for image translation")
            )
        }

        try {
            enforceRateLimit()

            // Compress karo — 85% quality, max 1600px (Gemini free tier me fast)
            val scaled = downscaleIfNeeded(bitmap, 1600)
            val bos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 85, bos)
            val base64 = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)

            if (scaled !== bitmap) scaled.recycle()

            val prompt = buildImagePrompt(targetLang)
            val responseText = callGeminiImage(key, prompt, base64)

            if (responseText == null) {
                return@withContext Result.failure(Exception("Gemini returned empty image response"))
            }

            val dialogues = parseImageResponse(responseText, bitmap)
            Log.d(TAG, "Gemini Vision detected ${dialogues.size} boxes")
            Result.success(dialogues)
        } catch (e: Exception) {
            Log.e(TAG, "Image translation failed", e)
            Result.failure(e)
        }
    }

    // =====================================================================
    //  INTERNAL — Gemini REST calls
    // =====================================================================

    private fun callGeminiText(key: String, prompt: String): String? {
        val jsonBody = JSONObject().apply {
            put("contents", JSONArray().apply {
                put(JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", prompt) })
                    })
                })
            })
        }

        val url = "$BASE_URL/$MODEL:generateContent?key=$key"
        val request = Request.Builder()
            .url(url)
            .post(jsonBody.toString().toRequestBody("application/json".toMediaType()))
            .build()

        // Bug 1 fix: response ko `use` block me rakho → auto-close
        client.newCall(request).execute().use { response ->
            if (response.code == 429) throw RateLimitException()
            if (!response.isSuccessful) {
                Log.e(TAG, "HTTP ${response.code}: ${response.body?.string()}")
                return null
            }
            val body = response.body?.string().orEmpty()
            return extractTextFromResponse(body)
        }
    }

    private fun callGeminiImage(key: String, prompt: String, base64: String): String? {
        val jsonBody = JSONObject().apply {
            put("contents", JSONArray().apply {
                put(JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", prompt) })
                        put(JSONObject().apply {
                            put("inline_data", JSONObject().apply {
                                put("mime_type", "image/jpeg")
                                put("data", base64)
                            })
                        })
                    })
                })
            })
        }

        val url = "$BASE_URL/$MODEL:generateContent?key=$key"
        val request = Request.Builder()
            .url(url)
            .post(jsonBody.toString().toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(request).execute().use { response ->
            if (response.code == 429) throw RateLimitException()
            if (!response.isSuccessful) {
                Log.e(TAG, "Image HTTP ${response.code}")
                return null
            }
            val body = response.body?.string().orEmpty()
            return extractTextFromResponse(body)
        }
    }

    private fun extractTextFromResponse(body: String): String? {
        return try {
            val json = JSONObject(body)
            val candidates = json.optJSONArray("candidates") ?: return null
            if (candidates.length() == 0) return null
            val parts = candidates.getJSONObject(0)
                .optJSONObject("content")
                ?.optJSONArray("parts") ?: return null
            if (parts.length() == 0) return null
            parts.getJSONObject(0).optString("text", "").trim().ifEmpty { null }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse Gemini response", e)
            null
        }
    }

    // =====================================================================
    //  PROMPTS
    // =====================================================================

    private fun buildTranslationPrompt(text: String, targetLang: Language): String {
        return """
            You are a professional manhwa, webtoon, and manga translator.

            Translate the following dialogue into natural, fluent ${targetLang.displayName}.

            RULES:
            - Preserve comic tone, punchiness, and character emotions.
            - Keep sound effects as sound effects (e.g. "SLAM!" stays "SLAM!").
            - Preserve honorifics when culturally relevant (-san, -ssi, oppa, etc.).
            - Do NOT add explanations, notes, or quotation marks.
            - Return ONLY the translated text.

            Original dialogue:
            $text
        """.trimIndent()
    }

    private fun buildImagePrompt(targetLang: Language): String {
        return """
            You are a professional comic OCR and translator.

            Detect all dialogue boxes and speech bubbles in this manhwa/manga image.
            Translate each detected text into ${targetLang.displayName}.

            Return a JSON array of objects with keys:
            - "box_2d": [ymin, xmin, ymax, xmax] — normalized 0-1000
            - "original": string — the original text
            - "translated": string — the translation

            Return ONLY the raw JSON array, no markdown, no explanations.
        """.trimIndent()
    }

    // =====================================================================
    //  PARSING
    // =====================================================================

    private fun parseImageResponse(text: String, bitmap: Bitmap): List<DialogueBox> {
        val dialogues = mutableListOf<DialogueBox>()
        try {
            val cleanJson = text.substringAfter("[").substringBeforeLast("]")
            val array = JSONArray("[$cleanJson]")

            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val box2d = obj.optJSONArray("box_2d") ?: continue
                if (box2d.length() < 4) continue

                val ymin = box2d.getInt(0) * bitmap.height / 1000
                val xmin = box2d.getInt(1) * bitmap.width / 1000
                val ymax = box2d.getInt(2) * bitmap.height / 1000
                val xmax = box2d.getInt(3) * bitmap.width / 1000

                val orig = obj.optString("original", "")
                val trans = obj.optString("translated", "")
                if (orig.isEmpty()) continue

                dialogues.add(
                    DialogueBox(
                        id = java.util.UUID.randomUUID().toString(),
                        rect = android.graphics.Rect(xmin, ymin, xmax, ymax),
                        originalText = orig,
                        translatedText = trans,
                        sourceLanguage = Language.AUTO,
                        detectedLanguage = Language.detectFromText(orig),
                        backgroundColor = android.graphics.Color.WHITE,
                        textColor = android.graphics.Color.BLACK
                    )
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse image response", e)
        }
        return dialogues
    }

    // =====================================================================
    //  HELPERS
    // =====================================================================

    /** Free tier allows 15 req/min -> 4 second minimum gap between requests. */
    private suspend fun enforceRateLimit() {
        val now = System.currentTimeMillis()
        val elapsed = now - lastRequestTime
        if (elapsed < MIN_REQUEST_GAP_MS) {
            delay(MIN_REQUEST_GAP_MS - elapsed)
        }
        lastRequestTime = System.currentTimeMillis()
    }

    private fun downscaleIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxDim && h <= maxDim) return bitmap

        val scale = maxDim.toFloat() / maxOf(w, h)
        val newW = (w * scale).toInt()
        val newH = (h * scale).toInt()
        return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
    }

    class RateLimitException : Exception("Gemini rate limit (429) reached")
}