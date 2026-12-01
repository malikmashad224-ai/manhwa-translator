package com.example.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.adblock.AdBlockManager
import com.example.browser.AutofillBridge
import com.example.browser.ReaderModeInjector
import com.example.browser.BrowserWebViewHolder
import com.example.browser.WebPageTranslator
import com.example.translation.TranslationManager
import androidx.compose.material.icons.filled.Undo
import com.example.data.SettingsRepository
import com.example.data.database.AppDatabase
import com.example.data.database.Bookmark
import com.example.data.database.BrowserTab
import com.example.data.database.SavedPassword
import com.example.data.database.TabGroup
import com.example.ui.components.BookmarkListModal
import com.example.ui.components.PasswordManagerModal
import com.example.ui.components.TabSwitcherModal
import com.example.ui.components.parseHexColor
import com.example.ui.theme.MangaAccent
import com.example.ui.theme.MangaBackground
import com.example.ui.theme.MangaCardBorder
import com.example.ui.theme.MangaPrimary
import com.example.ui.theme.MangaSecondary
import com.example.ui.theme.MangaSurface
import com.example.ui.theme.MangaSurfaceVariant
import com.example.ui.theme.MangaTextPrimary
import com.example.ui.theme.MangaTextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URLEncoder
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.math.min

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

    var currentUrl by rememberSaveable { mutableStateOf("") }
    var searchInput by remember { mutableStateOf("") }
    var webProgress by remember { mutableIntStateOf(100) }
    var isLoading by remember { mutableStateOf(false) }
    var scrollProgress by remember { mutableFloatStateOf(0f) }
    var isCapturingFullPage by remember { mutableStateOf(false) }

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

    // In-place web page translation (no context passed => no history rows for every text node)
    val pageTranslationManager = remember { TranslationManager() }
    var pageTranslated by remember { mutableStateOf(false) }
    var isTranslatingPage by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { BrowserWebViewHolder.register(null) }
    }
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
        if (lower.contains("google.") && (lower.contains("/search") ||
                lower.endsWith("google.com") ||
                lower.contains("google.com/") ||
                lower.contains("google.com?"))) {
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
                var restoredTab = dbTabs.find { it.id == lastActive } ?: dbTabs.first()

                if (lastUrl.isNotBlank()) {
                    restoredTab = restoredTab.copy(url = lastUrl)
                    val idx = openTabs.indexOfFirst { it.id == restoredTab.id }
                    if (idx != -1) openTabs[idx] = restoredTab
                }

                activeTabId = restoredTab.id
                searchInput = restoredTab.url
                currentUrl = restoredTab.url
            } else {
                val initialUrl = lastUrl.ifBlank { "https://www.google.com" }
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
                scope.launch(Dispatchers.IO) { browserDao.insertTab(initialTab) }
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
            currentWebView?.let { wv ->
                try {
                    wv.stopLoading()
                    wv.clearHistory()
                    wv.removeAllViews()
                    wv.destroy()
                } catch (_: Exception) {}
            }
            currentWebView = null
            webViewRef.value = null

            try {
                val tabsToSave = openTabs.toList()
                val savedActiveId = activeTabId
                try {
                    settingsRepository.setLastActiveTabId(savedActiveId)
                } catch (_: Exception) {
                    scope.launch {
                        try { settingsRepository.setLastActiveTabId(savedActiveId) }
                        catch (_: Exception) {}
                    }
                }
                scope.launch(Dispatchers.IO) {
                    browserDao.clearAllTabs()
                    if (tabsToSave.isNotEmpty()) browserDao.insertTabs(tabsToSave)
                }
            } catch (_: Exception) {}
        }
    }

    LaunchedEffect(settings.adBlockMode) {
        if (isLoading) return@LaunchedEffect
        val wv = webViewRef.value ?: return@LaunchedEffect
        wv.post {
            ReaderModeInjector.applyAdBlockMode(wv, settings.adBlockMode)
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
            "https://www.google.com/search?hl=en&lr=lang_en&q=" +
                    URLEncoder.encode(trimmed, "UTF-8")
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
        scope.launch(Dispatchers.IO) { passwordDao.updateLastUsed(cred.id) }
    }

    fun saveAllTabsToRoom() {
        scope.launch(Dispatchers.IO) {
            browserDao.clearAllTabs()
            browserDao.insertTabs(openTabs.toList())
            withContext(Dispatchers.Main) {
                Toast.makeText(context, "${openTabs.size} Tabs saved!", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * Captures the ENTIRE web page by scrolling and stitching.
     * Runs stitching off the main thread, guards concurrent scans, and aborts after 5s timeout.
     */
    fun captureFullPage(
        webView: WebView,
        onProgress: (Int, Int) -> Unit,
        onComplete: (Bitmap?) -> Unit
    ) {
        if (isCapturingFullPage || com.example.service.FloatingOverlayService.instance?.isScanInProgress() == true) {
            return
        }
        isCapturingFullPage = true

        val MAX_HEIGHT_PX = 15000
        val viewportHeight = webView.height.coerceAtLeast(1)
        val viewportWidth = webView.width.coerceAtLeast(1)
        val originalScrollY = webView.scrollY

        scope.launch {
            var stitched: Bitmap? = null
            var reusableChunk: Bitmap? = null
            var completedSuccessfully = false

            try {
                val resultBitmap = withTimeoutOrNull(5_000L) {
                    val pageHeight = suspendCancellableCoroutine<Int> { cont ->
                        webView.evaluateJavascript(
                            """
                            (function() {
                                var d = window.devicePixelRatio || 1;
                                var b = document.body;
                                var e = document.documentElement;
                                var h = Math.max(
                                    b ? b.scrollHeight : 0,
                                    e ? e.scrollHeight : 0,
                                    b ? b.offsetHeight : 0,
                                    e ? e.offsetHeight : 0
                                );
                                return Math.round(h * d);
                            })();
                            """.trimIndent()
                        ) { result ->
                            if (cont.isActive) {
                                val parsed = result?.replace("\"", "")?.toFloatOrNull()?.toInt() ?: 0
                                cont.resume(parsed)
                            }
                        }
                    }

                    if (pageHeight <= 0) return@withTimeoutOrNull null

                    val capturedHeight = min(pageHeight, MAX_HEIGHT_PX)
                    val stepCount = (capturedHeight + viewportHeight - 1) / viewportHeight

                    val localStitched = withContext(Dispatchers.IO) {
                        Bitmap.createBitmap(viewportWidth, capturedHeight, Bitmap.Config.ARGB_8888)
                    }
                    stitched = localStitched
                    val stitchCanvas = Canvas(localStitched)

                    val localChunk = withContext(Dispatchers.IO) {
                        Bitmap.createBitmap(viewportWidth, viewportHeight, Bitmap.Config.ARGB_8888)
                    }
                    reusableChunk = localChunk
                    val chunkCanvas = Canvas(localChunk)

                    for (i in 0 until stepCount) {
                        val y = i * viewportHeight
                        val captureHeight = min(viewportHeight, capturedHeight - y)
                        if (captureHeight <= 0) break

                        webView.scrollTo(0, y)
                        delay(120)

                        localChunk.eraseColor(android.graphics.Color.TRANSPARENT)
                        webView.draw(chunkCanvas)

                        withContext(Dispatchers.IO) {
                            stitchCanvas.drawBitmap(localChunk, 0f, y.toFloat(), null)
                        }
                        onProgress(i + 1, stepCount)
                    }

                    completedSuccessfully = true
                    localStitched
                }

                if (resultBitmap != null && completedSuccessfully) {
                    onComplete(resultBitmap)
                } else {
                    stitched?.let { if (!it.isRecycled) it.recycle() }
                    Toast.makeText(context, "Page scan timed out or failed", Toast.LENGTH_SHORT).show()
                    onComplete(null)
                }
            } catch (_: Throwable) {
                stitched?.let { if (!it.isRecycled) it.recycle() }
                onComplete(null)
            } finally {
                reusableChunk?.let { if (!it.isRecycled) it.recycle() }
                try { webView.scrollTo(0, originalScrollY) } catch (_: Throwable) {}
                isCapturingFullPage = false
            }
        }
    }

    BackHandler(enabled = currentWebView?.canGoBack() == true) {
        currentWebView?.goBack()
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
                    Icon(Icons.Default.ArrowBack, "Back", tint = MangaTextPrimary)
                }

                IconButton(
                    onClick = { currentWebView?.goForward() },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(Icons.Default.ArrowForward, "Forward", tint = MangaTextPrimary)
                }

                OutlinedTextField(
                    value = searchInput,
                    onValueChange = { searchInput = it },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    placeholder = {
                        Text("Search or type URL...", fontSize = 12.sp, color = MangaTextSecondary)
                    },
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
                                    onClick = { matchingAutofillLogins.firstOrNull()?.let { performAutofill(it) } },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Default.Key, "Autofill", tint = MangaPrimary, modifier = Modifier.size(18.dp))
                                }
                            }
                            IconButton(
                                onClick = { navigateTo(searchInput) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Default.Refresh, "Go", tint = MangaPrimary, modifier = Modifier.size(18.dp))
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
                        .size(36.dp)
                        .testTag("tab_switcher_button")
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
                        val script = if (readerModeActive) ReaderModeInjector.getEnableScript()
                        else ReaderModeInjector.getDisableScript()
                        wv.evaluateJavascript(script, null)
                        Toast.makeText(
                            context,
                            if (readerModeActive) "Reader Mode: ON" else "Reader Mode: OFF",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        Icons.Default.AutoStories,
                        "Reader Mode",
                        tint = if (readerModeActive) MangaPrimary else MangaTextSecondary
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))

                IconButton(
                    onClick = { showPasswordManager = true },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Default.Key, "Passwords", tint = MangaSecondary)
                }

                Spacer(modifier = Modifier.width(4.dp))

                IconButton(
                    onClick = {
                        val url = currentUrl
                        val title = searchInput.ifBlank { url }
                        if (isCurrentPageBookmarked) {
                            scope.launch(Dispatchers.IO) { bookmarkDao.deleteByUrl(url) }
                            Toast.makeText(context, "Bookmark removed", Toast.LENGTH_SHORT).show()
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
                            }
                            Toast.makeText(context, "Bookmarked!", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        if (isCurrentPageBookmarked) Icons.Default.Star else Icons.Default.StarBorder,
                        "Bookmark",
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
                    modifier = Modifier.fillMaxWidth().height(2.5.dp),
                    color = MangaPrimary,
                    trackColor = Color.Transparent
                )
            }

            if (scrollProgress > 0.01f) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(2.dp).background(MangaSurfaceVariant)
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
                    Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(groupColor))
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
                                    .clickable { navigateTo(bm.url) }
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    bm.title.take(20),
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
                                    name,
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
                    Icon(Icons.Default.Security, null, tint = MangaAccent, modifier = Modifier.size(12.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        "$blockedCount Blocked",
                        color = MangaAccent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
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
                            Icon(Icons.Default.Lock, null, tint = MangaPrimary, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                "Autofill as ${cred.username}",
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
                            modifier = Modifier.height(28.dp)
                        ) {
                            Text("Fill", fontSize = 11.sp, color = Color.White)
                        }
                    }
                }
            }

            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        webViewRef.value = this
                        currentWebView = this
                        BrowserWebViewHolder.register(this)
                        val cookieManager = android.webkit.CookieManager.getInstance()
                        cookieManager.setAcceptCookie(true)
                        cookieManager.setAcceptThirdPartyCookies(this, true)

                        getSettings().apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = true
                            loadWithOverviewMode = true
                            useWideViewPort = true
                            builtInZoomControls = true
                            displayZoomControls = false
                            mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                webProgress = newProgress
                                isLoading = newProgress in 1..99
                            }
                        }

                        addJavascriptInterface(object {
                            @android.webkit.JavascriptInterface
                            fun onScroll(progress: Float) {
                                scrollProgress = progress.coerceIn(0f, 1f)
                            }
                        }, "AndroidScrollTracker")

                        webViewClient = object : WebViewClient() {
                            override fun onRenderProcessGone(
                                view: WebView?,
                                detail: RenderProcessGoneDetail?
                            ): Boolean {
                                view?.let { wv ->
                                    (wv.parent as? ViewGroup)?.removeView(wv)
                                    wv.destroy()
                                }
                                currentWebView = null
                                webViewRef.value = null
                                return true
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean = false

                            override fun onPageStarted(
                                view: WebView?,
                                url: String?,
                                favicon: Bitmap?
                            ) {
                                scrollProgress = 0f
                                pageTranslated = false
                                url?.let {
                                    currentUrl = it
                                    searchInput = it
                                    settingsRepository.saveLastVisitedUrl(it)
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)

                                if (!url.isNullOrBlank()) {
                                    val tabIdx = openTabs.indexOfFirst { it.id == activeTabId }
                                    if (tabIdx != -1) {
                                        val pageTitle = view?.title?.takeIf { it.isNotBlank() } ?: openTabs[tabIdx].title
                                        val updated = openTabs[tabIdx].copy(
                                            url = url,
                                            title = pageTitle,
                                            lastAccessed = System.currentTimeMillis()
                                        )
                                        openTabs[tabIdx] = updated
                                        scope.launch(Dispatchers.IO) { browserDao.updateTab(updated) }
                                    }
                                }

                                // Inject Reader Mode & AdBlock CSS strictly after onPageFinished settles
                                view?.post {
                                    if (readerModeActive) {
                                        view.evaluateJavascript(ReaderModeInjector.getEnableScript(), null)
                                    }
                                    ReaderModeInjector.applyAdBlockMode(view, settings.adBlockMode)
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
                        else settingsRepository.getLastVisitedUrl().ifBlank { "https://www.google.com" }
                        loadUrl(startupUrl)
                    }
                },
                modifier = Modifier.fillMaxWidth().weight(1f),
                update = { wv ->
                    webViewRef.value = wv
                    currentWebView = wv
                }
            )
        }

        // Bottom-Right FABs — Green Full Page + Purple Translate Page
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Show original text again (only visible after an in-place translation)
            if (pageTranslated) {
                FloatingActionButton(
                    onClick = {
                        scope.launch {
                            webViewRef.value?.let { WebPageTranslator.restore(it) }
                            pageTranslated = false
                        }
                    },
                    containerColor = Color(0xFF475569),
                    contentColor = Color.White,
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(Icons.Default.Undo, contentDescription = "Show original")
                }
            }

            // Green Full Page Translate Button
            FloatingActionButton(
                onClick = {
                    val service = com.example.service.FloatingOverlayService.instance
                    val wv = webViewRef.value
                    if (service == null || wv == null) {
                        Toast.makeText(context, "Start overlay first", Toast.LENGTH_SHORT).show()
                    } else if (isCapturingFullPage || service.isScanInProgress()) {
                        Toast.makeText(context, "Scan already in progress...", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, "Capturing full page...", Toast.LENGTH_SHORT).show()
                        captureFullPage(
                            webView = wv,
                            onProgress = { current, total ->
                                service.updateFullPageProgress(current, total)
                            },
                            onComplete = { fullBitmap ->
                                if (fullBitmap != null) {
                                    service.translateFullPage(fullBitmap)
                                } else {
                                    Toast.makeText(context, "Full page capture failed", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                    }
                },
                containerColor = MangaSecondary,
                contentColor = Color.White,
                modifier = Modifier
                    .size(52.dp)
                    .testTag("full_page_translate_fab")
            ) {
                Icon(Icons.Default.Description, contentDescription = "Full Page Translate")
            }

            // Purple Translate Page Button
            FloatingActionButton(
                onClick = {
                    val wv = webViewRef.value
                    if (wv == null) {
                        Toast.makeText(context, "Page is not ready", Toast.LENGTH_SHORT).show()
                    } else if (!isTranslatingPage) {
                        isTranslatingPage = true
                        Toast.makeText(context, "Translating page...", Toast.LENGTH_SHORT).show()
                        scope.launch {
                            try {
                                // 1) Translate the real page text in place (keeps layout, fonts, tables)
                                val count = WebPageTranslator.translate(
                                    wv, pageTranslationManager, settings
                                )
                                if (count > 0) pageTranslated = true

                                // 2) Little or no page text => the text is probably inside images.
                                //    Use the screenshot overlay for that (needs the floating overlay running).
                                if (count < 5) {
                                    val service = com.example.service.FloatingOverlayService.instance
                                    if (service != null) {
                                        service.triggerFullTranslate()
                                    } else if (count == 0) {
                                        Toast.makeText(
                                            context,
                                            "No page text found. Start the floating overlay to translate text inside images.",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                }
                            } catch (e: Exception) {
                                Toast.makeText(context, "Translate failed: ${e.message}", Toast.LENGTH_SHORT).show()
                            } finally {
                                isTranslatingPage = false
                            }
                        }
                    }
                },
                containerColor = MangaPrimary,
                contentColor = Color.White,
                modifier = Modifier.testTag("translate_page_fab")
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
    }

    if (showTabSwitcher) {
        TabSwitcherModal(
            tabs = openTabs,
            groups = tabGroups,
            activeTabId = activeTabId,
            onSelectTab = { tabId ->
                activeTabId = tabId
                openTabs.find { it.id == tabId }?.let {
                    searchInput = it.url
                    loadInWebView(it.url)
                }
            },
            onCloseTab = { tabId ->
                val idx = openTabs.indexOfFirst { it.id == tabId }
                if (idx != -1) {
                    val wasActive = (activeTabId == tabId)
                    openTabs.removeAt(idx)
                    if (wasActive) {
                        val nextTab = if (openTabs.isNotEmpty()) {
                            openTabs.getOrNull(idx.coerceAtMost(openTabs.lastIndex))
                                ?: openTabs.first()
                        } else {
                            BrowserTab(
                                id = UUID.randomUUID().toString(),
                                title = "Google Search",
                                url = "https://www.google.com",
                                orderIndex = 0
                            ).also { openTabs.add(it) }
                        }
                        activeTabId = nextTab.id
                        searchInput = nextTab.url
                        currentUrl = nextTab.url
                        settingsRepository.setLastActiveTabId(nextTab.id)
                        settingsRepository.saveLastVisitedUrl(nextTab.url)
                        loadInWebView(nextTab.url)
                    }
                    val tabsSnapshot = openTabs.toList()
                    scope.launch(Dispatchers.IO) {
                        browserDao.clearAllTabs()
                        if (tabsSnapshot.isNotEmpty()) {
                            browserDao.insertTabs(tabsSnapshot)
                        }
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
                    if (tabId != null) browserDao.setTabGroup(tabId, group.id)
                }
                if (tabId != null) {
                    val idx = openTabs.indexOfFirst { it.id == tabId }
                    if (idx != -1) openTabs[idx] = openTabs[idx].copy(groupId = group.id)
                }
            },
            onAssignTabToGroup = { tabId, groupId ->
                val idx = openTabs.indexOfFirst { it.id == tabId }
                if (idx != -1) openTabs[idx] = openTabs[idx].copy(groupId = groupId)
                scope.launch(Dispatchers.IO) { browserDao.setTabGroup(tabId, groupId) }
            },
            onDeleteGroup = { groupId ->
                tabGroups.removeAll { it.id == groupId }
                openTabs.forEachIndexed { i, tab ->
                    if (tab.groupId == groupId) openTabs[i] = tab.copy(groupId = null)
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
                    Icon(Icons.Default.Lock, null, tint = MangaPrimary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Save Password?", color = MangaTextPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Save password for ${prompt.domain}?", color = MangaTextSecondary, fontSize = 13.sp)
                    Text("Username: ${prompt.username.ifBlank { "(default)" }}", color = MangaTextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch(Dispatchers.IO) {
                            passwordDao.insertPassword(prompt)
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "Password saved", Toast.LENGTH_SHORT).show()
                                showSavePasswordPrompt = null
                                checkAutofillForUrl(currentWebView?.url)
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MangaPrimary)
                ) { Text("Save", color = Color.White) }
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
                }
            },
            onDismiss = { showBookmarkList = false }
        )
    }
}