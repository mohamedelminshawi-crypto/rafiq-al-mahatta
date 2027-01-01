package com.rafiqalmahatta.app.ui.active

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SignalWifiOff
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Traffic
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.rafiqalmahatta.app.domain.engine.AnnouncementFormatter
import com.rafiqalmahatta.app.domain.model.AlertStage
import com.rafiqalmahatta.app.domain.model.AppLanguage
import com.rafiqalmahatta.app.domain.model.FiredAlertEvent
import com.rafiqalmahatta.app.domain.model.TrackingMode
import com.rafiqalmahatta.app.domain.model.TrafficCondition
import com.rafiqalmahatta.app.domain.model.TripState
import com.rafiqalmahatta.app.ui.accessibility.AccessibleDropdownSelector
import com.rafiqalmahatta.app.ui.accessibility.AccessiblePrimaryButton
import com.rafiqalmahatta.app.ui.accessibility.AccessibleSectionHeader
import com.rafiqalmahatta.app.ui.accessibility.localized
import com.rafiqalmahatta.app.ui.accessibility.shareLocationViaIntent
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActiveTripScreen(
    isArabic: Boolean,
    tripState: TripState,
    isReadingAloud: Boolean,
    keepScreenOn: Boolean = false,
    onReadStatusAloud: () -> Unit,
    onSilenceCurrentAlert: () -> Unit,
    onUpdatePeriodicAnnouncement: (enabled: Boolean, intervalMinutes: Int?) -> Unit,
    onSendSmsNow: () -> Unit = {},
    onOpenSmsComposerFallback: () -> Unit = {},
    onToggleAutoSms: (Boolean) -> Unit = {},
    onUpdateSmsContact: (name: String, phone: String, enableAutoSms: Boolean) -> Unit = { _, _, _ -> },
    onSimulateTrafficDelay: () -> Unit = {},
    onSnooze: () -> Unit,
    onStopTrip: () -> Unit,
    onToggleOfflineSimulation: () -> Unit,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val shouldKeepAwake = keepScreenOn && tripState is TripState.Active
    DisposableEffect(view, shouldKeepAwake) {
        view.keepScreenOn = shouldKeepAwake
        onDispose {
            view.keepScreenOn = false
        }
    }

    var showSmsContactDialog by remember { mutableStateOf(false) }
    var pendingSmsAction by remember { mutableStateOf<String?>(null) }
    var pendingContactName by remember { mutableStateOf("") }
    var pendingContactPhone by remember { mutableStateOf("") }

    var askedPhoneStateOnce by remember { mutableStateOf(false) }

    val smsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        askedPhoneStateOnce = true
        val smsGranted = results[Manifest.permission.SEND_SMS] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED
        val action = pendingSmsAction
        pendingSmsAction = null
        if (smsGranted) {
            when (action) {
                "toggle_on" -> onToggleAutoSms(true)
                "send_now" -> onSendSmsNow()
                "save_and_enable" -> {
                    onUpdateSmsContact(pendingContactName, pendingContactPhone, true)
                    showSmsContactDialog = false
                }
            }
        } else {
            scope.launch {
                snackbarHostState.showSnackbar(
                    localized(
                        isArabic,
                        "يرجى منح إذن إرسال الرسائل النصية (SMS) لتفعيل هذه الميزة.",
                        "Please grant SEND_SMS permission to send trip SMS updates."
                    )
                )
            }
        }
    }

    val hasSmsPermission: () -> Boolean = {
        val smsOk = ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED
        val phoneOk = askedPhoneStateOnce ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        smsOk && phoneOk
    }
    val smsPermissionsArray = arrayOf(Manifest.permission.SEND_SMS, Manifest.permission.READ_PHONE_STATE)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = localized(isArabic, "الرحلة النشطة", "Active Trip"),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() }
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier
                            .size(56.dp)
                            .semantics {
                                contentDescription = localized(isArabic, "رجوع", "Back")
                            }
                    ) {
                        Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        when (tripState) {
            TripState.Idle -> {
                Column(
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp)
                ) {
                    Text(
                        text = localized(isArabic, "لا توجد رحلة نشطة حالياً.", "No active trip right now."),
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    AccessiblePrimaryButton(
                        text = localized(isArabic, "العودة لاختيار وجهة", "Back to Destinations"),
                        onClick = onNavigateBack
                    )
                }
            }

            is TripState.Active -> {
                val snapshot = tripState.snapshot
                val lang = if (isArabic) AppLanguage.ARABIC else AppLanguage.ENGLISH
                val isOnline = snapshot.trackingMode == TrackingMode.ONLINE_ETA

                val etaDisplay = snapshot.estimatedMinutesRemaining?.let { mins ->
                    localized(
                        isArabic,
                        AnnouncementFormatter.formatMinutesArabic(mins),
                        "$mins min"
                    )
                } ?: localized(isArabic, "وضع المسافة", "Distance Mode")

                val distanceDisplay = snapshot.remainingDistanceMeters?.let { meters ->
                    AnnouncementFormatter.formatDistance(meters, lang)
                } ?: localized(isArabic, "جارٍ التحديد...", "Locating...")

                val currentPlaceDisplay = snapshot.currentPlaceName
                    ?: localized(isArabic, "جارٍ التعرف على موقعك الحالي...", "Resolving current place...")

                val modeBadgeText = if (isOnline) {
                    localized(isArabic, "تتبع مباشر (Online ETA)", "Online ETA Mode")
                } else {
                    localized(isArabic, "وضع المسافة بدون إنترنت", "Offline Distance Mode")
                }

                val repeatSummary = if (snapshot.config.alertRepeatCount == 0) {
                    localized(isArabic, "تكرار مستمر", "Continuous")
                } else {
                    localized(isArabic, "تكرار ${snapshot.config.alertRepeatCount}x", "Repeat ${snapshot.config.alertRepeatCount}x")
                }

                val hasContact = snapshot.config.smsContactPhone.isNotBlank()
                val recipientLabel = snapshot.config.smsContactName.ifBlank { snapshot.config.smsContactPhone }

                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    // 1. Urgent Active Alert Silence Banner (only when ringing)
                    if (snapshot.isAlertAudioPlaying) {
                        AccessiblePrimaryButton(
                            text = localized(isArabic, "إسكات التنبيه الصوتي الآن (استيقظت)", "Silence Alert Now (I'm Awake)"),
                            icon = Icons.Default.NotificationsOff,
                            containerColor = MaterialTheme.colorScheme.tertiary,
                            contentColor = MaterialTheme.colorScheme.onTertiary,
                            onClick = onSilenceCurrentAlert,
                            modifier = Modifier.defaultMinSize(minHeight = 68.dp)
                        )
                    }

                    // 2. Traffic / Road Incident Alert Banner (only when delayed)
                    if (snapshot.trafficStatus != TrafficCondition.NORMAL) {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.error),
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics(mergeDescendants = true) {}
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(14.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Traffic,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(28.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = localized(isArabic, "تنبيه تأخير على الطريق", "Road Traffic / Delay Alert"),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    Text(
                                        text = snapshot.trafficStatusNote ?: localized(
                                            isArabic,
                                            "يوجد بطء أو زحام على الطريق الآن.",
                                            "Heavy traffic or delay detected ahead."
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }
                    }

                    // 3. Hero Live Trip Status Card
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics(mergeDescendants = true) {}
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(18.dp)
                        ) {
                            Text(
                                text = snapshot.config.destination.name,
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.MyLocation,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = localized(isArabic, "الآن: $currentPlaceDisplay", "Now: $currentPlaceDisplay"),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isOnline) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.primaryContainer
                                }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isOnline) Icons.Default.Wifi else Icons.Default.SignalWifiOff,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = if (isOnline) {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        }
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = modeBadgeText,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (isOnline) {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        }
                                    )
                                }
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            text = localized(isArabic, "الوقت المتبقي", "ETA"),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = etaDisplay,
                                            style = MaterialTheme.typography.titleLarge,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            text = localized(isArabic, "المسافة", "Distance"),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = distanceDisplay,
                                            style = MaterialTheme.typography.titleLarge,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                    }
                                }
                            }

                            val initialDist = snapshot.initialDistanceMeters
                            val remainingDist = snapshot.remainingDistanceMeters
                            if (initialDist != null && remainingDist != null && initialDist > 50.0) {
                                val progress = ((initialDist - remainingDist) / initialDist).toFloat().coerceIn(0f, 1f)
                                val pct = (progress * 100).toInt()
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = localized(isArabic, "التقدم نحو المحطة: $pct%", "Trip Progress: $pct%"),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    LinearProgressIndicator(
                                        progress = { progress },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }

                            val pollSec = snapshot.pollingIntervalMs / 1000L
                            Text(
                                text = localized(
                                    isArabic,
                                    "التنبيه قبل ${snapshot.config.leadTimeMinutes} د • $repeatSummary • بدون نت: ${snapshot.config.offlineRadiusMeters} م • كل $pollSec ث",
                                    "Alert: ${snapshot.config.leadTimeMinutes}m • $repeatSummary • Offline: ${snapshot.config.offlineRadiusMeters}m • ${pollSec}s"
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            if (snapshot.snoozedUntilMillis != null) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        text = localized(
                                            isArabic,
                                            "الغفوة مفعّلة (+2 دقيقة) — سيصدر تذكير تلقائي بعد انتهاء الغفوة.",
                                            "Snoozed (+2 min) — Reminder will play when snooze ends."
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 4. Primary Trip Controls — Balanced 2-Column Row (Snooze | Stop Trip)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = onSnooze,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 62.dp)
                        ) {
                            Icon(imageVector = Icons.Default.Snooze, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = localized(isArabic, "غفوة (+2 د)", "Snooze +2m"),
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Button(
                            onClick = onStopTrip,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 62.dp)
                        ) {
                            Icon(imageVector = Icons.Default.StopCircle, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = localized(isArabic, "إيقاف الرحلة", "Stop Trip"),
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // 5. Voice Status & Live Share — Balanced 2-Column Row
                    val livePoint = snapshot.currentLocation
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = onReadStatusAloud,
                            enabled = !isReadingAloud,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 56.dp)
                        ) {
                            Icon(imageVector = Icons.Default.RecordVoiceOver, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isReadingAloud) {
                                    localized(isArabic, "جارٍ النطق...", "Speaking...")
                                } else {
                                    localized(isArabic, "اقرأ حالتي", "Speak Status")
                                },
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                if (livePoint != null) {
                                    shareLocationViaIntent(
                                        context = context,
                                        placeName = snapshot.currentPlaceName ?: snapshot.config.destination.name,
                                        latitude = livePoint.latitude,
                                        longitude = livePoint.longitude,
                                        isArabic = isArabic
                                    )
                                }
                            },
                            enabled = livePoint != null,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 56.dp)
                        ) {
                            Icon(imageVector = Icons.Default.Share, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = localized(isArabic, "مشاركة موقعي", "Share Pin"),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // 6. Always-Accessible Live Auto-SMS Card (Add/Pick Contact + Enable + Send Now right inside Active Trip!)
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        border = BorderStroke(
                            1.dp,
                            if (snapshot.autoSmsEnabled && hasContact) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(14.dp)
                        ) {
                            Surface(
                                onClick = {
                                    if (!hasContact) {
                                        showSmsContactDialog = true
                                    } else if (!snapshot.autoSmsEnabled) {
                                        if (hasSmsPermission()) {
                                            onToggleAutoSms(true)
                                        } else {
                                            pendingSmsAction = "toggle_on"
                                            smsPermissionLauncher.launch(smsPermissionsArray)
                                        }
                                    } else {
                                        onToggleAutoSms(false)
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics(mergeDescendants = true) {
                                        stateDescription = if (snapshot.autoSmsEnabled && hasContact) {
                                            localized(isArabic, "مفعّل", "On")
                                        } else {
                                            localized(isArabic, "متوقف", "Off")
                                        }
                                    }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Sms,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = localized(isArabic, "رسائل SMS التلقائية للرحلة", "Auto-SMS Trip Sharing"),
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Text(
                                            text = if (hasContact) {
                                                snapshot.lastSmsStatusNote ?: localized(
                                                    isArabic,
                                                    "إلى: $recipientLabel • المرسل: ${snapshot.smsSentCount}",
                                                    "To: $recipientLabel • Sent: ${snapshot.smsSentCount}"
                                                )
                                            } else {
                                                localized(
                                                    isArabic,
                                                    "أضف جهة اتصال لتفعيل إرسال الموقع وموعد الوصول تلقائياً",
                                                    "Add a contact to send location & ETA automatically"
                                                )
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = snapshot.autoSmsEnabled && hasContact,
                                        onCheckedChange = null
                                    )
                                }
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedButton(
                                    onClick = { showSmsContactDialog = true },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 50.dp)
                                ) {
                                    Icon(imageVector = Icons.Default.PersonAdd, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (hasContact) {
                                            localized(isArabic, "تغيير الرقم", "Change Contact")
                                        } else {
                                            localized(isArabic, "إضافة جهة اتصال", "Add Contact")
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Button(
                                    onClick = {
                                        if (!hasContact) {
                                            showSmsContactDialog = true
                                        } else if (hasSmsPermission()) {
                                            onSendSmsNow()
                                        } else {
                                            pendingSmsAction = "send_now"
                                            smsPermissionLauncher.launch(smsPermissionsArray)
                                        }
                                    },
                                    enabled = hasContact,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 50.dp)
                                ) {
                                    Icon(imageVector = Icons.Default.Sms, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = localized(isArabic, "إرسال SMS الآن", "Send SMS Now"),
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            if (snapshot.lastSmsBlockedByOem && hasContact) {
                                OutlinedButton(
                                    onClick = onOpenSmsComposerFallback,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 50.dp)
                                ) {
                                    Icon(imageVector = Icons.Default.Sms, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = localized(
                                            isArabic,
                                            "فتح في تطبيق الرسائل لإرسالها فوراً",
                                            "Open in Messages App to Send"
                                        ),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                        }
                    }

                    // 7. Live Periodic Current-Place Speech Toggle & Interval Dropdown
                    Card(
                        onClick = {
                            onUpdatePeriodicAnnouncement(
                                !snapshot.periodicAnnouncementEnabled,
                                snapshot.periodicAnnouncementIntervalMinutes
                            )
                        },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics(mergeDescendants = true) {
                                stateDescription = if (snapshot.periodicAnnouncementEnabled) {
                                    localized(isArabic, "مفعّل", "On")
                                } else {
                                    localized(isArabic, "متوقف", "Off")
                                }
                            }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = localized(isArabic, "نطق المكان الحالي تلقائياً", "Auto-Speak Current Place"),
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = if (snapshot.periodicAnnouncementEnabled) {
                                        localized(
                                            isArabic,
                                            "كل ${AnnouncementFormatter.formatMinutesArabic(snapshot.periodicAnnouncementIntervalMinutes)}",
                                            "Every ${snapshot.periodicAnnouncementIntervalMinutes} min"
                                        )
                                    } else {
                                        localized(isArabic, "متوقف حالياً", "Currently off")
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = snapshot.periodicAnnouncementEnabled,
                                onCheckedChange = null
                            )
                        }
                    }

                    if (snapshot.periodicAnnouncementEnabled) {
                        val periodicOptions = listOf(1, 2, 3, 5, 10, 15, 20, 30).map { min ->
                            min to localized(
                                isArabic,
                                "كل ${AnnouncementFormatter.formatMinutesArabic(min)}",
                                "Every $min min"
                            )
                        }
                        AccessibleDropdownSelector(
                            label = localized(isArabic, "فترة نطق المكان", "Announcement Interval"),
                            selectedLabel = localized(
                                isArabic,
                                "كل ${AnnouncementFormatter.formatMinutesArabic(snapshot.periodicAnnouncementIntervalMinutes)}",
                                "Every ${snapshot.periodicAnnouncementIntervalMinutes} min"
                            ),
                            options = periodicOptions,
                            isSelected = { it == snapshot.periodicAnnouncementIntervalMinutes },
                            onSelect = { interval, _ -> onUpdatePeriodicAnnouncement(true, interval) }
                        )
                    }

                    // 8. Demo Simulation Tools — Clean 2-Column Row (only in Demo Mode)
                    if (snapshot.config.isSimulatedDemo) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedButton(
                                onClick = onToggleOfflineSimulation,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 52.dp)
                            ) {
                                Icon(imageVector = Icons.Default.SignalWifiOff, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (snapshot.forceOfflineSimulation) {
                                        localized(isArabic, "إنهاء النفق", "Exit Tunnel")
                                    } else {
                                        localized(isArabic, "محاكاة نفق", "Tunnel Demo")
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            OutlinedButton(
                                onClick = onSimulateTrafficDelay,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 52.dp)
                            ) {
                                Icon(imageVector = Icons.Default.Traffic, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = localized(isArabic, "محاكاة زحام", "Traffic Demo"),
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // 9. Triggered Alerts Log
                    if (snapshot.firedAlerts.isNotEmpty()) {
                        AccessibleSectionHeader(
                            title = localized(isArabic, "التنبيهات التي صدرت", "Triggered Alerts")
                        )
                        snapshot.firedAlerts.asReversed().forEach { alert ->
                            FiredAlertRow(isArabic = isArabic, event = alert)
                        }
                    }

                    Spacer(modifier = Modifier.height(20.dp))
                }

                if (showSmsContactDialog) {
                    LiveSmsContactDialog(
                        isArabic = isArabic,
                        initialName = snapshot.config.smsContactName,
                        initialPhone = snapshot.config.smsContactPhone,
                        onDismiss = { showSmsContactDialog = false },
                        onSaveAndEnable = { name, phone ->
                            if (phone.isBlank()) {
                                onUpdateSmsContact("", "", false)
                                showSmsContactDialog = false
                            } else if (hasSmsPermission()) {
                                onUpdateSmsContact(name, phone, true)
                                showSmsContactDialog = false
                            } else {
                                pendingContactName = name
                                pendingContactPhone = phone
                                pendingSmsAction = "save_and_enable"
                                smsPermissionLauncher.launch(smsPermissionsArray)
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveSmsContactDialog(
    isArabic: Boolean,
    initialName: String,
    initialPhone: String,
    onDismiss: () -> Unit,
    onSaveAndEnable: (name: String, phone: String) -> Unit
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(initialName) }
    var phone by remember { mutableStateOf(initialPhone) }

    val contactPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.data ?: return@rememberLauncherForActivityResult
            val picked = resolveLiveContactFromUri(context, uri)
            if (picked != null) {
                name = picked.first
                phone = picked.second
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = localized(isArabic, "جهة اتصال رسائل SMS", "SMS Contact for This Trip"),
                style = MaterialTheme.typography.headlineSmall
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = {
                        val pickIntent = Intent(
                            Intent.ACTION_PICK,
                            ContactsContract.CommonDataKinds.Phone.CONTENT_URI
                        )
                        runCatching { contactPickerLauncher.launch(pickIntent) }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 50.dp)
                ) {
                    Icon(imageVector = Icons.Default.Contacts, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(localized(isArabic, "اختيار من جهات الاتصال", "Pick from Contacts"))
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(localized(isArabic, "الاسم (اختياري)", "Name (Optional)")) },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    label = { Text(localized(isArabic, "رقم الهاتف", "Phone Number")) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSaveAndEnable(name.trim(), phone.trim()) }) {
                Text(localized(isArabic, "حفظ وتفعيل SMS", "Save & Enable SMS"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(localized(isArabic, "إلغاء", "Cancel"))
            }
        }
    )
}

private fun resolveLiveContactFromUri(context: Context, uri: Uri): Pair<String, String>? {
    return runCatching {
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                val number = if (numIdx >= 0) cursor.getString(numIdx).orEmpty() else ""
                if (number.isNotBlank()) name to number else null
            } else null
        }
    }.getOrNull()
}

@Composable
private fun FiredAlertRow(
    isArabic: Boolean,
    event: FiredAlertEvent
) {
    val stageTitle = when (event.stage) {
        AlertStage.PRE_ALERT -> localized(isArabic, "تنبيه مسبق", "Pre-Alert")
        AlertStage.EXTRA_ALERT -> localized(isArabic, "تنبيه إيقاظ إضافي", "Extra Wake-Up Alert")
        AlertStage.PRIMARY_ALERT -> localized(isArabic, "التنبيه الرئيسي", "Primary Alert")
        AlertStage.FINAL_ALERT -> localized(isArabic, "التنبيه الأخير", "Final Alert")
        AlertStage.ARRIVAL -> localized(isArabic, "تم الوصول", "Arrived")
        AlertStage.SNOOZE_REMINDER -> localized(isArabic, "تذكير الغفوة", "Snooze Reminder")
    }
    val announcement = AnnouncementFormatter.formatAlertAnnouncement(
        event,
        if (isArabic) AppLanguage.ARABIC else AppLanguage.ENGLISH
    )

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(14.dp)
        ) {
            Icon(
                imageVector = Icons.Default.NotificationsActive,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(text = stageTitle, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = announcement,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
