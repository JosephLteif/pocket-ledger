package com.josephlteif.pocketledger

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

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
    background = Color(0xFFF5F0E6),
    surface = Color(0xFFFFFCF7),
    surfaceElevated = Color(0xFFECE4D6),
    divider = Color(0x1C514737),
    textPrimary = Color(0xF0273029),
    textSecondary = Color(0x9E5C675D),
    textTertiary = Color(0x735C675D),
    accent = Color(0xFF356B52),
    income = Color(0xFF1D6FA8),
    positive = Color(0xFF247A47),
    expense = Color(0xFFB64D42),
    warning = Color(0xFFA86615),
)

private val DarkLedgerColors = PocketLedgerColors(
    background = Color(0xFF111A15),
    surface = Color(0xFF1A251E),
    surfaceElevated = Color(0xFF26352B),
    divider = Color(0x1CFFFFFF),
    textPrimary = Color(0xF0FFFFFF),
    textSecondary = Color(0x9EFFFFFF),
    textTertiary = Color(0x6EFFFFFF),
    accent = Color(0xFF7CC69B),
    income = Color(0xFF71B3EE),
    positive = Color(0xFF6DD08D),
    expense = Color(0xFFE07A70),
    warning = Color(0xFFE8B55C),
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
            onPrimary = Color(0xFF0E1D15),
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

    CompositionLocalProvider(LocalLedgerColors provides palette) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
