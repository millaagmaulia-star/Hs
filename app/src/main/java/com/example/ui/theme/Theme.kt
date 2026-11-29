package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val LiveRspDarkScheme = darkColorScheme(
    primary = StudioCyan,
    onPrimary = StudioObsidian,
    primaryContainer = StudioCyanDim,
    onPrimaryContainer = StudioTextPrimary,
    secondary = StudioMagenta,
    onSecondary = StudioTextPrimary,
    tertiary = StudioEmerald,
    onTertiary = StudioObsidian,
    background = StudioObsidian,
    onBackground = StudioTextPrimary,
    surface = StudioRackSurface,
    onSurface = StudioTextPrimary,
    surfaceVariant = StudioRackElevated,
    onSurfaceVariant = StudioTextSecondary,
    outline = StudioRackBorder,
    error = StudioCrimson,
    onError = StudioTextPrimary
)

@Composable
fun LiveRspTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = LiveRspDarkScheme,
        typography = LiveRspTypography,
        content = content
    )
}
