package com.example.translation

import com.example.model.Language
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class GoogleTranslateService(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()
) : TranslationService {

    override suspend fun translate(
        text: String,
        sourceLang: Language,
        targetLang: Language
    ): Result<String> = withContext(Dispatchers.IO) {
        if (text.isBlank()) return@withContext Result.success(text)

        val srcCode = if (sourceLang == Language.AUTO) "auto" else sourceLang.code
        val tgtCode = targetLang.code

        try {
            val encodedText = URLEncoder.encode(text, "UTF-8")
            val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=$srcCode&tl=$tgtCode&dt=t&q=$encodedText"

            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Android; Mobile)")
                .build()

            val response = client.newCall(request).execute()
            if (response.isSuccessful) {
                val body = response.body?.string().orEmpty()
                val jsonArray = JSONArray(body)
                val sentences = jsonArray.optJSONArray(0)
                if (sentences != null && sentences.length() > 0) {
                    val sb = StringBuilder()
                    for (i in 0 until sentences.length()) {
                        val part = sentences.optJSONArray(i)
                        if (part != null) {
                            val trans = part.optString(0, "")
                            sb.append(trans)
                        }
                    }
                    val finalResult = sb.toString().trim()
                    if (finalResult.isNotEmpty()) {
                        return@withContext Result.success(finalResult)
                    }
                }
            }
        } catch (_: Exception) {
            // Try fallback
        }

        // Fallback: MyMemory API
        try {
            val encodedText = URLEncoder.encode(text, "UTF-8")
            val pair = "${if (srcCode == "auto") "en" else srcCode}|$tgtCode"
            val fallbackUrl = "https://api.mymemory.translated.net/get?q=$encodedText&langpair=$pair"

            val request = Request.Builder().url(fallbackUrl).build()
            val response = client.newCall(request).execute()
            if (response.isSuccessful) {
                val body = response.body?.string().orEmpty()
                val json = JSONObject(body)
                val match = json.optJSONObject("responseData")?.optString("translatedText")
                if (!match.isNullOrBlank()) {
                    return@withContext Result.success(match)
                }
            }
        } catch (e: Exception) {
            return@withContext Result.failure(e)
        }

        Result.success(text)
    }
}
