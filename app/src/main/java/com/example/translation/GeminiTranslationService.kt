package com.example.translation

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.example.BuildConfig
import com.example.model.DialogueBox
import com.example.model.Language
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    private val client: OkHttpClient = SHARED_CLIENT
) : TranslationService {

    companion object {
        private const val TAG = "GeminiTranslation"
        // FIX 1: Verified stable model ID (June 2025 → Oct 2026 support)
        private const val MODEL = "gemini-2.5-flash"
        private const val BASE_URL =
            "https://generativelanguage.googleapis.com/v1beta/models"
        private const val MIN_REQUEST_GAP_MS = 500L
        private const val BATCH_CHUNK_SIZE = 25

        val SHARED_CLIENT: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .build()
        }

        private val rateLimitMutex = Mutex()
        private var nextAllowedSlotMs = 0L

        @Volatile
        private var cachedBuildConfigKey: String? = null
    }

    private val googleFallback = GoogleTranslateService(client)

    val apiKey: String
        get() {
            if (customApiKey.isNotBlank()) return customApiKey

            cachedBuildConfigKey?.let { return it }

            val candidateNames = arrayOf("GEMINI_API_KEY", "GEMINI_KEY", "API_KEY")
            var resolved = ""

            for (name in candidateNames) {
                try {
                    val field = BuildConfig::class.java.getDeclaredField(name)
                    field.isAccessible = true
                    val value = field.get(null) as? String
                    if (!value.isNullOrBlank()) {
                        resolved = value
                        break
                    }
                } catch (_: NoSuchFieldException) {
                    // try next
                } catch (e: Throwable) {
                    Log.w(TAG, "Reflection failed for $name", e)
                }
            }

            if (resolved.isBlank()) {
                Log.e(
                    TAG,
                    "GEMINI_API_KEY missing in BuildConfig. " +
                    "Add buildConfigField in build.gradle.kts AND add ProGuard rule: " +
                    "-keepclassmembers class com.example.BuildConfig { public static final java.lang.String *; }"
                )
            }

            cachedBuildConfigKey = resolved
            return resolved
        }

    override suspend fun translate(
        text: String,
        sourceLang: Language,
        targetLang: Language
    ): Result<String> = withContext(Dispatchers.IO) {
        val key = apiKey
        if (key.isBlank()) {
            return@withContext googleFallback.translate(text, sourceLang, targetLang)
        }

        try {
            enforceRateLimit()
            val prompt = buildTranslationPrompt(text, targetLang)
            val response = callGeminiText(key, prompt)

            if (!response.isNullOrEmpty()) {
                Result.success(response)
            } else {
                googleFallback.translate(text, sourceLang, targetLang)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: RateLimitException) {
            Log.w(TAG, "Rate limit hit → Google Translate fallback")
            googleFallback.translate(text, sourceLang, targetLang)
        } catch (e: Exception) {
            Log.e(TAG, "Gemini failed for: \"$text\"", e)
            googleFallback.translate(text, sourceLang, targetLang)
        }
    }

    suspend fun translateBatch(
        texts: List<String>,
        targetLang: Language
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        if (texts.isEmpty()) return@withContext Result.success(emptyList())

        val key = apiKey
        if (key.isBlank()) {
            return@withContext Result.failure(Exception("No API key provided"))
        }

        try {
            val allTranslations = mutableListOf<String>()

            for (chunk in texts.chunked(BATCH_CHUNK_SIZE)) {
                enforceRateLimit()
                val chunkResult = translateChunk(key, chunk, targetLang)
                if (chunkResult.isSuccess) {
                    allTranslations.addAll(chunkResult.getOrThrow())
                } else {
                    return@withContext Result.failure(
                        chunkResult.exceptionOrNull() ?: Exception("Batch chunk failed")
                    )
                }
            }

            if (allTranslations.size != texts.size) {
                return@withContext Result.failure(
                    Exception("Size mismatch: expected ${texts.size}, got ${allTranslations.size}")
                )
            }

            Result.success(allTranslations)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Batch translation failed", e)
            Result.failure(e)
        }
    }

    private suspend fun translateChunk(
        key: String,
        texts: List<String>,
        targetLang: Language
    ): Result<List<String>> {
        val numbered = texts.mapIndexed { i, t -> "${i + 1}. $t" }.joinToString("\n")

        val prompt = """
You are a professional manhwa/manga translator.

Translate each numbered line below into ${targetLang.displayName}.

CRITICAL RULES:
- Output EXACTLY ${texts.size} lines, numbered 1 through ${texts.size}.
- Format: "1. <translation>" (number, period, space, translation).
- Do NOT use markdown formatting like **bold** or ## headers.
- Preserve honorifics (-san, -ssi, oppa, hyung, etc.).
- Preserve sound effects (SLAM!, THUD!, GASP!).
- Do NOT output explanations, introductory text, quotes, or markdown codeblocks.
- Translate every line without skipping.

Lines:
$numbered
        """.trimIndent()

        val response = callGeminiText(key, prompt)
            ?: return Result.failure(Exception("Empty batch response"))

        val resultMap = mutableMapOf<Int, String>()
        var currentIdx = -1
        // FIX 4: Markdown-tolerant regex.
        // Handles: "1. text", "**1.** text", "## 1. text", "- 1. text", "_1._ text"
        val lineRegex = Regex("^[\\*#_\\-\\s]*(\\d+)[\\.\\)]\\s*\\*{0,2}\\s*(.*)$")

        for (rawLine in response.lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("```")) continue

            val match = lineRegex.find(trimmed)
            if (match != null) {
                val num = match.groupValues[1].toIntOrNull() ?: -1
                val content = match.groupValues[2].trim().trimEnd('*').trim()
                if (num in 1..texts.size) {
                    currentIdx = num
                    resultMap[currentIdx] = content
                }
            } else if (currentIdx in 1..texts.size) {
                resultMap[currentIdx] = "${resultMap[currentIdx]} $trimmed"
            }
        }

        val hasAll = (1..texts.size).all { resultMap.containsKey(it) }
        if (!hasAll) {
            Log.w(TAG, "Chunk parse mismatch: expected ${texts.size}, parsed ${resultMap.size}")
            return Result.failure(Exception("Chunk parse mismatch: missing lines"))
        }

        val orderedList = (1..texts.size).map { resultMap[it].orEmpty() }
        return Result.success(orderedList)
    }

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

            val scaled = downscaleIfNeeded(bitmap, 1600)
            val bos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 85, bos)
            val base64 = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
            if (scaled !== bitmap) scaled.recycle()

            val prompt = buildImagePrompt(targetLang)
            val responseText = callGeminiImage(key, prompt, base64)

            if (responseText == null) {
                return@withContext Result.failure(Exception("Empty image response"))
            }

            val dialogues = parseImageResponse(responseText, bitmap)
            Result.success(dialogues)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Image translation failed", e)
            Result.failure(e)
        }
    }

    private fun callGeminiText(key: String, prompt: String): String? {
        val jsonBody = JSONObject().apply {
            put("contents", JSONArray().apply {
                put(JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", prompt) })
                    })
                })
            })
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.2)
                put("maxOutputTokens", 8192)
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
                Log.e(TAG, "HTTP error: ${response.code} — model=$MODEL")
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
            if (!response.isSuccessful) return null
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
            Log.e(TAG, "Failed to parse response", e)
            null
        }
    }

    private fun buildTranslationPrompt(text: String, targetLang: Language): String {
        return """
            You are a professional manhwa/manga translator.

            Translate the following dialogue into natural, fluent ${targetLang.displayName}.

            RULES:
            - Preserve comic tone, punchiness, and character emotions.
            - Keep sound effects as sound effects.
            - Preserve honorifics when culturally relevant.
            - Do NOT add explanations, notes, or quotation marks.
            - Return ONLY the translated text.

            Original dialogue:
            $text
        """.trimIndent()
    }

    private fun buildImagePrompt(targetLang: Language): String {
        return """
            You are a professional comic OCR and translator.
            Detect all dialogue boxes and speech bubbles in this image.
            Translate each detected text into ${targetLang.displayName}.
            Return a JSON array with keys: "box_2d" ([ymin,xmin,ymax,xmax] 0-1000),
            "original", "translated". Return ONLY the raw JSON array.
        """.trimIndent()
    }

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
            Log.e(TAG, "Parse image response failed", e)
        }
        return dialogues
    }

    private suspend fun enforceRateLimit() {
        val waitMs = rateLimitMutex.withLock {
            val now = System.currentTimeMillis()
            val scheduled = if (nextAllowedSlotMs == 0L) now
                            else maxOf(now, nextAllowedSlotMs)
            val wait = (scheduled - now).coerceAtLeast(0L)
            nextAllowedSlotMs = scheduled + MIN_REQUEST_GAP_MS
            wait
        }
        if (waitMs > 0L) delay(waitMs)
    }

    private fun downscaleIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxDim && h <= maxDim) return bitmap
        val scale = maxDim.toFloat() / maxOf(w, h)
        return Bitmap.createScaledBitmap(bitmap, (w * scale).toInt(), (h * scale).toInt(), true)
    }

    class RateLimitException : Exception("Gemini rate limit (429) reached")
}