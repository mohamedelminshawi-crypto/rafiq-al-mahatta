package com.rafiqalmahatta.app.ui.active

import android.Manifest
import android.content.pm.PackageManager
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SignalWifiOff
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Traffic
import androidx.compose.material.icons.filled.Train
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.rafiqalmahatta.app.domain.engine.AnnouncementFormatter
import com.rafiqalmahatta.app.domain.model.AlertStage
import com.rafiqalmahatta.app.domain.model.AppLanguage
import com.rafiqalmahatta.app.domain.model.FiredAlertEvent
import com.rafiqalmahatta.app.domain.model.TrackingMode
import com.rafiqalmahatta.app.domain.model.TrafficCondition
import com.rafiqalmahatta.app.domain.model.TripContact
import com.rafiqalmahatta.app.domain.model.TripLifecycleStatus
import com.rafiqalmahatta.app.domain.model.TripState
import com.rafiqalmahatta.app.sms.AutoSmsFormatter
import com.rafiqalmahatta.app.ui.accessibility.AccessibleDropdownSelector
import com.rafiqalmahatta.app.ui.accessibility.AccessiblePrimaryButton
import com.rafiqalmahatta.app.ui.accessibility.AccessibleSectionHeader
import com.rafiqalmahatta.app.ui.accessibility.localized
import com.rafiqalmahatta.app.ui.accessibility.shareLocationViaIntent
import com.rafiqalmahatta.app.ui.contacts.ContactsManagerDialog
import kotlinx.coroutines.launch

/**
 * Redesigned Professional & Accessible Trip Tracking Screen (v3.0.0):
 * - Displays all 9 real-time trip metrics clearly with screen-reader semantics (never color-only).
 * - Logical state-aware controls: Start / Pause / Resume / End Trip / Manage Contacts / Alert Settings.
 * - Multi-contact MSA SMS live control + pending retry status, voice announcements, Snooze, and demo tools.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActiveTripScreen(
    isArabic: Boolean,
    tripState: TripState,
    tripContacts: List<TripContact> = emptyList(),
    isReadingAloud: Boolean,
    keepScreenOn: Boolean = false,
    onPauseTrip: () -> Unit = {},
    onResumeTrip: () -> Unit = {},
    onAddOrUpdateContact: (id: Long, name: String, phone: String, enabled: Boolean) -> Unit = { _, _, _, _ -> },
    onToggleContactEnabled: (TripContact, Boolean) -> Unit = { _, _ -> },
    onDeleteContact: (TripContact) -> Unit = {},
    onOpenAlertSettings: () -> Unit = {},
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

    var showContactsManager by remember { mutableStateOf(false) }
    var pendingSmsAction by remember { mutableStateOf<String?>(null) }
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
    val enabledContacts = remember(tripContacts) { tripContacts.filter { it.isEnabled && it.phoneNumber.isNotBlank() } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = localized(isArabic, "شاشة متابعة الرحلة", "Trip Tracking"),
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
                                contentDescription = localized(isArabic, "العودة إلى الشاشة الرئيسية", "Back to Home")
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
                    verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Train,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(56.dp)
                    )
                    Text(
                        text = localized(isArabic, "لا توجد رحلة نشطة حاليًا", "No Active Trip Right Now"),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = localized(
                            isArabic,
                            "اختر محطة الوجهة من الشاشة الرئيسية لبدء رحلة جديدة، أو أدر جهات الاتصال وإعدادات التنبيهات مسبقًا.",
                            "Choose a destination from Home to start a new trip, or manage contacts and alert settings."
                        ),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    AccessiblePrimaryButton(
                        text = localized(isArabic, "بدء رحلة جديدة (اختيار الوجهة)", "Start New Trip (Choose Destination)"),
                        icon = Icons.Default.PlayArrow,
                        onClick = onNavigateBack
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = { showContactsManager = true },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 54.dp)
                        ) {
                            Icon(imageVector = Icons.Default.Contacts, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = localized(isArabic, "جهات الاتصال", "Contacts"),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = onOpenAlertSettings,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 54.dp)
                        ) {
                            Icon(imageVector = Icons.Default.Settings, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = localized(isArabic, "إعدادات التنبيهات", "Alert Settings"),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            is TripState.Active -> {
                val snapshot = tripState.snapshot
                val lang = if (isArabic) AppLanguage.ARABIC else AppLanguage.ENGLISH
                val isOnline = snapshot.trackingMode == TrackingMode.ONLINE_ETA
                val isPaused = snapshot.lifecycleStatus == TripLifecycleStatus.PAUSED
                val isCompleted = snapshot.lifecycleStatus == TripLifecycleStatus.COMPLETED

                val statusLabel = when (snapshot.lifecycleStatus) {
                    TripLifecycleStatus.ACTIVE -> if (snapshot.trafficStatus != TrafficCondition.NORMAL) {
                        localized(isArabic, "نشطة — يوجد تأخير", "Active — Delayed")
                    } else {
                        localized(isArabic, "الرحلة نشطة الآن", "Trip Active")
                    }
                    TripLifecycleStatus.PAUSED -> localized(isArabic, "متوقفة مؤقتًا", "Paused")
                    TripLifecycleStatus.COMPLETED -> localized(isArabic, "اكتملت الرحلة بنجاح", "Trip Completed")
                    TripLifecycleStatus.IDLE -> localized(isArabic, "غير نشطة", "Idle")
                }

                val statusIcon: ImageVector = when (snapshot.lifecycleStatus) {
                    TripLifecycleStatus.ACTIVE -> Icons.Default.PlayCircle
                    TripLifecycleStatus.PAUSED -> Icons.Default.PauseCircle
                    TripLifecycleStatus.COMPLETED -> Icons.Default.CheckCircle
                    TripLifecycleStatus.IDLE -> Icons.Default.Train
                }

                val departureDisplay = snapshot.departureStationName?.takeIf { it.isNotBlank() }
                    ?: localized(isArabic, "جارٍ تحديد نقطة الانطلاق...", "Detecting departure...")

                val destinationDisplay = snapshot.config.destination.name

                val currentPlaceDisplay = snapshot.currentPlaceName?.takeIf { it.isNotBlank() }
                    ?: localized(isArabic, "جارٍ تحديد الموقع الحالي...", "Resolving current location...")

                val totalDistanceDisplay = snapshot.totalRouteDistanceMeters?.let {
                    AnnouncementFormatter.formatDistance(it, lang)
                } ?: localized(isArabic, "غير متوفرة بعد", "Not available yet")

                val traveledDistanceDisplay = if (snapshot.totalRouteDistanceMeters != null || snapshot.traveledDistanceMeters > 10.0) {
                    AnnouncementFormatter.formatDistance(snapshot.traveledDistanceMeters, lang)
                } else {
                    localized(isArabic, "0 متر", "0 m")
                }

                val remainingDistanceDisplay = snapshot.remainingDistanceMeters?.let {
                    AnnouncementFormatter.formatDistance(it, lang)
                } ?: localized(isArabic, "جارٍ الحساب...", "Calculating...")

                val progressPercent = snapshot.progressPercent
                val progressDisplay = progressPercent?.let { "$it%" }
                    ?: localized(isArabic, "غير متوفرة بعد", "Unavailable")

                val etaDisplay = snapshot.estimatedMinutesRemaining?.let { mins ->
                    val clockTime = AutoSmsFormatter.formatClockTime(
                        targetMillis = System.currentTimeMillis() + mins * 60_000L,
                        isArabic = isArabic
                    )
                    localized(
                        isArabic,
                        "الساعة $clockTime (متبقي ${AutoSmsFormatter.formatDuration(mins, true)})",
                        "$clockTime (~${AutoSmsFormatter.formatDuration(mins, false)} left)"
                    )
                } ?: localized(isArabic, "وضع المسافة بدون إنترنت", "Offline distance mode")

                val modeBadgeText = if (isOnline) {
                    localized(isArabic, "تتبع مباشر (Online ETA)", "Online ETA Mode")
                } else {
                    localized(isArabic, "وضع المسافة بدون إنترنت", "Offline Distance Mode")
                }

                val activeRecipientCount = if (tripContacts.isNotEmpty()) {
                    enabledContacts.size
                } else if (snapshot.config.smsContactPhone.isNotBlank()) {
                    1
                } else {
                    0
                }
                val hasRecipients = activeRecipientCount > 0

                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    // 1. Urgent Active Alert Silence Banner (only while ringing)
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

                    // 2. Traffic / Road Delay Banner (non-color-only: icon + clear heading + description)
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
                                        text = localized(isArabic, "تنبيه تأخير في الرحلة", "Trip Delay Alert"),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    Text(
                                        text = snapshot.trafficStatusNote ?: localized(
                                            isArabic,
                                            "تم رصد تأخير يؤثر على موعد الوصول.",
                                            "A delay affecting arrival time was detected."
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }
                    }

                    // 3. Comprehensive Trip Data Card (ALL 9 Live Metrics)
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(
                            width = 2.dp,
                            color = if (isPaused) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(16.dp)
                        ) {
                            // Status + Tracking Mode Row (Accessible text + icons, never color-only)
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = when {
                                        isCompleted -> MaterialTheme.colorScheme.secondaryContainer
                                        isPaused -> MaterialTheme.colorScheme.surfaceVariant
                                        else -> MaterialTheme.colorScheme.primaryContainer
                                    },
                                    modifier = Modifier.semantics(mergeDescendants = true) {}
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Icon(
                                            imageVector = statusIcon,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = localized(isArabic, "الحالة: $statusLabel", "Status: $statusLabel"),
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    }
                                }

                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.semantics(mergeDescendants = true) {}
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isOnline) Icons.Default.Wifi else Icons.Default.SignalWifiOff,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = if (isOnline) {
                                                localized(isArabic, "متصل", "Online")
                                            } else {
                                                localized(isArabic, "بدون نت", "Offline")
                                            },
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                }
                            }

                            // Departure, Arrival, Current Location
                            TripMetricRow(
                                icon = Icons.Default.Train,
                                label = localized(isArabic, "محطة الانطلاق", "Departure Station"),
                                value = departureDisplay
                            )
                            TripMetricRow(
                                icon = Icons.Default.Flag,
                                label = localized(isArabic, "محطة الوصول", "Arrival Station"),
                                value = destinationDisplay,
                                emphasizeValue = true
                            )
                            TripMetricRow(
                                icon = Icons.Default.MyLocation,
                                label = localized(isArabic, "الموقع الحالي", "Current Location"),
                                value = currentPlaceDisplay
                            )
                            TripMetricRow(
                                icon = Icons.Default.Schedule,
                                label = localized(isArabic, "الوقت المتوقع للوصول", "Expected Arrival"),
                                value = etaDisplay,
                                emphasizeValue = true
                            )

                            HorizontalDivider()

                            // Distances Grid: Total | Traveled | Remaining
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                DistanceMetricTile(
                                    label = localized(isArabic, "الإجمالية", "Total"),
                                    value = totalDistanceDisplay,
                                    modifier = Modifier.weight(1f)
                                )
                                DistanceMetricTile(
                                    label = localized(isArabic, "المقطوعة", "Traveled"),
                                    value = traveledDistanceDisplay,
                                    modifier = Modifier.weight(1f)
                                )
                                DistanceMetricTile(
                                    label = localized(isArabic, "المتبقية", "Remaining"),
                                    value = remainingDistanceDisplay,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            // Progress Percentage + Accessible Bar
                            Column(
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics(mergeDescendants = true) {
                                        stateDescription = localized(
                                            isArabic,
                                            "نسبة التقدم في الرحلة $progressDisplay",
                                            "Trip progress $progressDisplay"
                                        )
                                    }
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = localized(isArabic, "نسبة التقدم في الرحلة", "Trip Progress"),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = progressDisplay,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                if (progressPercent != null) {
                                    LinearProgressIndicator(
                                        progress = { (progressPercent / 100f).coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }

                            Text(
                                text = "$modeBadgeText • " + localized(
                                    isArabic,
                                    "التنبيه قبل ${snapshot.config.leadTimeMinutes} د",
                                    "Alert ${snapshot.config.leadTimeMinutes}m before"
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

                    // 4. Primary Trip Lifecycle Control Buttons (State-Aware: Pause/Resume | End Trip)
                    AccessibleSectionHeader(
                        title = localized(isArabic, "التحكم في الرحلة", "Trip Controls")
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isPaused) {
                            Button(
                                onClick = onResumeTrip,
                                enabled = !isCompleted,
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 60.dp)
                            ) {
                                Icon(imageVector = Icons.Default.PlayCircle, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = localized(isArabic, "استئناف الرحلة", "Resume Trip"),
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            Button(
                                onClick = onPauseTrip,
                                enabled = !isCompleted,
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.secondary,
                                    contentColor = MaterialTheme.colorScheme.onSecondary
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 60.dp)
                            ) {
                                Icon(imageVector = Icons.Default.PauseCircle, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = localized(isArabic, "إيقاف مؤقت", "Pause Trip"),
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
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
                                .defaultMinSize(minHeight = 60.dp)
                        ) {
                            Icon(imageVector = Icons.Default.StopCircle, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = localized(isArabic, "إنهاء الرحلة", "End Trip"),
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // 5. Contacts Management & Alert Settings Row
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = { showContactsManager = true },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 54.dp)
                        ) {
                            Icon(imageVector = Icons.Default.Contacts, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = localized(
                                    isArabic,
                                    "جهات الاتصال ($activeRecipientCount)",
                                    "Contacts ($activeRecipientCount)"
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedButton(
                            onClick = onOpenAlertSettings,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 54.dp)
                        ) {
                            Icon(imageVector = Icons.Default.Settings, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = localized(isArabic, "إعدادات التنبيهات", "Alert Settings"),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // 6. Snooze, Voice Status & Share Location Row
                    val livePoint = snapshot.currentLocation
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = onSnooze,
                            enabled = !isPaused && !isCompleted,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 52.dp)
                        ) {
                            Icon(imageVector = Icons.Default.Snooze, contentDescription = null)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = localized(isArabic, "غفوة +2د", "Snooze"),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedButton(
                            onClick = onReadStatusAloud,
                            enabled = !isReadingAloud,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 52.dp)
                        ) {
                            Icon(imageVector = Icons.Default.RecordVoiceOver, contentDescription = null)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (isReadingAloud) {
                                    localized(isArabic, "ينطق...", "Speaking")
                                } else {
                                    localized(isArabic, "اقرأ حالتي", "Speak")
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
                                .defaultMinSize(minHeight = 52.dp)
                        ) {
                            Icon(imageVector = Icons.Default.Share, contentDescription = null)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = localized(isArabic, "مشاركة", "Share"),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // 7. Live Multi-Contact Auto-SMS Card
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        border = BorderStroke(
                            1.dp,
                            if (snapshot.autoSmsEnabled && hasRecipients) MaterialTheme.colorScheme.primary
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
                                    if (!hasRecipients) {
                                        showContactsManager = true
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
                                        stateDescription = if (snapshot.autoSmsEnabled && hasRecipients) {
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
                                            text = localized(isArabic, "رسائل SMS التلقائية للرحلة", "Automatic Trip SMS"),
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Text(
                                            text = if (hasRecipients) {
                                                snapshot.lastSmsStatusNote ?: localized(
                                                    isArabic,
                                                    "جهات مفعّلة: $activeRecipientCount • المرسل: ${snapshot.smsSentCount}" +
                                                        if (snapshot.pendingRetrySmsCount > 0) " • بالانتظار: ${snapshot.pendingRetrySmsCount}" else "",
                                                    "Enabled contacts: $activeRecipientCount • Sent: ${snapshot.smsSentCount}"
                                                )
                                            } else {
                                                localized(
                                                    isArabic,
                                                    "أضف جهة اتصال واحدة أو أكثر لتفعيل الإرسال التلقائي",
                                                    "Add one or more contacts to enable automatic SMS"
                                                )
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = snapshot.autoSmsEnabled && hasRecipients,
                                        onCheckedChange = null
                                    )
                                }
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedButton(
                                    onClick = { showContactsManager = true },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 50.dp)
                                ) {
                                    Icon(imageVector = Icons.Default.Contacts, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = localized(isArabic, "إدارة جهات الاتصال", "Manage Contacts"),
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Button(
                                    onClick = {
                                        if (!hasRecipients) {
                                            showContactsManager = true
                                        } else if (hasSmsPermission()) {
                                            onSendSmsNow()
                                        } else {
                                            pendingSmsAction = "send_now"
                                            smsPermissionLauncher.launch(smsPermissionsArray)
                                        }
                                    },
                                    enabled = hasRecipients && !isPaused,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 50.dp)
                                ) {
                                    Icon(imageVector = Icons.Default.Sms, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = localized(isArabic, "إرسال تحديث الآن", "Send SMS Now"),
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            if (snapshot.lastSmsBlockedByOem && hasRecipients) {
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
                                            "فتح في تطبيق الرسائل لإرسالها فورًا",
                                            "Open in Messages App to Send"
                                        ),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                        }
                    }

                    // 8. Live Periodic Current-Place Speech Toggle & Interval Dropdown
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
                                    text = localized(isArabic, "نطق المكان الحالي دوريًا", "Periodic Place Speech"),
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
                                        localized(isArabic, "متوقف حاليًا", "Currently off")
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

                    // 9. Demo Simulation Tools (only in Demo Mode)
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
                                    text = localized(isArabic, "محاكاة تأخير", "Delay Demo"),
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // 10. Triggered Alerts Log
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
            }
        }
    }

    if (showContactsManager) {
        ContactsManagerDialog(
            isArabic = isArabic,
            contacts = tripContacts,
            onAddOrUpdateContact = onAddOrUpdateContact,
            onToggleContactEnabled = onToggleContactEnabled,
            onDeleteContact = onDeleteContact,
            onDismiss = { showContactsManager = false }
        )
    }
}

@Composable
private fun TripMetricRow(
    icon: ImageVector,
    label: String,
    value: String,
    emphasizeValue: Boolean = false
) {
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(20.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = if (emphasizeValue) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                color = if (emphasizeValue) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun DistanceMetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier.semantics(mergeDescendants = true) {}
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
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
