package com.example.ui.screens

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Translate
import com.example.data.database.Bookmark
import com.example.ui.components.BookmarkListModal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.adblock.AdBlockManager
import com.example.browser.AutofillBridge
import com.example.browser.BrowserWebViewHolder
import com.example.browser.ReaderModeInjector
import com.example.data.SettingsRepository
import com.example.data.database.AppDatabase
import com.example.data.database.BrowserTab
import com.example.data.database.SavedPassword
import com.example.data.database.TabGroup
import com.example.ui.components.PasswordManagerModal
import com.example.ui.components.TabSwitcherModal
import com.example.ui.components.parseHexColor
import com.example.ui.theme.MangaAccent
import com.example.ui.theme.MangaBackground
import com.example.ui.theme.MangaCardBorder
import com.example.ui.theme.MangaDark
import com.example.ui.theme.MangaPrimary
import com.example.ui.theme.MangaSecondary
import com.example.ui.theme.MangaSurface
import com.example.ui.theme.MangaSurfaceVariant
import com.example.ui.theme.MangaTextPrimary
import com.example.ui.theme.MangaTextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.net.URLEncoder
import java.util.UUID

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SearchBrowserScreen(
    settingsRepository: SettingsRepository,
    onTranslatePage: (Bitmap?) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { AppDatabase.getInstance(context) }
    val browserDao = db.browserDao()
    val passwordDao = db.passwordDao()
    val bookmarkDao = db.bookmarkDao()
    val dbBookmarks by bookmarkDao.getAllBookmarks().collectAsState(initial = emptyList())
    var showBookmarkList by remember { mutableStateOf(false) }
    var isCurrentPageBookmarked by remember { mutableStateOf(false) }

    val adBlockManager = remember { AdBlockManager.getInstance() }
    val blockedCount by adBlockManager.blockedCount.collectAsState()

    val dbTabs by browserDao.getAllTabs().collectAsState(initial = emptyList())
    val dbGroups by browserDao.getAllGroups().collectAsState(initial = emptyList())

    val openTabs = remember { mutableStateListOf<BrowserTab>() }
    val tabGroups = remember { mutableStateListOf<TabGroup>() }
    var activeTabId by rememberSaveable { mutableStateOf("") }
    var currentLoadedTabId by remember { mutableStateOf<String?>(null) }

    var currentUrl by rememberSaveable { mutableStateOf("https://rawkuma.com") }
    var searchInput by remember { mutableStateOf("https://www.google.com") }
    var webProgress by remember { mutableIntStateOf(100) }
    var isLoading by remember { mutableStateOf(false) }
    var scrollProgress by remember { mutableFloatStateOf(0f) }
    var webContentHeight by remember { mutableIntStateOf(1) }

    LaunchedEffect(currentUrl, dbBookmarks) {
        isCurrentPageBookmarked = dbBookmarks.any { it.url == currentUrl }
    }

    var showTabSwitcher by remember { mutableStateOf(false) }
    var showPasswordManager by remember { mutableStateOf(false) }
    val settings by settingsRepository.settings.collectAsState()
    var readerModeActive by remember { mutableStateOf(settings.readerModeEnabled) }

    var showSavePasswordPrompt by remember { mutableStateOf<SavedPassword?>(null) }
    var matchingAutofillLogins by remember { mutableStateOf<List<SavedPassword>>(emptyList()) }

    val webViewRef = remember { mutableStateOf<WebView?>(null) }
    var currentWebView by remember { mutableStateOf<WebView?>(null) }

    val searchShortcuts = listOf(
        "Google" to "https://www.google.com",
        "Naver Comic" to "https://comic.naver.com/webtoon",
        "Kakao Page" to "https://page.kakao.com",
        "MangaDex" to "https://mangadex.org",
        "Tapas" to "https://tapas.io",
        "Reddit" to "https://www.reddit.com"
    )

    fun forceEnglishOnGoogle(url: String): String {
        val lower = url.lowercase()
        if (lower.contains("google.") && (lower.contains("/search") || lower.endsWith("google.com") || lower.contains("google.com/") || lower.contains("google.com?"))) {
            if (!lower.contains("hl=")) {
                val separator = if (url.contains("?")) "&" else "?"
                return "$url${separator}hl=en&lr=lang_en"
            }
        }
        return url
    }

    val englishHeaders = mapOf("Accept-Language" to "en-US,en;q=0.9")

    fun loadInWebView(url: String, wv: WebView? = currentWebView ?: webViewRef.value) {
        currentUrl = url
        val target = forceEnglishOnGoogle(url)
        wv?.loadUrl(target, englishHeaders)
    }

    LaunchedEffect(dbTabs) {
        if (openTabs.isEmpty()) {
            val lastUrl = settingsRepository.getLastVisitedUrl()
            
            if (dbTabs.isNotEmpty()) {
                openTabs.addAll(dbTabs)
                val lastActive = settingsRepository.getLastActiveTabId()
                var restoredTab = dbTabs.find { it.id == lastActive } 
                    ?: dbTabs.first()
                
                if (lastUrl.isNotBlank()) {
                    restoredTab = restoredTab.copy(url = lastUrl)
                    val idx = openTabs.indexOfFirst { it.id == restoredTab.id }
                    if (idx != -1) openTabs[idx] = restoredTab
                }
                
                activeTabId = restoredTab.id
                searchInput = restoredTab.url
                currentUrl = restoredTab.url
            } else {
                val initialUrl = if (lastUrl.isNotBlank()) lastUrl 
                                else "https://www.google.com"
                val initialTab = BrowserTab(
                    id = UUID.randomUUID().toString(),
                    title = "Google Search",
                    url = initialUrl,
                    orderIndex = 0
                )
                openTabs.add(initialTab)
                activeTabId = initialTab.id
                searchInput = initialUrl
                currentUrl = initialUrl
                scope.launch(Dispatchers.IO) {
                    browserDao.insertTab(initialTab)
                }
            }
        }
    }

    LaunchedEffect(dbGroups) {
        tabGroups.clear()
        tabGroups.addAll(dbGroups)
    }

    val activeTab = openTabs.find { it.id == activeTabId } ?: openTabs.firstOrNull()

    DisposableEffect(Unit) {
        onDispose {
            currentWebView?.stopLoading()
            try {
                val tabsToSave = openTabs.toList()
                val savedActiveId = activeTabId
                // Save active tab ID (handle both sync and suspend versions)
                try {
                    settingsRepository.setLastActiveTabId(savedActiveId)
                } catch (e: Exception) {
                    scope.launch { 
                        try { settingsRepository.setLastActiveTabId(savedActiveId) } 
                        catch (_: Exception) {} 
                    }
                }
                scope.launch(Dispatchers.IO) {
                    browserDao.clearAllTabs()
                    if (tabsToSave.isNotEmpty()) {
                        browserDao.insertTabs(tabsToSave)
                    }
                }
            } catch (_: Exception) {}
        }
    }

    fun checkAutofillForUrl(url: String?) {
        val domain = AutofillBridge.extractDomain(url)
        if (domain.isNotBlank()) {
            scope.launch {
                val matches = withContext(Dispatchers.IO) {
                    passwordDao.findCredentialsForDomain(domain)
                }
                matchingAutofillLogins = matches
            }
        } else {
            matchingAutofillLogins = emptyList()
        }
    }

    fun navigateTo(input: String) {
        val trimmed = input.trim()
        val url = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else if (trimmed.contains(".") && !trimmed.contains(" ")) {
            "https://$trimmed"
        } else {
            "https://www.google.com/search?hl=en&lr=lang_en&q=" + URLEncoder.encode(trimmed, "UTF-8")
        }
        searchInput = url
        loadInWebView(url)
        activeTab?.let { tab ->
            val updated = tab.copy(url = url, lastAccessed = System.currentTimeMillis())
            val idx = openTabs.indexOfFirst { it.id == tab.id }
            if (idx != -1) openTabs[idx] = updated
            scope.launch(Dispatchers.IO) { browserDao.updateTab(updated) }
        }
    }

    fun performAutofill(cred: SavedPassword) {
        val js = AutofillBridge.getAutofillInjectionJs(cred.username, cred.password)
        currentWebView?.evaluateJavascript(js) {
            Toast.makeText(context, "Credentials autofilled for ${cred.domain}", Toast.LENGTH_SHORT).show()
        }
        scope.launch(Dispatchers.IO) {
            passwordDao.updateLastUsed(cred.id)
        }
    }

    fun saveAllTabsToRoom() {
        scope.launch(Dispatchers.IO) {
            browserDao.clearAllTabs()
            browserDao.insertTabs(openTabs.toList())
            withContext(Dispatchers.Main) {
                Toast.makeText(context, "${openTabs.size} Tabs & Groups saved!", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MangaBackground)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MangaSurface)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { currentWebView?.goBack() },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = MangaTextPrimary)
                }

                IconButton(
                    onClick = { currentWebView?.goForward() },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(Icons.Default.ArrowForward, contentDescription = "Forward", tint = MangaTextPrimary)
                }

                OutlinedTextField(
                    value = searchInput,
                    onValueChange = { searchInput = it },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    placeholder = { Text("Search or type URL...", fontSize = 12.sp, color = MangaTextSecondary) },
                    leadingIcon = {
                        Icon(
                            if (searchInput.startsWith("https://")) Icons.Default.Lock else Icons.Default.Search,
                            contentDescription = null,
                            tint = if (searchInput.startsWith("https://")) MangaAccent else MangaTextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (matchingAutofillLogins.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        matchingAutofillLogins.firstOrNull()?.let { performAutofill(it) }
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Default.Key, contentDescription = "Autofill Available", tint = MangaPrimary, modifier = Modifier.size(18.dp))
                                }
                            }
                            IconButton(
                                onClick = { navigateTo(searchInput) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = "Go", tint = MangaPrimary, modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MangaPrimary,
                        unfocusedBorderColor = MangaCardBorder,
                        focusedTextColor = MangaTextPrimary,
                        unfocusedTextColor = MangaTextPrimary
                    ),
                    shape = RoundedCornerShape(24.dp)
                )

                Spacer(modifier = Modifier.width(6.dp))

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MangaSurfaceVariant,
                    border = androidx.compose.foundation.BorderStroke(1.5.dp, MangaPrimary),
                    modifier = Modifier
                        .size(34.dp)
                        .clickable { showTabSwitcher = true }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "${openTabs.size}",
                            color = MangaPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

                IconButton(
                    onClick = {
                        readerModeActive = !readerModeActive
                        settingsRepository.updateSettings { it.copy(readerModeEnabled = readerModeActive) }
                        val wv = webViewRef.value ?: return@IconButton
                        val script = if (readerModeActive) {
                            ReaderModeInjector.getEnableScript()
                        } else {
                            ReaderModeInjector.getDisableScript()
                        }
                        wv.evaluateJavascript(script, null)
                        android.widget.Toast.makeText(
                            context,
                            if (readerModeActive) "Reader Mode: ON" else "Reader Mode: OFF",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        Icons.Default.AutoStories,
                        contentDescription = "Reader Mode",
                        tint = if (readerModeActive) MangaPrimary else MangaTextSecondary
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))

                IconButton(
                    onClick = { showPasswordManager = true },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Default.Key, contentDescription = "Saved Passwords", tint = MangaSecondary)
                }

                Spacer(modifier = Modifier.width(4.dp))

                IconButton(
                    onClick = {
                        val url = currentUrl
                        val title = searchInput.ifBlank { url }
                        if (isCurrentPageBookmarked) {
                            scope.launch(Dispatchers.IO) {
                                bookmarkDao.deleteByUrl(url)
                            }
                            android.widget.Toast.makeText(context, "Bookmark removed", android.widget.Toast.LENGTH_SHORT).show()
                        } else {
                            scope.launch(Dispatchers.IO) {
                                bookmarkDao.insertBookmark(
                                    Bookmark(
                                        id = UUID.randomUUID().toString(),
                                        title = title.take(50),
                                        url = url,
                                        category = "General"
                                    )
                                )
                                com.example.analytics.AnalyticsTracker.trackBookmarkAdded("General")
                            }
                            android.widget.Toast.makeText(context, "Bookmarked!", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        if (isCurrentPageBookmarked) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = "Bookmark",
                        tint = if (isCurrentPageBookmarked) MangaPrimary else MangaTextSecondary
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))

                IconButton(
                    onClick = { showBookmarkList = true },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Default.Bookmarks, "All Bookmarks", tint = MangaSecondary)
                }
            }

            if (isLoading && webProgress < 100) {
                LinearProgressIndicator(
                    progress = { webProgress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp),
                    color = MangaPrimary,
                    trackColor = Color.Transparent
                )
            }

            if (scrollProgress > 0.01f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(MangaSurfaceVariant)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(fraction = scrollProgress)
                            .background(MangaAccent)
                    )
                }
            }

            val activeGroup = tabGroups.find { it.id == activeTab?.groupId }
            if (activeGroup != null) {
                val groupColor = parseHexColor(activeGroup.colorHex)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(groupColor.copy(alpha = 0.15f))
                        .padding(horizontal = 12.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(groupColor)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Tab Group: ${activeGroup.title}",
                        color = groupColor,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MangaSurfaceVariant)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (dbBookmarks.isNotEmpty()) {
                        items(dbBookmarks.take(10)) { bm ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MangaSurface)
                                    .clickable {
                                        com.example.analytics.AnalyticsTracker.trackBookmarkOpened()
                                        navigateTo(bm.url)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = bm.title.take(20),
                                    color = MangaTextPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    } else {
                        items(searchShortcuts) { (name, url) ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MangaSurface)
                                    .clickable { navigateTo(url) }
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = name,
                                    color = MangaTextPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(MangaAccent.copy(alpha = 0.2f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Icon(Icons.Default.Security, contentDescription = null, tint = MangaAccent, modifier = Modifier.size(12.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(text = "$blockedCount Blocked", color = MangaAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }

            AnimatedVisibility(visible = matchingAutofillLogins.isNotEmpty()) {
                val cred = matchingAutofillLogins.firstOrNull()
                if (cred != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MangaPrimary.copy(alpha = 0.12f))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Lock, contentDescription = null, tint = MangaPrimary, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Autofill as ${cred.username} for ${cred.domain}",
                                color = MangaTextPrimary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Button(
                            onClick = { performAutofill(cred) },
                            colors = ButtonDefaults.buttonColors(containerColor = MangaPrimary),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Text("Fill Now", fontSize = 11.sp, color = Color.White)
                        }
                    }
                }
            }

            AndroidView(
                factory = { ctx ->
                    android.webkit.WebView(ctx).apply {
                        webViewRef.value = this
                        currentWebView = this
                        this.settings.javaScriptEnabled = true
                        this.settings.domStorageEnabled = true
                        this.settings.cacheMode = android.webkit.WebSettings.LOAD_DEFAULT

                        addJavascriptInterface(object {
                            @android.webkit.JavascriptInterface
                            fun onScroll(progress: Float) {
                                scrollProgress = progress.coerceIn(0f, 1f)
                            }
                        }, "AndroidScrollTracker")

                        webViewClient = object : android.webkit.WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: android.webkit.WebView?,
                                request: android.webkit.WebResourceRequest?
                            ): Boolean = false
                            override fun onPageStarted(
                                view: android.webkit.WebView?,
                                url: String?,
                                favicon: android.graphics.Bitmap?
                            ) {
                                scrollProgress = 0f
                                url?.let {
                                    currentUrl = it
                                    searchInput = it
                                    settingsRepository.saveLastVisitedUrl(it)
                                }
                            }
                            override fun onPageFinished(view: android.webkit.WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                if (readerModeActive && view != null) {
                                    view.evaluateJavascript(
                                        ReaderModeInjector.getEnableScript(), null
                                    )
                                }

                                // Apply ad block based on user mode
                                val adBlockScript = when (settings.adBlockMode.lowercase()) {
                                    "off" -> null
                                    "aggressive" -> ReaderModeInjector.getAggressiveAdBlockScript()
                                    else -> ReaderModeInjector.getBalancedAdBlockScript()
                                }
                                adBlockScript?.let { script ->
                                    view?.evaluateJavascript(script, null)
                                }

                                view?.evaluateJavascript("""
                                    (function() {
                                        if (window.__scrollProgressInstalled) return;
                                        window.__scrollProgressInstalled = true;
                                        window.addEventListener('scroll', function() {
                                            var h = document.documentElement;
                                            var scrolled = h.scrollTop || document.body.scrollTop;
                                            var total = (h.scrollHeight || document.body.scrollHeight) - h.clientHeight;
                                            var progress = total > 0 ? (scrolled / total) : 0;
                                            if (window.AndroidScrollTracker) {
                                                window.AndroidScrollTracker.onScroll(progress);
                                            }
                                        });
                                    })();
                                """.trimIndent(), null)
                            }
                        }
                        val startupUrl = if (currentUrl.isNotBlank()) currentUrl
                                         else settingsRepository.getLastVisitedUrl()
                                         .ifBlank { "https://www.google.com" }
                        loadUrl(startupUrl)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                update = { wv ->
                    webViewRef.value = wv
                    currentWebView = wv
                }
            )
        }

        // Translate Page button — now delegates to Full Screen Translate
        FloatingActionButton(
            onClick = {
                val service = com.example.service.FloatingOverlayService.instance
                if (service == null) {
                    android.widget.Toast.makeText(
                        context,
                        "Please start the floating overlay first",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                } else {
                    android.widget.Toast.makeText(
                        context, "Translating page...", android.widget.Toast.LENGTH_SHORT
                    ).show()
                    service.triggerFullTranslate()
                }
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp),
            containerColor = MangaPrimary,
            contentColor = Color.White
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Translate, contentDescription = "Translate Page")
                Spacer(modifier = Modifier.width(6.dp))
                Text("Translate Page", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
    }

    if (showTabSwitcher) {
        TabSwitcherModal(
            tabs = openTabs,
            groups = tabGroups,
            activeTabId = activeTabId,
            onSelectTab = { tabId ->
                activeTabId = tabId
                val targetTab = openTabs.find { it.id == tabId }
                if (targetTab != null) {
                    searchInput = targetTab.url
                    loadInWebView(targetTab.url)
                }
            },
            onCloseTab = { tabId ->
                val idx = openTabs.indexOfFirst { it.id == tabId }
                if (idx != -1) {
                    openTabs.removeAt(idx)
                    if (activeTabId == tabId) {
                        if (openTabs.isNotEmpty()) {
                            val nextTab = openTabs.getOrNull(idx.coerceAtMost(openTabs.lastIndex)) ?: openTabs.first()
                            activeTabId = nextTab.id
                            searchInput = nextTab.url
                            loadInWebView(nextTab.url)
                        } else {
                            val newTab = BrowserTab(
                                id = UUID.randomUUID().toString(),
                                title = "Google Search",
                                url = "https://www.google.com"
                            )
                            openTabs.add(newTab)
                            activeTabId = newTab.id
                            searchInput = newTab.url
                            loadInWebView(newTab.url)
                        }
                    }
                    scope.launch(Dispatchers.IO) {
                        browserDao.clearAllTabs()
                        browserDao.insertTabs(openTabs.toList())
                    }
                }
            },
            onNewTab = {
                val newTab = BrowserTab(
                    id = UUID.randomUUID().toString(),
                    title = "Google Search",
                    url = "https://www.google.com",
                    orderIndex = openTabs.size
                )
                openTabs.add(newTab)
                activeTabId = newTab.id
                searchInput = newTab.url
                loadInWebView(newTab.url)
                scope.launch(Dispatchers.IO) { browserDao.insertTab(newTab) }
            },
            onCreateGroup = { title, colorHex, tabId ->
                val group = TabGroup(
                    id = UUID.randomUUID().toString(),
                    title = title,
                    colorHex = colorHex
                )
                tabGroups.add(group)
                scope.launch(Dispatchers.IO) {
                    browserDao.insertGroup(group)
                    if (tabId != null) {
                        browserDao.setTabGroup(tabId, group.id)
                    }
                }
                if (tabId != null) {
                    val idx = openTabs.indexOfFirst { it.id == tabId }
                    if (idx != -1) {
                        openTabs[idx] = openTabs[idx].copy(groupId = group.id)
                    }
                }
            },
            onAssignTabToGroup = { tabId, groupId ->
                val idx = openTabs.indexOfFirst { it.id == tabId }
                if (idx != -1) {
                    openTabs[idx] = openTabs[idx].copy(groupId = groupId)
                }
                scope.launch(Dispatchers.IO) {
                    browserDao.setTabGroup(tabId, groupId)
                }
            },
            onDeleteGroup = { groupId ->
                tabGroups.removeAll { it.id == groupId }
                openTabs.forEachIndexed { i, tab ->
                    if (tab.groupId == groupId) {
                        openTabs[i] = tab.copy(groupId = null)
                    }
                }
                scope.launch(Dispatchers.IO) {
                    browserDao.deleteGroupById(groupId)
                    browserDao.removeTabsFromGroup(groupId)
                }
            },
            onToggleGroupCollapse = { groupId ->
                val idx = tabGroups.indexOfFirst { it.id == groupId }
                if (idx != -1) {
                    val updated = tabGroups[idx].copy(isCollapsed = !tabGroups[idx].isCollapsed)
                    tabGroups[idx] = updated
                    scope.launch(Dispatchers.IO) { browserDao.updateGroup(updated) }
                }
            },
            onSaveTabsToDatabase = { saveAllTabsToRoom() },
            onDismiss = { showTabSwitcher = false }
        )
    }

    if (showPasswordManager) {
        PasswordManagerModal(
            onDismiss = { showPasswordManager = false },
            onAutofillSelected = { cred ->
                performAutofill(cred)
                showPasswordManager = false
            }
        )
    }

    showSavePasswordPrompt?.let { prompt ->
        AlertDialog(
            onDismissRequest = { showSavePasswordPrompt = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = MangaPrimary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Save Password?", color = MangaTextPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Do you want to save your password for ${prompt.domain} in your local encrypted password vault?", color = MangaTextSecondary, fontSize = 13.sp)
                    Text("Username: ${prompt.username.ifBlank { "(default)" }}", color = MangaTextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch(Dispatchers.IO) {
                            passwordDao.insertPassword(prompt)
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "Password saved for ${prompt.domain}", Toast.LENGTH_SHORT).show()
                                showSavePasswordPrompt = null
                                checkAutofillForUrl(currentWebView?.url)
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MangaPrimary)
                ) {
                    Text("Save Password", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSavePasswordPrompt = null }) {
                    Text("Not Now", color = MangaTextSecondary)
                }
            },
            containerColor = MangaSurface
        )
    }

    if (showBookmarkList) {
        BookmarkListModal(
            bookmarks = dbBookmarks,
            onOpenBookmark = { bm ->
                showBookmarkList = false
                com.example.analytics.AnalyticsTracker.trackBookmarkOpened()
                searchInput = bm.url
                navigateTo(bm.url)
            },
            onDeleteBookmark = { bm ->
                scope.launch(Dispatchers.IO) { bookmarkDao.deleteById(bm.id) }
            },
            onAddBookmark = { title, url, category ->
                scope.launch(Dispatchers.IO) {
                    bookmarkDao.insertBookmark(
                        Bookmark(
                            id = UUID.randomUUID().toString(),
                            title = title,
                            url = if (url.startsWith("http")) url else "https://$url",
                            category = category
                        )
                    )
                    com.example.analytics.AnalyticsTracker.trackBookmarkAdded(category)
                }
            },
            onDismiss = { showBookmarkList = false }
        )
    }
}