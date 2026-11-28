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
            document.head.appendChild(css);
        })();
    """.trimIndent()

    private val RESTORE_JS: String = """
        (function() {
            window.__readerModeActive = false;
            var style = document.getElementById('__reader_mode_style');
            if (style) style.remove();
        })();
    """.trimIndent()

    /**
     * FIX 5: Proper host-based trust check.
     *
     * Purana code: lower.contains("google.com/search") || lower.contains("google.co")
     * Problem: "google.co" already "google.com" mein match karta hai,
     * aur "mygoogle.co" / "fake-google.company" bhi match ho jaate hain.
     *
     * Naya code: Uri.parse se host nikalta hai, phir exact / suffix match karta hai.
     */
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
                host.endsWith(".google.co.uk") ||
                host.endsWith(".google.co.in") ||
                host.endsWith(".google.co.jp") ||
                host == "gstatic.com" ||
                host.endsWith(".gstatic.com") ||
                host == "googleapis.com" ||
                host.endsWith(".googleapis.com")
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
                [class*="ad-banner"], [id*="ad-banner"],
                [class*="ad-wrapper"], [id*="ad-wrapper"],
                [class*="ad-overlay"], [id*="ad-overlay"],
                [class*="ad-container"], [id*="ad-container"],
                [class*="advertisement"], [id*="advertisement"],
                [class*="interstitial"], [id*="interstitial"],
                [class*="preroll"], [id*="preroll"],
                [class*="midroll"], [id*="midroll"],
                [class*="popup-ad"], [id*="popup-ad"],
                [class*="ad-popup"], [id*="ad-popup"],
                [class*="modal-ad"], [id*="modal-ad"],
                [class*="sticky-ad"], [id*="sticky-ad"],
                [class*="floating-ad"], [id*="floating-ad"],
                [class*="anchor-ad"], [id*="anchor-ad"],

                .ytp-ad-module,
                .ytp-ad-overlay-container,
                .ytp-ad-player-overlay,
                .ytp-ad-image-overlay,
                .video-ads,

                iframe[src*="doubleclick.net"],
                iframe[src*="adsystem.com"],
                iframe[src*="adnxs.com"],
                iframe[src*="criteo.com"],
                iframe[src*="outbrain.com"],
                iframe[src*="taboola.com"] {
                    display: none !important;
                    visibility: hidden !important;
                    pointer-events: none !important;
                    opacity: 0 !important;
                    width: 0 !important;
                    height: 0 !important;
                }

                body { overflow: auto !important; }
                html { overflow: auto !important; }
            `;
            document.head.appendChild(css);

            if (!window.__originalWindowOpen) {
                window.__originalWindowOpen = window.open;
            }
            window.open = function() { return null; };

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
                    adVideo.currentTime = 9999;
                }
            }, 500);
        })();
    """.trimIndent()

    /**
     * FIX 2 (continued): Aggressive selectors.
     *
     * Purana: [class*="popup"], [id*="popup"] — manga chapter menu bhi hide ho jata tha.
     * Ab: sirf specific ad-popup combinations.
     *
     * Purana: [class*="ad-"], [class*="-ad"] — read-more, head-line, thread-item bhi match hote the.
     * Ab: word-boundary style (^=, $=, space-prefixed).
     */
    fun getAggressiveAdBlockScript(): String = """
        (function() {
            if (window.__aggressiveAdBlockActive) return;
            window.__aggressiveAdBlockActive = true;

            var css = document.createElement('style');
            css.id = '__aggressive_adblock_style';
            css.innerHTML = `
                [class^="ad-"], [class^="ads-"],
                [class$="-ad"], [class$="-ads"],
                [class*=" ad-"], [class*=" ads-"],
                [class*="-ad "], [class*="-ads "],
                [class*="advert"], [id*="advert"],
                [class*="sponsor"], [id*="sponsor"],
                [class*="popup-ad"], [id*="popup-ad"],
                [class*="ad-popup"], [id*="ad-popup"],
                iframe[src*="doubleclick"],
                iframe[src*="googlesyndication"],
                iframe[src*="googleads"],
                iframe[src*="adsystem"],
                iframe[src*="adservice"],
                .adsbygoogle,
                .ytp-ad-module {
                    display: none !important;
                    visibility: hidden !important;
                }
                body { overflow: auto !important; }
            `;
            document.head.appendChild(css);

            if (!window.__originalWindowOpen) {
                window.__originalWindowOpen = window.open;
            }
            window.open = function() { return null; };
        })();
    """.trimIndent()

    fun getEnableScript(): String = HIDE_JS
    fun getDisableScript(): String = RESTORE_JS
}