package com.smfta.aipro.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val SmftaDarkColorScheme = darkColorScheme(
    primary = SmftaIndigo,
    onPrimary = SmftaInkDark,
    secondary = SmftaEmerald,
    onSecondary = SmftaBgDark,
    tertiary = SmftaSky,
    background = SmftaBgDark,
    onBackground = SmftaInkDark,
    surface = SmftaSurfaceDark,
    onSurface = SmftaInkDark,
    surfaceVariant = SmftaSurfaceVariantDark,
    onSurfaceVariant = SmftaInkMutedDark,
    outline = SmftaBorderDark
)

@Composable
fun SmftaAiProTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = SmftaDarkColorScheme,
        typography = SmftaTypography,
        content = content
    )
}
