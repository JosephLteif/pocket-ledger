package com.josephlteif.pocketledger

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

enum class AppearanceMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
}

data class PocketLedgerColors(
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val divider: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val income: Color,
    val positive: Color,
    val expense: Color,
    val warning: Color,
)

private val LightLedgerColors = PocketLedgerColors(
    background = Color(0xFFF6EFE5),
    surface = Color(0xFFFFFBF6),
    surfaceElevated = Color(0xFFEDE1D4),
    divider = Color(0x1C50372A),
    textPrimary = Color(0xF0312720),
    textSecondary = Color(0x9E725C51),
    textTertiary = Color(0x66927A6E),
    accent = Color(0xFFA35438),
    income = Color(0xFF1C6FAE),
    positive = Color(0xFF2E8B57),
    expense = Color(0xFFB64D42),
    warning = Color(0xFFB06A00),
)

private val DarkLedgerColors = PocketLedgerColors(
    background = Color(0xFF1B1714),
    surface = Color(0xFF29211C),
    surfaceElevated = Color(0xFF392B23),
    divider = Color(0x1CFFFFFF),
    textPrimary = Color(0xF0FFFFFF),
    textSecondary = Color(0x9EFFFFFF),
    textTertiary = Color(0x66FFFFFF),
    accent = Color(0xFFE49A78),
    income = Color(0xFF86B8FF),
    positive = Color(0xFF9EDC83),
    expense = Color(0xFFE87A6D),
    warning = Color(0xFFFFD079),
)

val LocalLedgerColors = staticCompositionLocalOf { LightLedgerColors }

@Composable
fun PocketLedgerTheme(
    appearanceMode: AppearanceMode,
    content: @Composable () -> Unit,
) {
    val isDark = when (appearanceMode) {
        AppearanceMode.SYSTEM -> isSystemInDarkTheme()
        AppearanceMode.LIGHT -> false
        AppearanceMode.DARK -> true
    }
    val palette = if (isDark) DarkLedgerColors else LightLedgerColors
    val scheme = if (isDark) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = Color(0xFF1B1714),
            background = palette.background,
            surface = palette.surface,
            surfaceVariant = palette.surfaceElevated,
            onBackground = palette.textPrimary,
            onSurface = palette.textPrimary,
            onSurfaceVariant = palette.textSecondary,
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = Color.White,
            background = palette.background,
            surface = palette.surface,
            surfaceVariant = palette.surfaceElevated,
            onBackground = palette.textPrimary,
            onSurface = palette.textPrimary,
            onSurfaceVariant = palette.textSecondary,
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            @Suppress("DEPRECATION")
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            @Suppress("DEPRECATION")
            window.navigationBarColor = palette.surface.toArgb()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
            }
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !isDark
                isAppearanceLightNavigationBars = !isDark
            }
        }
    }

    CompositionLocalProvider(LocalLedgerColors provides palette) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
