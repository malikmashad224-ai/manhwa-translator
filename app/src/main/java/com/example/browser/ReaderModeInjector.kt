package com.example.browser

import android.net.Uri
import android.webkit.WebView

object ReaderModeInjector {

    private val HIDE_JS: String = """
        (function() {
            if (window.__readerModeActive) return;
            window.__readerModeActive = true;

            var css = document.createElement('style');
            css.id = '__reader_mode_style';
            css.innerHTML = `
                header, nav, footer,
                [role="banner"], [role="navigation"], [role="contentinfo"] {
                    display: none !important;
                }
                body { overflow-x: hidden !important; }
                main, article, [role="main"],
                .content, .main, .article, .chapter, .reader, .viewer {
                    max-width: 100% !important;
                    width: 100% !important;
                    margin: 0 auto !important;
                    padding: 0 !important;
                }
            `;
            (document.head || document.documentElement).appendChild(css);
        })();
    """.trimIndent()

    private val RESTORE_JS: String = """
        (function() {
            window.__readerModeActive = false;
            var style = document.getElementById('__reader_mode_style');
            if (style) style.remove();
        })();
    """.trimIndent()

    private fun isTrustedDomain(url: String?): Boolean {
        if (url == null) return false
        val host = try {
            Uri.parse(url).host?.lowercase() ?: return false
        } catch (_: Throwable) {
            return false
        }

        return host == "google.com" ||
                host.endsWith(".google.com") ||
                host == "google.co" ||
                host.endsWith(".google.co") ||
                host.contains(".google.co.") ||
                host.startsWith("google.") ||
                host.startsWith("www.google.") ||
                host == "gstatic.com" ||
                host.endsWith(".gstatic.com") ||
                host == "googleapis.com" ||
                host.endsWith(".googleapis.com") ||
                host == "googleusercontent.com" ||
                host.endsWith(".googleusercontent.com")
    }

    fun applyAdBlockMode(view: WebView, mode: String) {
        view.evaluateJavascript(getAdBlockCleanupScript(), null)

        if (isTrustedDomain(view.url)) return

        val normalized = mode.lowercase()
        if (normalized == "off") return

        val script = when (normalized) {
            "aggressive" -> getAggressiveAdBlockScript()
            else -> getBalancedAdBlockScript()
        }
        view.evaluateJavascript(script, null)
    }

    private fun getAdBlockCleanupScript(): String = """
        (function() {
            window.__balancedAdBlockActive = false;
            window.__aggressiveAdBlockActive = false;
            window.__adBlockActive = false;

            ['__balanced_adblock_style', '__aggressive_adblock_style', '__adblock_style']
                .forEach(function(id) {
                    var el = document.getElementById(id);
                    if (el) el.remove();
                });

            if (window.__adBlockIntervalId) {
                clearInterval(window.__adBlockIntervalId);
                window.__adBlockIntervalId = null;
            }

            if (window.__originalWindowOpen) {
                window.open = window.__originalWindowOpen;
                window.__originalWindowOpen = null;
            }
        })();
    """.trimIndent()

    fun getBalancedAdBlockScript(): String = """
        (function() {
            if (window.__balancedAdBlockActive) return;
            window.__balancedAdBlockActive = true;

            var css = document.createElement('style');
            css.id = '__balanced_adblock_style';
            css.innerHTML = `
                ins.adsbygoogle:not(html):not(body):not(main):not([role="main"]),
                [id^="google_ads_"]:not(html):not(body):not(main):not([role="main"]),
                [class*="ad-banner"]:not(html):not(body):not(main):not([role="main"]),
                [id*="ad-banner"]:not(html):not(body):not(main):not([role="main"]),
                [class*="ad-overlay"]:not(html):not(body):not(main):not([role="main"]),
                [id*="ad-overlay"]:not(html):not(body):not(main):not([role="main"]),
                [class*="popup-ad"]:not(html):not(body):not(main):not([role="main"]),
                [id*="popup-ad"]:not(html):not(body):not(main):not([role="main"]),
                [class*="ad-popup"]:not(html):not(body):not(main):not([role="main"]),
                [id*="ad-popup"]:not(html):not(body):not(main):not([role="main"]),
                [class*="sticky-ad"]:not(html):not(body):not(main):not([role="main"]),
                [id*="sticky-ad"]:not(html):not(body):not(main):not([role="main"]),
                [class*="floating-ad"]:not(html):not(body):not(main):not([role="main"]),
                [id*="floating-ad"]:not(html):not(body):not(main):not([role="main"]),
                [class*="anchor-ad"]:not(html):not(body):not(main):not([role="main"]),
                [id*="anchor-ad"]:not(html):not(body):not(main):not([role="main"]),

                .ytp-ad-module,
                .ytp-ad-overlay-container,
                .ytp-ad-player-overlay,
                .ytp-ad-image-overlay,

                iframe[src*="doubleclick.net"],
                iframe[src*="adsystem.com"],
                iframe[src*="adnxs.com"],
                iframe[src*="criteo.com"],
                iframe[src*="outbrain.com"],
                iframe[src*="taboola.com"] {
                    display: none !important;
                    visibility: hidden !important;
                    pointer-events: none !important;
                }
            `;
            (document.head || document.documentElement).appendChild(css);

            if (window.__adBlockIntervalId) {
                clearInterval(window.__adBlockIntervalId);
            }
            window.__adBlockIntervalId = setInterval(function() {
                var skipBtn = document.querySelector(
                    '.ytp-ad-skip-button, .ytp-ad-skip-button-modern, ' +
                    '.ytp-skip-ad-button, .ytp-ad-skip-button-container button'
                );
                if (skipBtn) skipBtn.click();

                var adVideo = document.querySelector('.video-ads video, .ytp-ad-player-overlay video');
                if (adVideo) {
                    adVideo.muted = true;
                    adVideo.playbackRate = 16.0;
                    if (isFinite(adVideo.duration) && adVideo.duration > 0) {
                        adVideo.currentTime = adVideo.duration;
                    }
                }
            }, 800);
        })();
    """.trimIndent()

    fun getAggressiveAdBlockScript(): String = """
        (function() {
            if (window.__aggressiveAdBlockActive) return;
            window.__aggressiveAdBlockActive = true;

            var css = document.createElement('style');
            css.id = '__aggressive_adblock_style';
            css.innerHTML = `
                ins.adsbygoogle:not(html):not(body):not(main):not([role="main"]),
                [id^="google_ads_"]:not(html):not(body):not(main):not([role="main"]),
                [id^="div-gpt-ad"]:not(html):not(body):not(main):not([role="main"]),
                [class*="ad-banner"]:not(html):not(body):not(main):not([role="main"]),
                [class*="ad-wrapper"]:not(html):not(body):not(main):not([role="main"]),
                [class*="ad-container"]:not(html):not(body):not(main):not([role="main"]),
                [class*="advertisement"]:not(html):not(body):not(main):not([role="main"]),
                [class*="popup-ad"]:not(html):not(body):not(main):not([role="main"]),
                [id*="popup-ad"]:not(html):not(body):not(main):not([role="main"]),
                [class*="ad-popup"]:not(html):not(body):not(main):not([role="main"]),
                [id*="ad-popup"]:not(html):not(body):not(main):not([role="main"]),
                [class*="sticky-ad"]:not(html):not(body):not(main):not([role="main"]),
                [class*="floating-ad"]:not(html):not(body):not(main):not([role="main"]),
                iframe[src*="doubleclick"],
                iframe[src*="googlesyndication"],
                iframe[src*="googleads"],
                iframe[src*="adsystem"],
                iframe[src*="adservice"],
                iframe[src*="outbrain"],
                iframe[src*="taboola"],
                .ytp-ad-module {
                    display: none !important;
                    visibility: hidden !important;
                    pointer-events: none !important;
                }
            `;
            (document.head || document.documentElement).appendChild(css);
        })();
    """.trimIndent()

    fun getEnableScript(): String = HIDE_JS
    fun getDisableScript(): String = RESTORE_JS
}