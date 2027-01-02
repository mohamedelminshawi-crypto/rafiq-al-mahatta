package com.rafiqalmahatta.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Rafiq Al-Mahatta Official Visual Identity — Deep Navy Blue, Turquoise, and Crisp White
// Engineered for WCAG high-contrast legibility for blind & low-vision travelers
val NavyMidnight = Color(0xFF0C2039)
val NavySurface = Color(0xFF132C4D)
val NavySurfaceVariant = Color(0xFF1C3A61)
val TurquoisePrimary = Color(0xFF14B8A6)
val TurquoiseBright = Color(0xFF2DD4BF)
val TurquoiseDeep = Color(0xFF0F766E)
val AmberBeacon = Color(0xFFFFB703)
val CoralStop = Color(0xFFE63946)
val CrispWhite = Color(0xFFFFFFFF)
val SoftIce = Color(0xFFE8F1F8)
val MutedSlate = Color(0xFFBBD0E4)

private val HighContrastDarkColors = darkColorScheme(
    primary = TurquoiseBright,
    onPrimary = Color(0xFF042220),
    primaryContainer = Color(0xFF0B4F4A),
    onPrimaryContainer = Color(0xFFC8FAF2),
    secondary = Color(0xFF7DD3FC),
    onSecondary = Color(0xFF052336),
    secondaryContainer = Color(0xFF133C5E),
    onSecondaryContainer = Color(0xFFD6EFFF),
    tertiary = AmberBeacon,
    onTertiary = Color(0xFF1A1100),
    tertiaryContainer = Color(0xFF473100),
    onTertiaryContainer = Color(0xFFFFE08A),
    error = CoralStop,
    onError = Color.White,
    errorContainer = Color(0xFF5C0E16),
    onErrorContainer = Color(0xFFFFDAD9),
    background = NavyMidnight,
    onBackground = CrispWhite,
    surface = NavySurface,
    onSurface = CrispWhite,
    surfaceVariant = NavySurfaceVariant,
    onSurfaceVariant = MutedSlate,
    outline = Color(0xFF4E6F94)
)

private val HighContrastLightColors = lightColorScheme(
    primary = NavyMidnight,
    onPrimary = CrispWhite,
    primaryContainer = Color(0xFFD6E8FA),
    onPrimaryContainer = Color(0xFF071A30),
    secondary = TurquoiseDeep,
    onSecondary = CrispWhite,
    secondaryContainer = Color(0xFFCCFBF1),
    onSecondaryContainer = Color(0xFF042F2E),
    tertiary = Color(0xFFB46900),
    onTertiary = CrispWhite,
    tertiaryContainer = Color(0xFFFFE8B3),
    onTertiaryContainer = Color(0xFF331C00),
    error = Color(0xFFB00020),
    onError = CrispWhite,
    errorContainer = Color(0xFFFFDAD9),
    onErrorContainer = Color(0xFF410006),
    background = Color(0xFFF6FAFD),
    onBackground = NavyMidnight,
    surface = CrispWhite,
    onSurface = NavyMidnight,
    surfaceVariant = SoftIce,
    onSurfaceVariant = Color(0xFF2B4363),
    outline = Color(0xFF526E8F)
)

val AccessibleTypography = Typography(
    displaySmall = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 42.sp
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 34.sp
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 30.sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 28.sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 25.sp
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 17.sp,
        lineHeight = 25.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    )
)

@Composable
fun RafiqAlMahattaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) HighContrastDarkColors else HighContrastLightColors
    MaterialTheme(
        colorScheme = colorScheme,
        typography = AccessibleTypography,
        content = content
    )
}
