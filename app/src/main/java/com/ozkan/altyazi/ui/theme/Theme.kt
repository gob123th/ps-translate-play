package com.ozkan.altyazi.ui.theme

import android.graphics.Typeface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.ozkan.altyazi.R
import com.ozkan.altyazi.data.SubtitleFont

object AppColors {
    val Background = Color(0xFF0A0D14)
    val Surface = Color(0xFF121826)
    val SurfaceHigh = Color(0xFF1A2233)
    val Outline = Color(0xFF263048)
    val Primary = Color(0xFF5B9BFF)
    val PrimaryDeep = Color(0xFF14213D)
    val Accent = Color(0xFFFFC74D)
    val Success = Color(0xFF3DDC97)
    val Danger = Color(0xFFFF6B6B)
    val TextPrimary = Color(0xFFE8ECF4)
    val TextSecondary = Color(0xFF9AA4B8)
    /** Stand-in for a game scene behind the subtitle preview. */
    val PreviewBackdrop = Color(0xFF151B27)

    val BrandGradient = Brush.linearGradient(listOf(Color(0xFF5B9BFF), Color(0xFF4A86F0)))
}

private val scheme = darkColorScheme(
    primary = AppColors.Primary,
    onPrimary = Color(0xFF0A0D14),
    primaryContainer = AppColors.PrimaryDeep,
    onPrimaryContainer = Color.White,
    secondary = AppColors.Accent,
    onSecondary = Color(0xFF1A1300),
    secondaryContainer = Color(0xFF3A3020),
    onSecondaryContainer = AppColors.Accent,
    background = AppColors.Background,
    onBackground = AppColors.TextPrimary,
    surface = AppColors.Surface,
    onSurface = AppColors.TextPrimary,
    surfaceVariant = AppColors.SurfaceHigh,
    onSurfaceVariant = AppColors.TextSecondary,
    surfaceContainerLow = AppColors.Surface,
    surfaceContainer = AppColors.SurfaceHigh,
    surfaceContainerHigh = AppColors.SurfaceHigh,
    outline = AppColors.Outline,
    outlineVariant = AppColors.Outline,
    error = AppColors.Danger,
)

/** Anuphan (Cadson Demak, SIL OFL 1.1): Thai + Latin, used across the app. */
val Anuphan = FontFamily(
    Font(R.font.anuphan_400, FontWeight.Normal),
    Font(R.font.anuphan_500, FontWeight.Medium),
    Font(R.font.anuphan_600, FontWeight.SemiBold),
    Font(R.font.anuphan_700, FontWeight.Bold),
)

private val base = Typography()

private val typography = Typography(
    displayLarge = base.displayLarge.copy(fontFamily = Anuphan),
    displayMedium = base.displayMedium.copy(fontFamily = Anuphan),
    displaySmall = base.displaySmall.copy(fontFamily = Anuphan),
    headlineLarge = base.headlineLarge.copy(fontFamily = Anuphan),
    headlineMedium = base.headlineMedium.copy(fontFamily = Anuphan, fontWeight = FontWeight.Bold),
    headlineSmall = base.headlineSmall.copy(fontFamily = Anuphan, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontFamily = Anuphan, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 28.sp, letterSpacing = 0.sp),
    titleMedium = TextStyle(fontFamily = Anuphan, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 24.sp),
    titleSmall = base.titleSmall.copy(fontFamily = Anuphan),
    labelLarge = TextStyle(fontFamily = Anuphan, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = base.labelMedium.copy(fontFamily = Anuphan),
    labelSmall = base.labelSmall.copy(fontFamily = Anuphan),
    bodyLarge = base.bodyLarge.copy(fontFamily = Anuphan),
    bodyMedium = TextStyle(fontFamily = Anuphan, fontSize = 14.sp, lineHeight = 22.sp),
    bodySmall = TextStyle(fontFamily = Anuphan, fontSize = 12.sp, lineHeight = 18.sp),
)

@Composable
fun AltyaziTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = typography, content = content)
}

fun SubtitleFont.toFontFamily(): FontFamily = when (this) {
    SubtitleFont.MODERN -> Anuphan
    SubtitleFont.MEDIUM -> FontFamily(Typeface.create("sans-serif-medium", Typeface.NORMAL))
    SubtitleFont.CONDENSED -> FontFamily(Typeface.create("sans-serif-condensed", Typeface.NORMAL))
    SubtitleFont.SERIF -> FontFamily.Serif
    SubtitleFont.MONO -> FontFamily.Monospace
    SubtitleFont.CASUAL -> FontFamily(Typeface.create("casual", Typeface.NORMAL))
}
