package com.example.adblock

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AdBlockManager {

    private val _blockedCount = MutableStateFlow(412)
    val blockedCount: StateFlow<Int> = _blockedCount.asStateFlow()

    private val adDomains = setOf(
        "doubleclick.net",
        "googleads.g.doubleclick.net",
        "pagead2.googlesyndication.com",
        "adservice.google.com",
        "adnxs.com",
        "criteo.com",
        "popads.net",
        "popcash.net",
        "adsterra.com",
        "propellerads.com",
        "exoclick.com",
        "trafficjunky.com",
        "juicyads.com",
        "mgid.com",
        "taboola.com",
        "outbrain.com",
        "clickadu.com",
        "adtrue.com",
        "admaven.com",
        "yadro.ru",
        "an.yandex.ru"
    )

    private val adPathKeywords = listOf(
        "/ads/", "/ad/", "banner", "popunder", "affiliate", "sponsor", "telemetry", "tracking"
    )

    fun isAdUrl(url: String?): Boolean {
        if (url == null) return false
        val uri = try {
            Uri.parse(url)
        } catch (_: Exception) {
            return false
        }
        val host = uri.host?.lowercase() ?: return false

        for (domain in adDomains) {
            if (host == domain || host.endsWith(".$domain")) {
                _blockedCount.value += 1
                return true
            }
        }

        val path = uri.path?.lowercase() ?: ""
        for (kw in adPathKeywords) {
            if (path.contains(kw)) {
                _blockedCount.value += 1
                return true
            }
        }

        return false
    }

    fun getAdHidingCss(): String {
        return """
            iframe[src*="ad"],
            iframe[id*="ad"],
            div[class*="banner"],
            div[id*="banner"],
            div[class*="ads"],
            div[id*="ads"],
            div[class*="sponsor"],
            div[id*="sponsor"],
            div[class*="pop"],
            div[id*="pop"],
            .ad-container,
            .advertisement,
            .top-ad,
            .bottom-ad,
            .floating-ad,
            #float_ad,
            #overlay-ad {
                display: none !important;
                visibility: hidden !important;
                height: 0 !important;
                pointer-events: none !important;
            }
        """.trimIndent()
    }

    fun getAdBlockJavascript(): String {
        val css = getAdHidingCss().replace("\n", " ").replace("\"", "\\\"")
        return """
            (function() {
                var style = document.createElement('style');
                style.type = 'text/css';
                style.innerHTML = "$css";
                document.head.appendChild(style);
                
                // Remove existing ad elements
                var selectors = [
                    'iframe[src*="ad"]', 'div[class*="banner"]', 'div[id*="banner"]',
                    'div[class*="ads"]', 'div[id*="ads"]', '.ad-container', '.advertisement'
                ];
                selectors.forEach(function(sel) {
                    var els = document.querySelectorAll(sel);
                    for (var i = 0; i < els.length; i++) {
                        els[i].remove();
                    }
                });
            })();
        """.trimIndent()
    }

    companion object {
        @Volatile
        private var INSTANCE: AdBlockManager? = null

        fun getInstance(): AdBlockManager {
            return INSTANCE ?: synchronized(this) {
                val instance = AdBlockManager()
                INSTANCE = instance
                instance
            }
        }
    }
}
