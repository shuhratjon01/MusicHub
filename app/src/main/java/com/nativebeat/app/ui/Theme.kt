package com.nativebeat.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.nativebeat.app.R

/** MusicHub — Modern Dark / Premium Minimalism */
object NbColors {
    val Background = Color(0xFF101116)
    val Background2 = Color(0xFF181A22)
    val Card = Color(0xFF20222C)
    val Surface = Color(0xFF272936)
    val TextPrimary = Color(0xFFF5F5F7)
    val TextSecondary = Color(0xFF9295A3)
    val Accent = Color(0xFF9B8AFB)
    val Accent2 = Color(0xFF83A9E8)
    val Divider = Color(0xFF30323D)
    val Danger = Color(0xFFFF7A87)
    val Warning = Color(0xFFFFC857)
}

@OptIn(ExperimentalTextApi::class)
private fun variable(res: Int, weight: FontWeight) =
    Font(res, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

val Manrope = FontFamily(
    variable(R.font.manrope, FontWeight.SemiBold),
    variable(R.font.manrope, FontWeight.Bold),
    variable(R.font.manrope, FontWeight.ExtraBold),
)

val Inter = FontFamily(
    variable(R.font.inter, FontWeight.Normal),
    variable(R.font.inter, FontWeight.Medium),
    variable(R.font.inter, FontWeight.SemiBold),
)

private val scheme = darkColorScheme(
    primary = NbColors.Accent,
    onPrimary = Color(0xFF17132E),
    secondary = NbColors.Accent2,
    onSecondary = Color(0xFF0E1A2E),
    background = NbColors.Background,
    onBackground = NbColors.TextPrimary,
    surface = NbColors.Background2,
    onSurface = NbColors.TextPrimary,
    surfaceVariant = NbColors.Surface,
    onSurfaceVariant = NbColors.TextSecondary,
    surfaceContainer = NbColors.Card,
    surfaceContainerHigh = NbColors.Surface,
    outline = NbColors.Divider,
    outlineVariant = NbColors.Divider,
    error = NbColors.Danger,
)

private val typography = Typography(
    headlineLarge = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 32.sp, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
    bodyLarge = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
    labelMedium = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 12.sp),
)

@Composable
fun NativeBeatTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = typography, content = content)
}
