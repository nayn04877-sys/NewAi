package com.forgelab.ai.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Midnight = Color(0xFF060B1A)
val DeepNavy = Color(0xFF0A1226)
val SurfaceGlass = Color(0xCC101B36)
val BorderSoft = Color(0x3327E0FF)
val NeonCyan = Color(0xFF00F0FF)
val NeonCyanDim = Color(0xFF00B8C8)
val NeonMint = Color(0xFF4DFFC4)
val Danger = Color(0xFFFF6B81)
val Warning = Color(0xFFFFC46B)
val TextPrimary = Color(0xFFE6F4FF)
val TextSecondary = Color(0xFF8FA6C4)
val TextMuted = Color(0xFF5E7392)

private val scheme = darkColorScheme(
    primary = NeonCyan,
    onPrimary = Midnight,
    primaryContainer = Color(0xFF0A2A38),
    onPrimaryContainer = NeonCyan,
    secondary = NeonMint,
    onSecondary = Midnight,
    tertiary = Warning,
    background = Midnight,
    onBackground = TextPrimary,
    surface = DeepNavy,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceGlass,
    onSurfaceVariant = TextSecondary,
    error = Danger,
    onError = Midnight,
    outline = BorderSoft
)

private val forgeTypography = Typography(
    displaySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, letterSpacing = (-0.4).sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 22.sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 19.sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 15.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 15.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 13.5.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 13.sp, letterSpacing = 0.2.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 10.5.sp, letterSpacing = 0.8.sp)
)

val Mono = FontFamily.Monospace

@Composable
fun ForgeLabTheme(content: @Composable () -> Unit) {
    @Suppress("UNUSED_EXPRESSION")
    isSystemInDarkTheme()
    MaterialTheme(colorScheme = scheme, typography = forgeTypography, content = content)
}
