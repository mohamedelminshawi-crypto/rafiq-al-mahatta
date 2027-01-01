package com.rafiqalmahatta.app.ui.permissions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.rafiqalmahatta.app.ui.accessibility.AccessiblePrimaryButton
import com.rafiqalmahatta.app.ui.accessibility.localized

enum class PermissionStage {
    FOREGROUND_LOCATION,
    BACKGROUND_LOCATION,
    NOTIFICATIONS,
    READY
}

fun nextMissingPermissionStage(context: Context): PermissionStage {
    val hasFine = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

    if (!hasFine) {
        return PermissionStage.FOREGROUND_LOCATION
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val hasBg = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasBg) {
            return PermissionStage.BACKGROUND_LOCATION
        }
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val hasNotif = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasNotif) {
            return PermissionStage.NOTIFICATIONS
        }
    }

    return PermissionStage.READY
}

/**
 * Staged Android runtime permission dialog complying with Android 11+ background location rules:
 * 1. Foreground precise location
 * 2. Background location ("Allow all the time") with clear screen-off rationale
 * 3. Notifications (Android 13+) for persistent foreground service status
 */
@Composable
fun StagedPermissionFlowDialog(
    isArabic: Boolean,
    onDismiss: () -> Unit,
    onPermissionsReady: () -> Unit
) {
    val context = LocalContext.current
    var stage by remember { mutableStateOf(nextMissingPermissionStage(context)) }
    val hasCoarseAlready = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_COARSE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

    val fgLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        stage = nextMissingPermissionStage(context)
    }

    val singleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        stage = nextMissingPermissionStage(context)
    }

    LaunchedEffect(stage) {
        if (stage == PermissionStage.READY) {
            onPermissionsReady()
        }
    }

    if (stage == PermissionStage.READY) return

    val title = when (stage) {
        PermissionStage.FOREGROUND_LOCATION -> localized(
            isArabic,
            "الخطوة 1: إذن الموقع الجغرافي",
            "Step 1: Location Permission"
        )
        PermissionStage.BACKGROUND_LOCATION -> localized(
            isArabic,
            "الخطوة 2: تتبع الموقع في الخلفية",
            "Step 2: Background Location"
        )
        PermissionStage.NOTIFICATIONS -> localized(
            isArabic,
            "الخطوة 3: إذن الإشعارات",
            "Step 3: Notification Permission"
        )
        PermissionStage.READY -> ""
    }

    val body = when (stage) {
        PermissionStage.FOREGROUND_LOCATION -> localized(
            isArabic,
            "يحتاج رفيق المحطة إلى موقعك الدقيق لحساب الوقت والمسافة المتبقية حتى وصولك وتنبيهك صوتياً قبل المحطة.",
            "Rafiq Al-Mahatta needs precise location access to calculate remaining ETA and alert you by voice before your stop."
        )
        PermissionStage.BACKGROUND_LOCATION -> localized(
            isArabic,
            "لضمان استمرار التنبيه حتى عند إطفاء الشاشة أو استخدام تطبيق آخر، اختر «السماح طوال الوقت» في الشاشة التالية.",
            "To keep alerts working reliably while your screen is off or in another app, choose 'Allow all the time' on the next screen."
        )
        PermissionStage.NOTIFICATIONS -> localized(
            isArabic,
            "يُستخدم إشعار دائم لعرض حالة الرحلة النشطة وأزرار الغفوة وإيقاف الرحلة بسرعة مع TalkBack.",
            "A persistent notification keeps your active trip alive and exposes quick Snooze and Stop buttons for TalkBack."
        )
        PermissionStage.READY -> ""
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = title, style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(text = body, style = MaterialTheme.typography.bodyLarge)
            }
        },
        confirmButton = {
            AccessiblePrimaryButton(
                text = localized(isArabic, "منح الإذن", "Grant Permission"),
                onClick = {
                    when (stage) {
                        PermissionStage.FOREGROUND_LOCATION -> {
                            fgLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        }
                        PermissionStage.BACKGROUND_LOCATION -> {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                singleLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                            } else {
                                onPermissionsReady()
                            }
                        }
                        PermissionStage.NOTIFICATIONS -> {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                singleLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                onPermissionsReady()
                            }
                        }
                        PermissionStage.READY -> onPermissionsReady()
                    }
                },
                modifier = Modifier.padding(top = 4.dp)
            )
        },
        dismissButton = {
            // Allow proceeding if skipping optional stage or already holding coarse location
            if (stage != PermissionStage.FOREGROUND_LOCATION || hasCoarseAlready) {
                TextButton(onClick = onPermissionsReady) {
                    Text(localized(isArabic, "المتابعة الآن بدون هذا الإذن", "Continue without this"))
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text(localized(isArabic, "إلغاء", "Cancel"))
                }
            }
        }
    )
}
