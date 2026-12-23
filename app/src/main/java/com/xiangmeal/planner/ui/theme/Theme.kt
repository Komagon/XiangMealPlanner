package com.xiangmeal.planner.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Swiss Aesthetic Tokens: Pure White + Crisp Neutral + Vermilion (#C93A22, WCAG AA 5.11:1) & Pine Green (#116A4B, 6.59:1)
val SwissWhite = Color(0xFFFFFFFF)
val SwissNeutralSurface = Color(0xFFF5F5F7)
val SwissInk = Color(0xFF111111)
val SwissMutedInk = Color(0xFF52525B)
val SwissHairline = Color(0xFFE4E4E7)
val SwissVermilion = Color(0xFFC93A22)
val SwissVermilionTint = Color(0xFFFFEFEA)
val SwissPine = Color(0xFF116A4B)
val SwissPineTint = Color(0xFFEDF6F2)

private val SwissLightColors = lightColorScheme(
    primary = SwissVermilion,
    onPrimary = SwissWhite,
    primaryContainer = SwissVermilionTint,
    onPrimaryContainer = SwissInk,
    secondary = SwissPine,
    onSecondary = SwissWhite,
    secondaryContainer = SwissPineTint,
    onSecondaryContainer = SwissPine,
    tertiary = SwissVermilion,
    onTertiary = SwissWhite,
    tertiaryContainer = SwissNeutralSurface,
    onTertiaryContainer = SwissInk,
    background = SwissWhite,
    onBackground = SwissInk,
    surface = SwissWhite,
    onSurface = SwissInk,
    surfaceVariant = SwissNeutralSurface,
    onSurfaceVariant = SwissMutedInk,
    outline = SwissHairline,
    outlineVariant = SwissHairline,
    error = SwissVermilion,
    onError = SwissWhite,
    errorContainer = SwissVermilionTint,
    onErrorContainer = SwissInk
)

private val SwissDarkColors = darkColorScheme(
    primary = Color(0xFFFF6B52),
    onPrimary = Color(0xFF111111),
    primaryContainer = Color(0xFF2A1815),
    onPrimaryContainer = Color(0xFFFFDAD2),
    secondary = Color(0xFF4DC496),
    onSecondary = Color(0xFF0A1F17),
    secondaryContainer = Color(0xFF12261F),
    onSecondaryContainer = Color(0xFFBCEAD6),
    background = Color(0xFF0A0A0B),
    onBackground = Color(0xFFFAFAFA),
    surface = Color(0xFF111113),
    onSurface = Color(0xFFFAFAFA),
    surfaceVariant = Color(0xFF1B1B1F),
    onSurfaceVariant = Color(0xFFA1A1AA),
    outline = Color(0xFF27272A),
    outlineVariant = Color(0xFF3F3F46),
    error = Color(0xFFFF6B52),
    onError = Color(0xFF111111),
    errorContainer = Color(0xFF2A1815),
    onErrorContainer = Color(0xFFFFDAD2)
)

private val SwissShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp),
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(4.dp),
    large = RoundedCornerShape(6.dp),
    extraLarge = RoundedCornerShape(6.dp)
)

private val SwissTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 36.sp,
        lineHeight = 40.sp,
        letterSpacing = (-1.0).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.5).sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.25).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 21.sp,
        letterSpacing = (-0.1).sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 16.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 15.sp
    )
)

@Composable
fun XiangMealTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) SwissDarkColors else SwissLightColors,
        shapes = SwissShapes,
        typography = SwissTypography,
        content = content
    )
}
