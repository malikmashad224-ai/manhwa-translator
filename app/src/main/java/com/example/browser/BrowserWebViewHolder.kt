package com.example.browser

import android.annotation.SuppressLint
import android.content.Context
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import java.io.File

object BrowserWebViewHolder {

    @SuppressLint("StaticFieldLeak")
    private var webView: WebView? = null

    @SuppressLint("SetJavaScriptEnabled")
    fun get(context: Context): WebView {
        val existing = webView
        if (existing != null) {
            // Detach from previous parent if attached
            (existing.parent as? ViewGroup)?.removeView(existing)
            return existing
        }

        // Ensure code cache directory paths exist so Chromium doesn't log missing dir warnings
        try {
            val cacheDir = context.applicationContext.cacheDir
            File(cacheDir, "WebView/Default/HTTP Cache/Code Cache/js").mkdirs()
            File(cacheDir, "WebView/Default/HTTP Cache/Code Cache/wasm").mkdirs()
        } catch (_: Exception) {}

        // Create new WebView using applicationContext to prevent activity leak
        val newWv = WebView(context.applicationContext).apply {
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            settings.cacheMode = WebSettings.LOAD_DEFAULT

            // Removing "; wv" improves compatibility with Google sign-in inside WebView
            val defaultUa = settings.userAgentString
            if (defaultUa != null) {
                settings.userAgentString = defaultUa.replace("; wv", "")
            }
        }
        webView = newWv
        return newWv
    }

    /** The WebView currently shown by SearchBrowserScreen (it creates its own WebView). */
    @SuppressLint("StaticFieldLeak")
    @Volatile
    private var active: WebView? = null

    fun register(wv: WebView?) {
        active = wv
    }

    fun peek(): WebView? = webView ?: active

    fun destroyPermanently() {
        webView?.let { wv ->
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.stopLoading()
            wv.clearHistory()
            wv.removeAllViews()
            wv.destroy()
        }
        webView = null
    }
}
