package com.chune.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val ChuneDarkColors = darkColorScheme(
    primary = ChuneNeonGreen,
    onPrimary = ChuneBlack,
    primaryContainer = ChuneElevatedCard,
    onPrimaryContainer = ChuneNeonGreen,
    secondary = ChuneCyberYellow,
    onSecondary = ChuneBlack,
    secondaryContainer = ChuneElevatedCard,
    onSecondaryContainer = ChuneCyberYellow,
    tertiary = ChuneCyberYellow,
    background = ChuneBlack,
    onBackground = ChuneTextPrimary,
    surface = ChuneCarbonSurface,
    onSurface = ChuneTextPrimary,
    surfaceVariant = ChuneElevatedCard,
    onSurfaceVariant = ChuneTextSecondary,
    outline = ChuneCardBorder
)

@Composable
fun ChuneTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ChuneDarkColors,
        typography = ChuneTypography,
        content = content
    )
}
