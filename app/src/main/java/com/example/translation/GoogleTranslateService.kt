package com.example.translation

import android.util.Log
import com.example.model.Language
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class GoogleTranslateService(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()
) : TranslationService {

    companion object {
        private const val TAG = "GoogleTranslateService"
    }

    override suspend fun translate(
        text: String,
        sourceLang: Language,
        targetLang: Language
    ): Result<String> = withContext(Dispatchers.IO) {
        if (text.isBlank()) return@withContext Result.success(text)

        val srcCode = if (sourceLang == Language.AUTO) "auto" else sourceLang.code
        val tgtCode = targetLang.code

        tryPrimary(text, srcCode, tgtCode)?.let { return@withContext Result.success(it) }
        tryFallback(text, srcCode, tgtCode)?.let { return@withContext Result.success(it) }

        Result.success(text)
    }

    private fun tryPrimary(text: String, srcCode: String, tgtCode: String): String? {
        return try {
            val url = "https://translate.googleapis.com/translate_a/single"
                .toHttpUrl()
                .newBuilder()
                .addQueryParameter("client", "gtx")
                .addQueryParameter("sl", srcCode)
                .addQueryParameter("tl", tgtCode)
                .addQueryParameter("dt", "t")
                .addQueryParameter("q", text)
                .build()

            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Android; Mobile)")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "Primary HTTP ${response.code}")
                    return null
                }
                val body = response.body?.string().orEmpty()
                val jsonArray = JSONArray(body)
                val sentences = jsonArray.optJSONArray(0) ?: return null
                if (sentences.length() == 0) return null

                val sb = StringBuilder()
                for (i in 0 until sentences.length()) {
                    val part = sentences.optJSONArray(i) ?: continue
                    sb.append(part.optString(0, ""))
                }
                sb.toString().trim().ifEmpty { null }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Primary translation failed", e)
            null
        }
    }

    private fun tryFallback(text: String, srcCode: String, tgtCode: String): String? {
        return try {
            val pair = "${if (srcCode == "auto") "en" else srcCode}|$tgtCode"
            val url = "https://api.mymemory.translated.net/get"
                .toHttpUrl()
                .newBuilder()
                .addQueryParameter("q", text)
                .addQueryParameter("langpair", pair)
                .build()

            val request = Request.Builder().url(url).build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "Fallback HTTP ${response.code}")
                    return null
                }
                val body = response.body?.string().orEmpty()
                val json = JSONObject(body)
                json.optJSONObject("responseData")
                    ?.optString("translatedText")
                    ?.takeIf { it.isNotBlank() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Fallback translation failed", e)
            null
        }
    }
}
