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

        // Never block core Google Search / account / static CDN endpoints
        if (host == "www.google.com" || host == "google.com" ||
            host.endsWith(".gstatic.com") || host.endsWith(".googleapis.com")
        ) {
            return false
        }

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
            iframe[src*="doubleclick"]:not(html):not(body):not(main),
            iframe[src*="googlesyndication"]:not(html):not(body):not(main),
            ins.adsbygoogle:not(html):not(body):not(main),
            [id^="google_ads_"]:not(html):not(body):not(main),
            .ad-container:not(html):not(body):not(main):not([role="main"]),
            .advertisement:not(html):not(body):not(main):not([role="main"]),
            .top-ad:not(html):not(body):not(main),
            .bottom-ad:not(html):not(body):not(main),
            .floating-ad:not(html):not(body):not(main),
            #float_ad:not(html):not(body):not(main),
            #overlay-ad:not(html):not(body):not(main) {
                display: none !important;
                visibility: hidden !important;
                pointer-events: none !important;
            }
        """.trimIndent()
    }

    fun getAdBlockJavascript(): String {
        val css = getAdHidingCss().replace("\n", " ").replace("\"", "\\\"")
        return """
            (function() {
                if (document.getElementById('__adblock_mgr_style')) return;
                var style = document.createElement('style');
                style.id = '__adblock_mgr_style';
                style.type = 'text/css';
                style.innerHTML = "$css";
                (document.head || document.documentElement).appendChild(style);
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
