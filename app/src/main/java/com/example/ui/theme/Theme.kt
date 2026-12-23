package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ColorTokensSurfaceHighest = androidx.compose.ui.graphics.Color(0xFF282340)

private val VybesDarkColorScheme = darkColorScheme(
    primary = ElectricPurple,
    onPrimary = TextPrimary,
    primaryContainer = ElectricPurpleDeep,
    onPrimaryContainer = SoftLavender,
    secondary = NeonCyan,
    onSecondary = MidnightBlack,
    secondaryContainer = ElevatedGlass,
    onSecondaryContainer = TextPrimary,
    tertiary = NeonPink,
    onTertiary = TextPrimary,
    background = MidnightBlack,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = VelvetSurface,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = MidnightBlack,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = VelvetSurface,
    surfaceContainerHigh = ElevatedGlass,
    surfaceContainerHighest = ColorTokensSurfaceHighest,
    outline = GlassBorderBright,
    outlineVariant = GlassBorder,
    error = CoralError,
    onError = TextPrimary
)

val VybesShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun VybesTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = VybesDarkColorScheme,
        typography = VybesTypography,
        shapes = VybesShapes,
        content = content
    )
}
