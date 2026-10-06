package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val DarkColorScheme = darkColorScheme(
    primary = MangaPrimary,
    secondary = MangaSecondary,
    tertiary = MangaAccent,
    background = MangaBackground,
    surface = MangaSurface,
    surfaceVariant = MangaSurfaceVariant,
    onPrimary = MangaTextPrimary,
    onSecondary = MangaTextPrimary,
    onBackground = MangaTextPrimary,
    onSurface = MangaTextPrimary,
    onSurfaceVariant = MangaTextSecondary
)

private val LightColorScheme = DarkColorScheme // Default to sleek dark comic theme for best manhwa reading experience

@Composable
fun ManhwaTranslatorTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = DarkColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                window.statusBarColor = colorScheme.background.toArgb()
                window.navigationBarColor = colorScheme.surface.toArgb()
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = false
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
