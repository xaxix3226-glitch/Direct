package com.director.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

object DirectorColors {
    val Background = Color(0xFF0B0A14)
    val BackgroundGlow = Color(0xFF1A1338)
    val Surface = Color(0xFF171525)
    val SurfaceElevated = Color(0xFF1F1C33)
    val Hairline = Color(0xFF2C2845)
    val HairlineStrong = Color(0xFF3E3861)

    // Primary lavender-violet accent (alias kept as AccentBlue for compatibility)
    val AccentBlue = Color(0xFF8B7BFF)
    val AccentViolet = Color(0xFF8B7BFF)
    val AccentVioletLight = Color(0xFFB4AAFF)
    val AccentVioletDeep = Color(0xFF6956EE)
    val OnAccentBlue = Color(0xFF0B0A14)

    // Cut tile & mint-teal waveform tokens from PDF
    val CutTileStart = Color(0xFF1E5A71)
    val CutTileEnd = Color(0xFF0F2D3D)
    val CutTileBorder = Color(0xFF245A73)
    val WaveformMint = Color(0xFF3DD6B5)

    // Typography tokens
    val TextPrimary = Color(0xFFF4F3FA)
    val TextSecondary = Color(0xFF9895AD)
    val TextMuted = Color(0xFF6E6B84)

    val Destructive = Color(0xFFEF4444)
    val SuccessCool = Color(0xFF3DD6B5)

    val BackdropGradient: Brush
        get() = Brush.verticalGradient(
            colors = listOf(BackgroundGlow, Color(0xFF110E22), Background),
            startY = 0f,
            endY = 920f
        )

    val PrimaryCtaGradient: Brush
        get() = Brush.horizontalGradient(
            colors = listOf(Color(0xFFC2B9FF), AccentViolet, AccentVioletDeep)
        )

    val NewVideoTileGradient: Brush
        get() = Brush.linearGradient(
            colors = listOf(Color(0xFFA294FF), Color(0xFF7B67F8), Color(0xFF614DE2))
        )

    val CutTileGradient: Brush
        get() = Brush.linearGradient(
            colors = listOf(CutTileStart, Color(0xFF143C4F), CutTileEnd)
        )
}

private val DirectorDarkColorScheme = darkColorScheme(
    primary = DirectorColors.AccentViolet,
    onPrimary = DirectorColors.OnAccentBlue,
    secondary = DirectorColors.WaveformMint,
    onSecondary = DirectorColors.OnAccentBlue,
    background = DirectorColors.Background,
    onBackground = DirectorColors.TextPrimary,
    surface = DirectorColors.Surface,
    onSurface = DirectorColors.TextPrimary,
    surfaceVariant = DirectorColors.SurfaceElevated,
    onSurfaceVariant = DirectorColors.TextSecondary,
    outline = DirectorColors.Hairline,
    error = DirectorColors.Destructive,
    onError = Color.White
)

@Composable
fun DirectorTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DirectorDarkColorScheme,
        content = content
    )
}

