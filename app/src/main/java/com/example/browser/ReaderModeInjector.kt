package com.example.browser

/**
 * Injects CSS + JavaScript into a WebView to hide advertisements, 
 * navigation bars, sidebars, footers, and other non-essential UI 
 * elements, leaving only the main content visible.
 */
object ReaderModeInjector {

    /** JavaScript to hide non-essential elements. */
    private val HIDE_JS: String = """
        (function() {
            if (window.__readerModeActive) return;
            window.__readerModeActive = true;

            // Inject stylesheet
            var css = document.createElement('style');
            css.id = '__reader_mode_style';
            css.innerHTML = `
                /* Common ad and sidebar containers */
                [class*="ad-"], [class*="-ad"], [class*="ads-"],
                [id*="ad-"], [id*="-ad"], [id*="ads-"],
                [class*="advert"], [id*="advert"],
                [class*="banner"], [id*="banner"],
                [class*="promo"], [id*="promo"],
                [class*="sponsor"], [id*="sponsor"],
                [class*="popup"], [id*="popup"],
                [class*="modal"], [id*="modal"],
                [class*="overlay"], [id*="overlay"]:not([id*="content"]),
                [class*="sidebar"], [id*="sidebar"],
                [class*="side-bar"], [id*="side-bar"],
                [class*="comment"], [id*="comment"],
                [class*="disqus"], [id*="disqus"],
                [class*="related"], [id*="related"],
                [class*="recommend"], [id*="recommend"],
                [class*="social"], [id*="social"],
                [class*="newsletter"], [id*="newsletter"],
                [class*="subscribe"], [id*="subscribe"],
                [class*="cookie"], [id*="cookie"],
                [class*="consent"], [id*="consent"],
                [class*="gdpr"], [id*="gdpr"],
                [class*="chat"], [id*="chat"],
                [class*="floating"], [id*="floating"],
                [class*="sticky"], [id*="sticky"],
                iframe[src*="ads"], iframe[src*="doubleclick"],
                iframe[src*="googlesyndication"], iframe[src*="googleads"] {
                    display: none !important;
                    visibility: hidden !important;
                    height: 0 !important;
                    width: 0 !important;
                }

                /* Header, nav, footer */
                header, nav, footer,
                [role="banner"], [role="navigation"], [role="contentinfo"] {
                    display: none !important;
                }

                /* Body cleanup */
                body {
                    overflow-x: hidden !important;
                    margin: 0 !important;
                    padding: 0 !important;
                }

                /* Expand main content to full width */
                main, article, [role="main"],
                .content, .main, .article, .chapter, .reader, .viewer {
                    max-width: 100% !important;
                    width: 100% !important;
                    margin: 0 auto !important;
                    padding: 0 !important;
                }

                /* Manga/webtoon reader images should be full-width */
                .reader img, .viewer img, .chapter img,
                [class*="chapter"] img, [class*="reader"] img {
                    max-width: 100% !important;
                    height: auto !important;
                    display: block !important;
                    margin: 0 auto !important;
                }
            `;
            document.head.appendChild(css);

            // Also remove known ad scripts
            var scripts = document.querySelectorAll(
                'script[src*="ads"], script[src*="doubleclick"], ' +
                'script[src*="googlesyndication"], script[src*="googleads"]'
            );
            scripts.forEach(function(s) { s.remove(); });
        })();
    """.trimIndent()

    /** JavaScript to RESTORE the page (turn reader mode off). */
    private val RESTORE_JS: String = """
        (function() {
            window.__readerModeActive = false;
            var style = document.getElementById('__reader_mode_style');
            if (style) style.remove();
        })();
    """.trimIndent()

    /** JavaScript to block ad overlays and popups. */
    private val AD_BLOCK_JS: String = """
        (function() {
            if (window.__adBlockActive) return;
            window.__adBlockActive = true;

            var css = document.createElement('style');
            css.id = '__adblock_style';
            css.innerHTML = `
                [class*="popup"], [id*="popup"],
                [class*="overlay"], [id*="overlay"],
                [class*="modal"], [id*="modal"],
                [class*="interstitial"], [id*="interstitial"],
                [class*="ad-overlay"], [id*="ad-overlay"],
                [class*="ad-wrapper"], [id*="ad-wrapper"],
                [class*="sponsored"], [id*="sponsored"],
                [class*="adsbygoogle"], [id*="adsbygoogle"],
                iframe[src*="doubleclick"],
                iframe[src*="googlesyndication"],
                iframe[src*="googleads"],
                iframe[src*="adsystem"],
                iframe[src*="adservice"] {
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

            // Remove overlay elements that block interaction
            setInterval(function() {
                var overlays = document.querySelectorAll(
                    'div[style*="position: fixed"][style*="z-index: 9999"], ' +
                    'div[style*="position: fixed"][style*="z-index: 99999"]'
                );
                overlays.forEach(function(el) {
                    if (el.innerText && el.innerText.length > 500) return; // content
                    var bg = window.getComputedStyle(el).backgroundColor;
                    if (bg && bg !== 'rgba(0, 0, 0, 0)') {
                        el.remove();
                    }
                });
            }, 2000);
        })();
    """.trimIndent()

    /**
     * Balanced AdBlocker: blocks intrusive ads, allows static banners.
     * This respects website owners' revenue from non-intrusive ads.
     */
    fun getBalancedAdBlockScript(): String = """
        (function() {
            if (window.__balancedAdBlockActive) return;
            window.__balancedAdBlockActive = true;

            // ---- 1. CSS: block ONLY intrusive ad types ----
            var css = document.createElement('style');
            css.id = '__balanced_adblock_style';
            css.innerHTML = `
                /* POPUPS, INTERSTITIALS, OVERLAYS */
                [class*="popup"]:not([class*="banner"]),
                [id*="popup"]:not([id*="banner"]),
                [class*="interstitial"],
                [id*="interstitial"],
                [class*="overlay-ad"],
                [id*="overlay-ad"],
                [class*="modal-ad"],
                [id*="modal-ad"],
                [class*="lightbox"][class*="ad"],
                [class*="takeover"],
                [id*="takeover"],

                /* VIDEO ADS */
                [class*="preroll"],
                [id*="preroll"],
                [class*="midroll"],
                [id*="midroll"],
                [class*="video-ad"],
                [id*="video-ad"],
                [class*="videoAd"],
                .ytp-ad-module,
                .ytp-ad-overlay-container,
                .ytp-ad-player-overlay,
                .ytp-ad-image-overlay,
                .ytp-ad-progress-list,
                .video-ads,

                /* STICKY / FIXED / FLOATING OVERLAYS */
                [class*="sticky-ad"],
                [id*="sticky-ad"],
                [class*="fixed-ad"]:not([class*="banner"]),
                [id*="fixed-ad"]:not([id*="banner"]),
                [class*="floating-ad"]:not([class*="banner"]),
                [class*="anchor-ad"],
                [id*="anchor-ad"],

                /* AUTO-PLAYING VIDEO */
                [class*="autoplay-ad"],
                video[autoplay][class*="ad"],
                video[src*="doubleclick"],
                video[src*="adservice"],

                /* AD NETWORKS known for intrusive ads */
                iframe[src*="doubleclick.net"],
                iframe[src*="adsystem.com"],
                iframe[src*="adservice.google"],
                iframe[src*="adnxs.com"],
                iframe[src*="criteo.com"],
                iframe[src*="outbrain.com"],
                iframe[src*="taboola.com"],

                /* HIDDEN CLOSE BUTTON ADS */
                [class*="close-ad"],
                [id*="close-ad"] {
                    display: none !important;
                    visibility: hidden !important;
                    pointer-events: none !important;
                    opacity: 0 !important;
                    width: 0 !important;
                    height: 0 !important;
                }

                /* Force body scroll - ads often block it */
                body { overflow: auto !important; }
                html { overflow: auto !important; }
            `;
            document.head.appendChild(css);

            // ---- 2. Block popup windows ----
            var originalOpen = window.open;
            window.open = function(url, name, features) {
                // Silently block popups
                return null;
            };

            // ---- 3. Block YouTube video ads (only video, not banners) ----
            setInterval(function() {
                // Skip button
                var skipBtn = document.querySelector(
                    '.ytp-ad-skip-button, .ytp-ad-skip-button-modern, ' +
                    '.ytp-skip-ad-button, .ytp-ad-skip-button-container button'
                );
                if (skipBtn) skipBtn.click();

                // Speed through unskippable ads
                var adVideo = document.querySelector('.video-ads video, .ytp-ad-player-overlay video');
                if (adVideo) {
                    adVideo.muted = true;
                    adVideo.playbackRate = 16.0;
                    adVideo.currentTime = 9999;
                }

                // Remove overlay banner ads (YouTube specific)
                document.querySelectorAll(
                    '.ytp-ad-overlay-container, .ytp-ad-overlay-slot, .ytp-ad-image-overlay'
                ).forEach(function(el) { el.remove(); });
            }, 500);

            // ---- 4. MutationObserver: catch dynamically injected intrusive ads ----
            var observer = new MutationObserver(function(mutations) {
                mutations.forEach(function(mutation) {
                    mutation.addedNodes.forEach(function(node) {
                        if (node.nodeType !== 1) return;

                        var tag = node.tagName ? node.tagName.toLowerCase() : '';
                        var id = (node.id || '').toLowerCase();
                        var cls = (node.className && typeof node.className === 'string')
                            ? node.className.toLowerCase() : '';

                        // Block intrusive iframes (video ad networks)
                        if (tag === 'iframe') {
                            var src = (node.src || '').toLowerCase();
                            // Only block intrusive ad networks, NOT all ad iframes
                            if (src.indexOf('doubleclick.net') >= 0 ||
                                src.indexOf('adsystem.com') >= 0 ||
                                src.indexOf('adnxs.com') >= 0 ||
                                src.indexOf('criteo.com') >= 0 ||
                                src.indexOf('outbrain.com') >= 0 ||
                                src.indexOf('taboola.com') >= 0) {
                                try { node.remove(); } catch(e) {}
                                return;
                            }
                        }

                        // Block intrusive divs (popups, overlays)
                        var isIntrusive = 
                            cls.indexOf('popup') >= 0 ||
                            cls.indexOf('interstitial') >= 0 ||
                            cls.indexOf('overlay-ad') >= 0 ||
                            cls.indexOf('modal-ad') >= 0 ||
                            cls.indexOf('takeover') >= 0 ||
                            cls.indexOf('preroll') >= 0 ||
                            cls.indexOf('midroll') >= 0 ||
                            cls.indexOf('sticky-ad') >= 0 ||
                            cls.indexOf('anchor-ad') >= 0 ||
                            cls.indexOf('floating-ad') >= 0;
                        
                        // BUT do NOT block if it's a banner (revenue-friendly)
                        var isBanner = 
                            cls.indexOf('banner') >= 0 ||
                            cls.indexOf('adsbygoogle') >= 0 ||
                            cls.indexOf('ad-slot') >= 0 ||
                            cls.indexOf('ad-container') >= 0;

                        if (isIntrusive && !isBanner) {
                            try { node.remove(); } catch(e) {}
                        }
                    });
                });
            });

            observer.observe(document.documentElement, {
                childList: true,
                subtree: true
            });

            // ---- 5. Detect full-screen takeover ads ----
            setInterval(function() {
                // Any fixed-position element covering > 70% of viewport
                // that has "ad" in class/id -> block
                var elements = document.querySelectorAll('div, section, aside');
                var vw = window.innerWidth;
                var vh = window.innerHeight;
                var viewportArea = vw * vh;

                for (var i = 0; i < Math.min(elements.length, 200); i++) {
                    var el = elements[i];
                    var style = window.getComputedStyle(el);
                    
                    if (style.position === 'fixed' || style.position === 'absolute') {
                        var rect = el.getBoundingClientRect();
                        var area = rect.width * rect.height;
                        
                        // Large fixed element covering most of viewport
                        if (area > viewportArea * 0.7) {
                            var identifier = ((el.className || '') + ' ' + (el.id || '')).toLowerCase();
                            if (identifier.indexOf('ad') >= 0 &&
                                identifier.indexOf('banner') < 0 &&
                                identifier.indexOf('adsbygoogle') < 0) {
                                try { el.remove(); } catch(e) {}
                            }
                        }
                    }
                }
            }, 2000);

            console.log('Balanced AdBlock active');
        })();
    """.trimIndent()

    /**
     * Aggressive AdBlocker: blocks ALL ads including banners.
     */
    fun getAggressiveAdBlockScript(): String = """
        (function() {
            if (window.__aggressiveAdBlockActive) return;
            window.__aggressiveAdBlockActive = true;

            var css = document.createElement('style');
            css.id = '__aggressive_adblock_style';
            css.innerHTML = `
                [class*="ad"], [id*="ad"],
                [class*="ads"], [id*="ads"],
                [class*="advert"], [id*="advert"],
                [class*="sponsor"], [id*="sponsor"],
                [class*="promo"], [id*="promo"],
                [class*="banner"], [id*="banner"],
                [class*="popup"], [id*="popup"],
                [class*="overlay"], [id*="overlay"],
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

            window.open = function() { return null; };
        })();
    """.trimIndent()

    /** Returns the JS to run for enabling reader mode. */
    fun getEnableScript(): String = HIDE_JS

    /** Returns the JS to run for disabling reader mode. */
    fun getDisableScript(): String = RESTORE_JS

    /** Returns the JS to run for blocking ad overlays and popups. */
    fun getAdBlockScript(): String = AD_BLOCK_JS
}
