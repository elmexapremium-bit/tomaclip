package com.tomaclip.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.tomaclip.app.R
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Orange = Color(0xFFFF7A1A)
val OrangeLight = Color(0xFFFFB224)
val OrangeDeep = Color(0xFFFF4D1A)
val BrandGradient = Brush.linearGradient(listOf(OrangeLight, OrangeDeep))

private val LightColors = lightColorScheme(
    primary = Color(0xFFE85D0C),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBC9),
    onPrimaryContainer = Color(0xFF341100),
    secondary = Color(0xFF77574A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDBCF),
    onSecondaryContainer = Color(0xFF2C160C),
    background = Color(0xFFFFF7F0),
    onBackground = Color(0xFF221A16),
    surface = Color(0xFFFFF7F0),
    onSurface = Color(0xFF221A16),
    surfaceVariant = Color(0xFFF5DED5),
    onSurfaceVariant = Color(0xFF53433C),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFF4EF),
    surfaceContainer = Color(0xFFFCEDE6),
    surfaceContainerHigh = Color(0xFFF6E7E0),
    surfaceContainerHighest = Color(0xFFF0E1DA),
    outline = Color(0xFF85736B),
    outlineVariant = Color(0xFFD8C2B9),
    error = Color(0xFFBA1A1A),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFF8A3D),
    onPrimary = Color(0xFF2B0F00),
    primaryContainer = Color(0xFF6E2C00),
    onPrimaryContainer = Color(0xFFFFDBC9),
    secondary = Color(0xFFE7BDAD),
    onSecondary = Color(0xFF442A1F),
    secondaryContainer = Color(0xFF5D4034),
    onSecondaryContainer = Color(0xFFFFDBCF),
    background = Color(0xFF110D0B),
    onBackground = Color(0xFFF0DFD8),
    surface = Color(0xFF110D0B),
    onSurface = Color(0xFFF0DFD8),
    surfaceVariant = Color(0xFF3A2F2A),
    onSurfaceVariant = Color(0xFFD8C2B9),
    surfaceContainerLowest = Color(0xFF0F0C0A),
    surfaceContainerLow = Color(0xFF1B1714),
    surfaceContainer = Color(0xFF211C19),
    surfaceContainerHigh = Color(0xFF2B2522),
    surfaceContainerHighest = Color(0xFF36302C),
    outline = Color(0xFFA08D85),
    outlineVariant = Color(0xFF53433C),
    error = Color(0xFFFFB4AB),
)

@OptIn(ExperimentalTextApi::class)
private fun bricolage(weight: FontWeight) = Font(
    resId = R.font.bricolage,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

val Bricolage = FontFamily(
    bricolage(FontWeight.Normal),
    bricolage(FontWeight.Medium),
    bricolage(FontWeight.SemiBold),
    bricolage(FontWeight.Bold),
    bricolage(FontWeight.ExtraBold),
)

private fun TextStyle.b(weight: FontWeight? = null) =
    copy(fontFamily = Bricolage, fontWeight = weight ?: fontWeight)

private val AppTypography = Typography().let { t ->
    t.copy(
        displayLarge = t.displayLarge.b(FontWeight.ExtraBold),
        displayMedium = t.displayMedium.b(FontWeight.ExtraBold),
        displaySmall = t.displaySmall.b(FontWeight.ExtraBold),
        headlineLarge = t.headlineLarge.b(FontWeight.ExtraBold),
        headlineMedium = t.headlineMedium.b(FontWeight.ExtraBold).copy(letterSpacing = (-0.5).sp),
        headlineSmall = t.headlineSmall.b(FontWeight.Bold),
        titleLarge = t.titleLarge.b(FontWeight.Bold),
        titleMedium = t.titleMedium.b(FontWeight.SemiBold),
        titleSmall = t.titleSmall.b(FontWeight.SemiBold),
        bodyLarge = t.bodyLarge.b(),
        bodyMedium = t.bodyMedium.b(),
        bodySmall = t.bodySmall.b(),
        labelLarge = t.labelLarge.b(FontWeight.SemiBold),
        labelMedium = t.labelMedium.b(FontWeight.SemiBold),
        labelSmall = t.labelSmall.b(FontWeight.Medium),
    )
}

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
)

@Composable
fun TomaClipTheme(dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
