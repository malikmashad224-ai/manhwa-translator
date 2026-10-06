package com.example

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import org.opencv.android.OpenCVLoader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.example.data.SettingsRepository
import com.example.service.FloatingOverlayService
import com.example.ui.screens.AccountScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.PermissionOnboardingDialog
import com.example.ui.screens.SearchBrowserScreen
import com.example.ui.screens.SettingsDialog
import com.example.ui.theme.MangaBackground
import com.example.ui.theme.MangaDark
import com.example.ui.theme.MangaPrimary
import com.example.ui.theme.MangaSurface
import com.example.ui.theme.MangaTextSecondary
import com.example.ui.theme.ManhwaTranslatorTheme

class MainActivity : ComponentActivity() {

    private lateinit var settingsRepository: SettingsRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            android.webkit.WebView.enableSlowWholeDocumentDraw()
        }
        enableEdgeToEdge()
        settingsRepository = SettingsRepository.getInstance(this)

        if (!OpenCVLoader.initLocal()) {
            android.util.Log.e("OpenCV", "OpenCV initialization failed")
        } else {
            android.util.Log.d("OpenCV", "OpenCV initialized successfully")
        }

        setContent {
            ManhwaTranslatorTheme {
                MainApp(settingsRepository = settingsRepository)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
    }
}

@Composable
fun MainApp(settingsRepository: SettingsRepository) {
    val context = LocalContext.current
    val settings by settingsRepository.settings.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    var isServiceRunning by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showPermissionDialog by remember { mutableStateOf(false) }

    fun hasOverlayPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else {
            true
        }
    }

    // -------- 0) Notification permission launcher (Android 13+) --------
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    // -------- 1) Share-screen launcher (result of MediaProjection dialog) --------
    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            FloatingOverlayService.start(context, result.resultCode, result.data)
            isServiceRunning = true
            settingsRepository.setFloatingBallEnabled(true)
            showPermissionDialog = false
            Toast.makeText(context, "Floating Translator Started!", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "Screen capture permission denied", Toast.LENGTH_SHORT).show()
        }
    }

    // -------- Helper: launch MediaProjection dialog (Android 14+ without app picker) -----
    fun launchMediaProjection() {
        val projectionManager =
            context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        if (projectionManager == null) {
            Toast.makeText(context, "MediaProjection not supported on this device", Toast.LENGTH_SHORT).show()
            return
        }
        val captureIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Android 14+: skip the "single app / entire screen" chooser
            projectionManager.createScreenCaptureIntent(
                MediaProjectionConfig.createConfigForDefaultDisplay()
            )
        } else {
            projectionManager.createScreenCaptureIntent()
        }
        mediaProjectionLauncher.launch(captureIntent)
    }

    // -------- 2) Overlay permission launcher (AUTO-CHAIN to MediaProjection) --------
    val overlayPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { _ ->
        // NOTE: Settings.ACTION_MANAGE_OVERLAY_PERMISSION never returns RESULT_OK.
        // We must RE-CHECK the actual permission state.
        if (hasOverlayPermission()) {
            Toast.makeText(context, "Overlay granted. Now grant screen capture…", Toast.LENGTH_SHORT).show()
            // 🎯 AUTO-CHAIN: immediately launch MediaProjection
            launchMediaProjection()
        } else {
            Toast.makeText(context, "Overlay permission not granted", Toast.LENGTH_SHORT).show()
        }
    }

    fun startFloatingService() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        if (!hasOverlayPermission()) {
            showPermissionDialog = true
            return
        }
        // Overlay already granted → straight to MediaProjection
        launchMediaProjection()
    }

    fun stopFloatingService() {
        FloatingOverlayService.stop(context)
        isServiceRunning = false
        settingsRepository.setFloatingBallEnabled(false)
        Toast.makeText(context, "Floating Translator Stopped", Toast.LENGTH_SHORT).show()
    }

    Scaffold(
        containerColor = MangaBackground,
        bottomBar = {
            NavigationBar(
                containerColor = MangaSurface,
                modifier = Modifier.navigationBarsPadding()
            ) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Home, contentDescription = "Home") },
                    label = { Text("Home") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MangaPrimary,
                        selectedTextColor = MangaPrimary,
                        unselectedIconColor = MangaTextSecondary,
                        unselectedTextColor = MangaTextSecondary,
                        indicatorColor = MangaPrimary.copy(alpha = 0.15f)
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Search, contentDescription = "Search & Browser") },
                    label = { Text("Search") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MangaPrimary,
                        selectedTextColor = MangaPrimary,
                        unselectedIconColor = MangaTextSecondary,
                        unselectedTextColor = MangaTextSecondary,
                        indicatorColor = MangaPrimary.copy(alpha = 0.15f)
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Person, contentDescription = "Account") },
                    label = { Text("Account") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MangaPrimary,
                        selectedTextColor = MangaPrimary,
                        unselectedIconColor = MangaTextSecondary,
                        unselectedTextColor = MangaTextSecondary,
                        indicatorColor = MangaPrimary.copy(alpha = 0.15f)
                    )
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                0 -> HomeScreen(
                    settingsRepository = settingsRepository,
                    isServiceRunning = isServiceRunning,
                    onStartServiceClick = { startFloatingService() },
                    onStopServiceClick = { stopFloatingService() },
                    onOpenSettingsClick = { showSettingsDialog = true }
                )
                1 -> SearchBrowserScreen(
                    settingsRepository = settingsRepository,
                    onTranslatePage = {
                        Toast.makeText(context, "Translating Web Page...", Toast.LENGTH_SHORT).show()
                    }
                )
                2 -> AccountScreen()
            }
        }
    }

    if (showSettingsDialog) {
        SettingsDialog(
            currentSettings = settings,
            onSave = { updated -> settingsRepository.updateSettings { updated } },
            onDismiss = { showSettingsDialog = false }
        )
    }

    if (showPermissionDialog) {
        PermissionOnboardingDialog(
            hasOverlayPermission = hasOverlayPermission(),
            onRequestOverlayPermission = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                    overlayPermissionLauncher.launch(intent)
                }
            },
            onRequestMediaProjection = { launchMediaProjection() },
            onDismiss = { showPermissionDialog = false }
        )
    }
}