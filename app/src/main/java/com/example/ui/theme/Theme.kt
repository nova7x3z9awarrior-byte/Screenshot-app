package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val SolidAmoledColorScheme = darkColorScheme(
    primary = AccentBlue,
    onPrimary = PureWhite,
    primaryContainer = AccentBlueDim,
    onPrimaryContainer = PureWhite,
    secondary = CharcoalElevated,
    onSecondary = PureWhite,
    secondaryContainer = CharcoalSurface,
    onSecondaryContainer = PureWhite,
    background = AmoledBlack,
    onBackground = PureWhite,
    surface = CharcoalSurface,
    onSurface = PureWhite,
    surfaceVariant = CharcoalElevated,
    onSurfaceVariant = MutedGray,
    surfaceContainerLowest = AmoledBlack,
    surfaceContainerLow = CharcoalSurface,
    surfaceContainer = CharcoalSurface,
    surfaceContainerHigh = CharcoalElevated,
    surfaceContainerHighest = CharcoalElevated,
    outline = SolidDivider,
    outlineVariant = SolidDivider,
    error = DeleteRed,
    onError = PureWhite,
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun ScreenshotsTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = SolidAmoledColorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
