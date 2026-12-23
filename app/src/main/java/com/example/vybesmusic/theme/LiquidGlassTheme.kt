package com.example.vybesmusic.theme

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.example.vybesmusic.model.MusicFontOption

object MusicBrandColors {
    val RedPlay = Color(0xFFA855F7) // VYBES electric purple accent
    val ElectricCyan = Color(0xFF38BDF8)
    val PrismViolet = Color(0xFF8B5CF6)
    val AuroraMagenta = Color(0xFFEC4899)
    val EmeraldMint = Color(0xFF34D399)
    val EmeraldDeep = Color(0xFF059669)
    val IndigoInk = Color(0xFF4F46E5)
    val CoralAlert = Color(0xFFFF4E6E)
}

@Immutable
data class LiquidGlassPalette(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val elevatedSurface: Color,
    val elevatedSurfaceAlt: Color,
    val glassLow: Color,
    val glassMid: Color,
    val glassHigh: Color,
    val borderStroke: Color,
    val specularHighlight: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val activePillBg: Color,
    val activePillText: Color,
    val accentPrimary: Color,
    val accentSecondary: Color,
    val navBackdrop: Color,
    val shadowColor: Color
)

private val BaseDarkGlass = LiquidGlassPalette(
    isDark = true,
    background = Color(0xFF030303),
    surface = Color(0xFF141414),
    elevatedSurface = Color(0xFF1A1B20),
    elevatedSurfaceAlt = Color(0xFF1F1F1F),
    glassLow = Color.White.copy(alpha = 0.08f),
    glassMid = Color.White.copy(alpha = 0.13f),
    glassHigh = Color.White.copy(alpha = 0.19f),
    borderStroke = Color.White.copy(alpha = 0.15f),
    specularHighlight = Color.White.copy(alpha = 0.33f),
    textPrimary = Color(0xFFFFFFFF),
    textSecondary = Color(0xFFB3B3B8),
    textTertiary = Color(0xFF8E8E93),
    activePillBg = Color(0xFFFFFFFF),
    activePillText = Color(0xFF000000),
    accentPrimary = MusicBrandColors.PrismViolet,
    accentSecondary = MusicBrandColors.ElectricCyan,
    navBackdrop = Color(0xD90E0E12),
    shadowColor = Color.Black.copy(alpha = 0.55f)
)

private val BaseLightGlass = LiquidGlassPalette(
    isDark = false,
    background = Color(0xFFF4F6FA),
    surface = Color(0xFFFFFFFF),
    elevatedSurface = Color(0xFFFFFFFF),
    elevatedSurfaceAlt = Color(0xFFF1F5F9),
    glassLow = Color.White.copy(alpha = 0.72f),
    glassMid = Color.White.copy(alpha = 0.88f),
    glassHigh = Color.White.copy(alpha = 0.96f),
    borderStroke = Color(0xFFCBD5E1),
    specularHighlight = Color(0xFFFFFFFF),
    textPrimary = Color(0xFF0F172A),
    textSecondary = Color(0xFF475569),
    textTertiary = Color(0xFF64748B),
    activePillBg = Color(0xFF0F172A),
    activePillText = Color(0xFFFFFFFF),
    accentPrimary = MusicBrandColors.IndigoInk,
    accentSecondary = MusicBrandColors.ElectricCyan,
    navBackdrop = Color(0xEBFFFFFF),
    shadowColor = Color(0x1F0F172A)
)

val LocalLiquidGlass = compositionLocalOf { BaseDarkGlass }
val LocalDeviceTilt = compositionLocalOf { Offset.Zero }

@Composable
private fun rememberDeviceTiltOffset(): Offset {
    val context = LocalContext.current
    var tilt by remember { mutableStateOf(Offset.Zero) }

    DisposableEffect(context) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val accelerometer = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (manager == null || accelerometer == null) {
            return@DisposableEffect onDispose {}
        }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val nx = (-event.values[0] / 9.8f).coerceIn(-1f, 1f)
                val ny = ((event.values[1] - 4.5f) / 9.8f).coerceIn(-1f, 1f)
                // Gentle low-pass smoothing
                tilt = Offset(
                    x = tilt.x * 0.86f + nx * 0.14f,
                    y = tilt.y * 0.86f + ny * 0.14f
                )
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        manager.registerListener(listener, accelerometer, SensorManager.SENSOR_DELAY_UI)
        onDispose { manager.unregisterListener(listener) }
    }
    return tilt
}

@Composable
fun VybesMusicTheme(
    darkMode: Boolean,
    fontOption: MusicFontOption,
    artworkColors: DynamicArtworkColors,
    content: @Composable () -> Unit
) {
    val animatedPrimary by animateColorAsState(
        targetValue = artworkColors.primary,
        animationSpec = spring(stiffness = Spring.StiffnessVeryLow),
        label = "dynamicPrimary"
    )
    val animatedSecondary by animateColorAsState(
        targetValue = artworkColors.secondary,
        animationSpec = spring(stiffness = Spring.StiffnessVeryLow),
        label = "dynamicSecondary"
    )

    val palette = remember(darkMode, animatedPrimary, animatedSecondary) {
        (if (darkMode) BaseDarkGlass else BaseLightGlass).copy(
            accentPrimary = animatedPrimary,
            accentSecondary = animatedSecondary
        )
    }

    val colorScheme = remember(palette) {
        if (palette.isDark) {
            darkColorScheme(
                primary = palette.accentPrimary,
                onPrimary = Color.White,
                secondary = palette.accentSecondary,
                onSecondary = Color.Black,
                tertiary = MusicBrandColors.AuroraMagenta,
                background = palette.background,
                onBackground = palette.textPrimary,
                surface = palette.surface,
                onSurface = palette.textPrimary,
                surfaceVariant = palette.elevatedSurface,
                onSurfaceVariant = palette.textSecondary,
                outline = palette.borderStroke,
                error = MusicBrandColors.CoralAlert
            )
        } else {
            lightColorScheme(
                primary = palette.accentPrimary,
                onPrimary = Color.White,
                secondary = palette.accentSecondary,
                onSecondary = Color.White,
                tertiary = MusicBrandColors.AuroraMagenta,
                background = palette.background,
                onBackground = palette.textPrimary,
                surface = palette.surface,
                onSurface = palette.textPrimary,
                surfaceVariant = palette.elevatedSurfaceAlt,
                onSurfaceVariant = palette.textSecondary,
                outline = palette.borderStroke,
                error = MusicBrandColors.CoralAlert
            )
        }
    }

    val typography = remember(fontOption) { buildMusicTypography(fontOption) }
    val tilt = rememberDeviceTiltOffset()

    CompositionLocalProvider(
        LocalLiquidGlass provides palette,
        LocalDeviceTilt provides tilt
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            content = content
        )
    }
}
