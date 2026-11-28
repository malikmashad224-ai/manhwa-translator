package com.example.browser

import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import com.example.model.DialogueBox
import com.example.model.Language
import com.example.model.UserSettings
import com.example.translation.TranslationManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume

/**
 * Translates a web page IN PLACE: reads the text nodes from the page, translates them,
 * and writes the translation back. The page keeps its own layout, fonts and table lines.
 *
 * Usage (from a coroutine):
 *   val count = WebPageTranslator.translate(webView, translationManager, settings)
 *   WebPageTranslator.restore(webView)   // show the original text again
 *
 * Keep ONE TranslationManager instance so its cache is reused.
 */
object WebPageTranslator {

    /** Max text pieces per run. Pieces closest to the visible area are translated first. */
    private const val MAX_NODES = 300

    private val COLLECT_JS = """
        (function() {
          try {
            if (!document.body) return "[]";
            window.__mtNodes = [];
            var out = [];
            var skip = /^(SCRIPT|STYLE|NOSCRIPT|TEXTAREA|CODE|PRE|SVG|INPUT|SELECT|OPTION)$/i;
            var hasLetter = /\p{L}/u;
            var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null);
            var n;
            while ((n = walker.nextNode())) {
              if (n.__mtDone) continue;
              var s = n.nodeValue;
              if (!s || !hasLetter.test(s)) continue;
              var p = n.parentElement;
              if (!p || skip.test(String(p.tagName).toUpperCase())) continue;
              if (p.closest && p.closest('[translate="no"], .notranslate')) continue;
              if (p.getClientRects().length === 0) continue;
              var r = p.getBoundingClientRect();
              var idx = window.__mtNodes.length;
              window.__mtNodes.push(n);
              out.push({i: idx, t: s, y: r.top});
            }
            out.sort(function(a, b) { return Math.abs(a.y) - Math.abs(b.y); });
            return JSON.stringify(out);
          } catch (e) { return "[]"; }
        })();
    """.trimIndent()

    private val RESTORE_JS = """
        (function() {
          try {
            var d = window.__mtDone || [];
            for (var i = 0; i < d.length; i++) {
              var n = d[i];
              if (n.__mtOrig !== undefined) {
                n.nodeValue = n.__mtOrig;
                n.__mtDone = false;
                delete n.__mtOrig;
              }
            }
            window.__mtDone = [];
            return d.length;
          } catch (e) { return -1; }
        })();
    """.trimIndent()

    private fun applyJs(pairs: JSONArray): String {
        val data = JSONObject.quote(pairs.toString())
        return "(function(){try{var a=JSON.parse($data);" + """
            var nodes = window.__mtNodes || [];
            window.__mtDone = window.__mtDone || [];
            for (var k = 0; k < a.length; k++) {
              var it = a[k];
              var n = nodes[it[0]];
              if (!n || !n.parentNode) continue;
              var o = n.nodeValue;
              var lead = (o.match(/^\s*/) || [''])[0];
              var trail = (o.match(/\s*${'$'}/) || [''])[0];
              n.__mtOrig = o;
              n.__mtDone = true;
              n.nodeValue = lead + it[1] + trail;
              window.__mtDone.push(n);
            }
            return a.length;
          }catch(e){return -1;}})();
        """.trimIndent()
    }

    private suspend fun WebView.evalJs(script: String): String? =
        suspendCancellableCoroutine { cont ->
            Handler(Looper.getMainLooper()).post {
                try {
                    evaluateJavascript(script) { if (cont.isActive) cont.resume(it) }
                } catch (e: Exception) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }

    private fun decodeJsString(raw: String?): String? {
        if (raw == null || raw == "null") return null
        return try {
            val v = JSONTokener(raw).nextValue()
            if (v is String) v else null
        } catch (_: Exception) {
            null
        }
    }

    private fun isMostlyLatin(text: String): Boolean {
        var letters = 0
        var latin = 0
        for (ch in text) {
            if (!ch.isLetter()) continue
            letters++
            val c = ch.code
            if ((c in 'A'.code..'Z'.code) || (c in 'a'.code..'z'.code) || c in 0x00C0..0x024F) latin++
        }
        return letters > 0 && latin.toFloat() / letters >= 0.8f
    }

    private fun shouldSkip(text: String, detected: Language, settings: UserSettings): Boolean {
        val target = settings.targetLanguage
        if (target == Language.AUTO) return false
        if (detected != Language.AUTO && detected == target) return true
        if (target == Language.ENGLISH && isMostlyLatin(text)) {
            val src = settings.sourceLanguage
            if (src == Language.AUTO || src == Language.KOREAN ||
                src == Language.CHINESE || src == Language.JAPANESE || src == Language.ENGLISH
            ) return true
        }
        return false
    }

    /** Returns how many text pieces were translated. Call from any coroutine. */
    suspend fun translate(
        webView: WebView,
        manager: TranslationManager,
        settings: UserSettings
    ): Int {
        val raw = decodeJsString(webView.evalJs(COLLECT_JS)) ?: return 0
        val arr = JSONArray(raw)

        val boxes = ArrayList<DialogueBox>()
        for (k in 0 until minOf(arr.length(), MAX_NODES)) {
            val o = arr.getJSONObject(k)
            val text = o.getString("t").trim()
            if (text.isEmpty()) continue
            val detected = Language.detectFromText(text)
            if (shouldSkip(text, detected, settings)) continue

            val effective = when {
                detected != Language.AUTO -> detected
                isMostlyLatin(text) -> Language.ENGLISH
                else -> Language.KOREAN
            }
            boxes.add(
                DialogueBox(
                    id = o.getInt("i").toString(),
                    rect = Rect(0, 0, 1, 1),
                    originalText = text,
                    sourceLanguage = Language.AUTO,
                    detectedLanguage = effective
                )
            )
        }
        if (boxes.isEmpty()) return 0

        val translated = withContext(Dispatchers.IO) {
            manager.translateDialogues(boxes, settings)
        }

        val pairs = JSONArray()
        var count = 0
        for (b in translated) {
            val t = b.translatedText.trim()
            if (t.isEmpty() || t.equals(b.originalText, ignoreCase = true)) continue
            pairs.put(JSONArray().put(b.id.toInt()).put(t))
            count++
        }
        if (count == 0) return 0

        webView.evalJs(applyJs(pairs))
        return count
    }

    /** Puts the original text back. */
    suspend fun restore(webView: WebView) {
        webView.evalJs(RESTORE_JS)
    }
}
