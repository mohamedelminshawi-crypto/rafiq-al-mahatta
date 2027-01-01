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

// High-contrast accessible palette engineered for low-vision legibility
val NavyMidnight = Color(0xFF0B132B)
val NavySurface = Color(0xFF1C2541)
val NavySurfaceVariant = Color(0xFF283655)
val AmberBeacon = Color(0xFFFFB703)
val AmberDark = Color(0xFFB46900)
val TealSignal = Color(0xFF2EC4B6)
val CoralStop = Color(0xFFE63946)
val CrispWhite = Color(0xFFFDFEFE)
val SoftIce = Color(0xFFE8EEF5)
val MutedSlate = Color(0xFFB8C5D6)

private val HighContrastDarkColors = darkColorScheme(
    primary = AmberBeacon,
    onPrimary = Color(0xFF1A1100),
    primaryContainer = Color(0xFF473100),
    onPrimaryContainer = Color(0xFFFFE08A),
    secondary = TealSignal,
    onSecondary = Color(0xFF00201D),
    secondaryContainer = Color(0xFF004D46),
    onSecondaryContainer = Color(0xFFB5F5EE),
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
    outline = Color(0xFF5A6B8C)
)

private val HighContrastLightColors = lightColorScheme(
    primary = Color(0xFF0D3B66),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E6FA),
    onPrimaryContainer = Color(0xFF07223B),
    secondary = Color(0xFF006D63),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFC5F2EC),
    onSecondaryContainer = Color(0xFF002E29),
    error = Color(0xFFB00020),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD9),
    onErrorContainer = Color(0xFF410006),
    background = Color(0xFFF7F9FC),
    onBackground = Color(0xFF0B132B),
    surface = Color.White,
    onSurface = Color(0xFF0B132B),
    surfaceVariant = SoftIce,
    onSurfaceVariant = Color(0xFF33415C),
    outline = Color(0xFF5C6B82)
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
