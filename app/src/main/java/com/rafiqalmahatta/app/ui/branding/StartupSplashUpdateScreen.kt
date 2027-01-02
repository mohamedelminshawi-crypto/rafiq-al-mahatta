package com.rafiqalmahatta.app.ui.branding

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rafiqalmahatta.app.BuildConfig
import com.rafiqalmahatta.app.R
import com.rafiqalmahatta.app.ui.accessibility.localized
import com.rafiqalmahatta.app.ui.theme.CrispWhite
import com.rafiqalmahatta.app.ui.theme.NavyMidnight
import com.rafiqalmahatta.app.ui.theme.TurquoiseBright
import com.rafiqalmahatta.app.ui.theme.TurquoisePrimary
import kotlinx.coroutines.delay

/**
 * State machine for the Startup Brand Splash & Automatic Update Check screen.
 */
sealed interface StartupSplashState {
    data object Checking : StartupSplashState
    data class UpToDate(val currentVersionName: String) : StartupSplashState
    data class UpdateAvailable(val currentVersionName: String, val newVersionName: String) : StartupSplashState
    data object CheckFailed : StartupSplashState
    data object Ready : StartupSplashState
}

/**
 * Reusable high-resolution Rafiq Al-Mahatta Brand Logo with optional calm halo animation.
 * Visual motion is strictly supplementary and hidden from accessibility trees so screen readers
 * never depend on animation to convey status.
 */
@Composable
fun RafiqBrandLogo(
    isArabic: Boolean,
    logoSize: Dp = 128.dp,
    isLoading: Boolean = false,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "rafiq_logo_halo")
    val haloScale by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.14f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "halo_scale"
    )
    val haloAlpha by infiniteTransition.animateFloat(
        initialValue = 0.28f,
        targetValue = 0.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "halo_alpha"
    )

    val logoDescription = localized(
        isArabic,
        "شعار تطبيق رفيق المحطة: قطار حديث داخل علامة الموقع الجغرافي مع موجات صوتية للإرشاد الصوتي",
        "Rafiq Al-Mahatta logo: modern train inside a geolocation pin with voice guidance sound waves"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(logoSize + 28.dp)
    ) {
        if (isLoading) {
            Box(
                modifier = Modifier
                    .size(logoSize + 22.dp)
                    .scale(haloScale)
                    .alpha(haloAlpha)
                    .clip(CircleShape)
                    .background(TurquoiseBright)
                    .clearAndSetSemantics {}
            )
        }

        Surface(
            shape = RoundedCornerShape(logoSize * 0.24f),
            color = NavyMidnight,
            shadowElevation = 10.dp,
            modifier = Modifier
                .size(logoSize)
                .border(
                    width = 2.dp,
                    color = TurquoisePrimary.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(logoSize * 0.24f)
                )
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_rafiq_logo_hd),
                contentDescription = logoDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(logoSize * 0.24f))
            )
        }
    }
}

/**
 * Full-screen Startup & Update-Check Splash Screen:
 * - Centered brand logo
 * - App name «رفيق المحطة» + tagline «رفيقك في كل رحلة»
 * - Live update-check status text + calm, non-essential loading animation
 * - Screen-reader friendly (`liveRegion = Polite`, heading hierarchy, skip action if slow)
 * - Updates status with the actual check result and transitions cleanly into the main app.
 */
@Composable
fun StartupSplashUpdateScreen(
    isArabic: Boolean,
    splashState: StartupSplashState,
    onContinueToApp: () -> Unit
) {
    var showSkipButton by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        delay(2_200L)
        showSkipButton = true
    }

    LaunchedEffect(splashState) {
        when (splashState) {
            StartupSplashState.Checking -> Unit
            StartupSplashState.Ready -> {
                delay(750L)
                onContinueToApp()
            }
            is StartupSplashState.UpToDate,
            is StartupSplashState.UpdateAvailable,
            StartupSplashState.CheckFailed -> {
                delay(1_150L)
                onContinueToApp()
            }
        }
    }

    val isLoading = splashState is StartupSplashState.Checking

    val statusText = when (splashState) {
        StartupSplashState.Checking -> localized(
            isArabic,
            "جارٍ التحقق من وجود تحديثات...",
            "Checking for updates..."
        )
        is StartupSplashState.UpToDate -> localized(
            isArabic,
            "التطبيق محدّث على آخر إصدار (${splashState.currentVersionName})",
            "App is up to date (v${splashState.currentVersionName})"
        )
        is StartupSplashState.UpdateAvailable -> localized(
            isArabic,
            "يتوفر إصدار جديد (${splashState.newVersionName}). جارٍ فتح التطبيق...",
            "New version available (v${splashState.newVersionName}). Opening app..."
        )
        StartupSplashState.CheckFailed -> localized(
            isArabic,
            "تعذر التحقق من التحديثات حاليًا. جارٍ فتح التطبيق...",
            "Could not check for updates right now. Opening app..."
        )
        StartupSplashState.Ready -> localized(
            isArabic,
            "مرحبًا بك، جارٍ فتح التطبيق...",
            "Welcome, opening app..."
        )
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        NavyMidnight,
                        Color(0xFF102A4A),
                        NavyMidnight
                    )
                )
            )
            .padding(horizontal = 28.dp, vertical = 32.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth()
        ) {
            RafiqBrandLogo(
                isArabic = isArabic,
                logoSize = 136.dp,
                isLoading = isLoading
            )

            Spacer(modifier = Modifier.height(22.dp))

            Text(
                text = localized(isArabic, "رفيق المحطة", "Rafiq Al-Mahatta"),
                style = MaterialTheme.typography.displaySmall.copy(
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = CrispWhite,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() }
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = localized(isArabic, "رفيقك في كل رحلة", "Your Companion on Every Journey"),
                style = MaterialTheme.typography.titleMedium,
                color = TurquoiseBright,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(34.dp))

            // Accessible live status region — fully understandable without relying on motion
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodyLarge,
                color = CrispWhite.copy(alpha = 0.94f),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        liveRegion = LiveRegionMode.Polite
                        contentDescription = statusText
                    }
            )

            Spacer(modifier = Modifier.height(16.dp))

            if (isLoading) {
                LinearProgressIndicator(
                    color = TurquoiseBright,
                    trackColor = CrispWhite.copy(alpha = 0.16f),
                    modifier = Modifier
                        .fillMaxWidth(0.72f)
                        .height(5.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .clearAndSetSemantics {}
                )
            } else {
                Spacer(modifier = Modifier.height(5.dp))
            }

            if (showSkipButton && isLoading) {
                Spacer(modifier = Modifier.height(28.dp))
                OutlinedButton(
                    onClick = onContinueToApp,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.defaultMinSize(minHeight = 52.dp)
                ) {
                    Text(
                        text = localized(isArabic, "متابعة إلى التطبيق الآن", "Continue to App Now"),
                        color = CrispWhite,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        Text(
            text = localized(
                isArabic,
                "الإصدار ${BuildConfig.VERSION_NAME}",
                "Version ${BuildConfig.VERSION_NAME}"
            ),
            style = MaterialTheme.typography.bodySmall,
            color = CrispWhite.copy(alpha = 0.55f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp)
        )
    }
}

/**
 * Centered Brand Identity Header for the In-Settings Update Check screen:
 * Displays logo + «رفيق المحطة» + «رفيقك في كل رحلة» + live update status & calm loading bar.
 */
@Composable
fun UpdateScreenBrandHeader(
    isArabic: Boolean,
    isChecking: Boolean,
    statusText: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = NavyMidnight,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 20.dp)
        ) {
            RafiqBrandLogo(
                isArabic = isArabic,
                logoSize = 92.dp,
                isLoading = isChecking
            )
            Text(
                text = localized(isArabic, "رفيق المحطة", "Rafiq Al-Mahatta"),
                style = MaterialTheme.typography.headlineSmall,
                color = CrispWhite,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = localized(isArabic, "رفيقك في كل رحلة", "Your Companion on Every Journey"),
                style = MaterialTheme.typography.bodyLarge,
                color = TurquoiseBright,
                textAlign = TextAlign.Center
            )
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodyMedium,
                color = CrispWhite.copy(alpha = 0.90f),
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics {
                    liveRegion = LiveRegionMode.Polite
                }
            )
            if (isChecking) {
                LinearProgressIndicator(
                    color = TurquoiseBright,
                    trackColor = CrispWhite.copy(alpha = 0.18f),
                    modifier = Modifier
                        .fillMaxWidth(0.75f)
                        .height(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .clearAndSetSemantics {}
                )
            }
        }
    }
}
