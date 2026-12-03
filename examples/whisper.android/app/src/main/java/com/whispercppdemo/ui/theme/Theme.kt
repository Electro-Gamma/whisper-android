package com.whispercppdemo.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val DarkColors = darkColorScheme(
    primary = Mint,
    onPrimary = Color(0xFF00332D),
    primaryContainer = Color(0xFF0F3D38),
    onPrimaryContainer = Color(0xFFB4F5EC),
    secondary = Periwinkle,
    onSecondary = Color(0xFF00285C),
    tertiary = Violet,
    background = Navy950,
    onBackground = Color(0xFFE6EAF6),
    surface = Navy900,
    onSurface = Color(0xFFE6EAF6),
    surfaceVariant = Navy800,
    onSurfaceVariant = Color(0xFFA9B4D0),
    outline = Color(0xFF55607F),
    outlineVariant = Navy700,
    error = Coral,
    onError = Color(0xFF2B0000)
)

private val LightColors = lightColorScheme(
    primary = MintDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCCF5EF),
    onPrimaryContainer = Color(0xFF00201C),
    secondary = Color(0xFF3B5BDB),
    onSecondary = Color.White,
    tertiary = Color(0xFF7048E8),
    background = Color(0xFFF3F5FC),
    onBackground = Color(0xFF111833),
    surface = Color.White,
    onSurface = Color(0xFF111833),
    surfaceVariant = Color(0xFFE6EAF8),
    onSurfaceVariant = Color(0xFF4A5578),
    outline = Color(0xFF8791B0),
    outlineVariant = Color(0xFFD5DAEE),
    error = Color(0xFFD32F2F),
    onError = Color.White
)

@Composable
fun WhisperCppDemoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = colorScheme.background.toArgb()
            window.navigationBarColor = colorScheme.background.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
