package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R

// Exact semantic palette ported from mini-swg/management-ui/static/css/style.css
val SwgPrimary = Color(0xFF2563EB)
val SwgPrimaryHover = Color(0xFF1D4ED8)
val SwgPrimaryLight = Color(0xFFEFF6FF)
val SwgPrimaryDarkContainer = Color(0xFF1E3A8A)

val SwgSuccess = Color(0xFF10B981)
val SwgDanger = Color(0xFFEF4444)
val SwgWarning = Color(0xFFF59E0B)
val SwgInfo = Color(0xFF3B82F6)
val SwgNeutralBadge = Color(0xFF6B7280)

val SwgLightBg = Color(0xFFF8FAFC)
val SwgLightSurface = Color(0xFFFFFFFF)
val SwgLightSurfaceHover = Color(0xFFF1F5F9)
val SwgLightTextPrimary = Color(0xFF1E293B)
val SwgLightTextSecondary = Color(0xFF64748B)
val SwgLightTextMuted = Color(0xFF94A3B8)
val SwgLightBorder = Color(0xFFE2E8F0)

val SwgDarkBg = Color(0xFF0F172A)
val SwgDarkSurface = Color(0xFF1E293B)
val SwgDarkSurfaceHover = Color(0xFF334155)
val SwgDarkTextPrimary = Color(0xFFF1F5F9)
val SwgDarkTextSecondary = Color(0xFFCBD5E1)
val SwgDarkTextMuted = Color(0xFF94A3B8)
val SwgDarkBorder = Color(0xFF334155)

data class SwgSemanticColors(
    val success: Color,
    val successBg: Color,
    val warning: Color,
    val warningBg: Color,
    val danger: Color,
    val dangerBg: Color,
    val info: Color,
    val infoBg: Color,
    val mutedText: Color,
    val border: Color,
    val surfaceHover: Color,
    val primaryLight: Color,
    val isDark: Boolean
)

private val LightSemanticColors = SwgSemanticColors(
    success = Color(0xFF166534),
    successBg = Color(0xFFDCFCE7),
    warning = Color(0xFF92400E),
    warningBg = Color(0xFFFEF3C7),
    danger = Color(0xFF991B1B),
    dangerBg = Color(0xFFFEE2E2),
    info = Color(0xFF1E40AF),
    infoBg = Color(0xFFDBEAFE),
    mutedText = SwgLightTextMuted,
    border = SwgLightBorder,
    surfaceHover = SwgLightSurfaceHover,
    primaryLight = SwgPrimaryLight,
    isDark = false
)

private val DarkSemanticColors = SwgSemanticColors(
    success = Color(0xFF34D399),
    successBg = Color(0xFF064E3B),
    warning = Color(0xFFFBBF24),
    warningBg = Color(0xFF78350F),
    danger = Color(0xFFF87171),
    dangerBg = Color(0xFF7F1D1D),
    info = Color(0xFF60A5FA),
    infoBg = Color(0xFF1E3A8A),
    mutedText = SwgDarkTextMuted,
    border = SwgDarkBorder,
    surfaceHover = SwgDarkSurfaceHover,
    primaryLight = Color(0xFF1E3A8A),
    isDark = true
)

val LocalSwgColors = staticCompositionLocalOf { LightSemanticColors }

private val LightColorScheme = lightColorScheme(
    primary = SwgPrimary,
    onPrimary = Color.White,
    primaryContainer = SwgPrimaryLight,
    onPrimaryContainer = SwgPrimaryHover,
    secondary = SwgInfo,
    onSecondary = Color.White,
    secondaryContainer = SwgLightSurfaceHover,
    onSecondaryContainer = SwgLightTextPrimary,
    tertiary = SwgSuccess,
    onTertiary = Color.White,
    background = SwgLightBg,
    onBackground = SwgLightTextPrimary,
    surface = SwgLightSurface,
    onSurface = SwgLightTextPrimary,
    surfaceVariant = SwgLightSurfaceHover,
    onSurfaceVariant = SwgLightTextSecondary,
    outline = SwgLightBorder,
    outlineVariant = SwgLightBorder,
    error = SwgDanger,
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF991B1B)
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF3B82F6),
    onPrimary = Color.White,
    primaryContainer = SwgPrimaryDarkContainer,
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = Color(0xFF60A5FA),
    onSecondary = SwgDarkBg,
    secondaryContainer = SwgDarkSurfaceHover,
    onSecondaryContainer = SwgDarkTextPrimary,
    tertiary = SwgSuccess,
    onTertiary = SwgDarkBg,
    background = SwgDarkBg,
    onBackground = SwgDarkTextPrimary,
    surface = SwgDarkSurface,
    onSurface = SwgDarkTextPrimary,
    surfaceVariant = SwgDarkSurfaceHover,
    onSurfaceVariant = SwgDarkTextSecondary,
    outline = SwgDarkBorder,
    outlineVariant = SwgDarkBorder,
    error = Color(0xFFF87171),
    onError = SwgDarkBg,
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2)
)

val InterFontFamily = FontFamily(
    Font(R.font.inter, FontWeight.Normal),
    Font(R.font.inter, FontWeight.Medium),
    Font(R.font.inter, FontWeight.SemiBold),
    Font(R.font.inter, FontWeight.Bold)
)

val JetBrainsMonoFontFamily = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium),
    Font(R.font.jetbrains_mono, FontWeight.SemiBold)
)

val SwgTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.4).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp
    ),
    titleMedium = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    titleSmall = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    bodySmall = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelLarge = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.4.sp
    ),
    labelSmall = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        lineHeight = 12.sp,
        letterSpacing = 0.4.sp
    )
)

val SwgShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun MiniSwgTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val semanticColors = if (darkTheme) DarkSemanticColors else LightSemanticColors
    CompositionLocalProvider(LocalSwgColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SwgTypography,
            shapes = SwgShapes,
            content = content
        )
    }
}
