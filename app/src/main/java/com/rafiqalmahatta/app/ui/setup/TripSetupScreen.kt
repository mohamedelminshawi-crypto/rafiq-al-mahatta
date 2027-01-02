package com.rafiqalmahatta.app.ui.setup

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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.rafiqalmahatta.app.domain.engine.AnnouncementFormatter
import com.rafiqalmahatta.app.domain.model.AlertAudioChannel
import com.rafiqalmahatta.app.domain.model.AlertPreferences
import com.rafiqalmahatta.app.domain.model.SavedPlace
import com.rafiqalmahatta.app.domain.model.TripConfig
import com.rafiqalmahatta.app.domain.model.VibrationPatternType
import com.rafiqalmahatta.app.ui.accessibility.AccessibleChoiceTile
import com.rafiqalmahatta.app.ui.accessibility.AccessibleDropdownSelector
import com.rafiqalmahatta.app.ui.accessibility.AccessiblePrimaryButton
import com.rafiqalmahatta.app.ui.accessibility.AccessibleSectionHeader
import com.rafiqalmahatta.app.ui.accessibility.localized
import com.rafiqalmahatta.app.ui.permissions.PermissionStage
import com.rafiqalmahatta.app.ui.permissions.StagedPermissionFlowDialog
import com.rafiqalmahatta.app.ui.permissions.nextMissingPermissionStage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripSetupScreen(
    isArabic: Boolean,
    place: SavedPlace,
    defaultPreferences: AlertPreferences,
    isTripAlreadyActive: Boolean = false,
    enabledContactsCount: Int = 0,
    isTestingAudio: Boolean,
    isTestingInternalChime: Boolean,
    onTestInternalChime: (AlertAudioChannel) -> Unit,
    onTestDangerAlarm: (AlertAudioChannel) -> Unit,
    onTestFullVoiceAlert: (AlertAudioChannel, VibrationPatternType) -> Unit,
    onNavigateBack: () -> Unit,
    onStartTripConfirmed: (TripConfig) -> Unit
) {
    val context = LocalContext.current
    var showActiveTripGuardDialog by remember { mutableStateOf(false) }

    var leadTimeMinutes by remember(place) { mutableIntStateOf(place.defaultLeadTimeMinutes.coerceIn(1, 60)) }
    var preAlertEnabled by remember(defaultPreferences) { mutableStateOf(defaultPreferences.preAlertEnabled) }
    var preAlertMinutes by remember(defaultPreferences) { mutableIntStateOf(maxOf(defaultPreferences.preAlertMinutes, leadTimeMinutes + 3)) }
    var finalAlertEnabled by remember(defaultPreferences) { mutableStateOf(defaultPreferences.finalAlertEnabled) }
    var finalAlertMinutes by remember(defaultPreferences) { mutableIntStateOf(defaultPreferences.finalAlertMinutes.coerceIn(1, 5)) }
    var extraAlertMinutes by remember(defaultPreferences) { mutableStateOf(defaultPreferences.extraAlertMinutes) }
    var alertRepeatCount by remember(defaultPreferences) { mutableIntStateOf(defaultPreferences.alertRepeatCount) }
    var dangerAlarmEnabled by remember(defaultPreferences) { mutableStateOf(defaultPreferences.dangerAlarmEnabled) }
    var audioChannel by remember(defaultPreferences) { mutableStateOf(defaultPreferences.audioChannel) }
    var vibrationEnabled by remember(defaultPreferences) {
        mutableStateOf(defaultPreferences.vibrationPattern != VibrationPatternType.OFF)
    }
    var offlineRadiusMeters by remember(place) { mutableIntStateOf(place.defaultOfflineRadiusMeters) }
    var periodicEnabled by remember(defaultPreferences) { mutableStateOf(defaultPreferences.periodicAnnouncementEnabled) }
    var periodicIntervalMinutes by remember(defaultPreferences) { mutableIntStateOf(defaultPreferences.periodicAnnouncementIntervalMinutes) }
    val hasAnyRecipient = enabledContactsCount > 0 || defaultPreferences.smsContactPhone.isNotBlank()
    var autoSmsEnabled by remember(defaultPreferences, enabledContactsCount) {
        mutableStateOf(defaultPreferences.autoSmsEnabled && hasAnyRecipient)
    }
    var trafficAlertsEnabled by remember(defaultPreferences) { mutableStateOf(defaultPreferences.trafficDelayAlertsEnabled) }
    var simulatedDemo by remember { mutableStateOf(false) }

    val smsPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results[android.Manifest.permission.SEND_SMS] == true ||
            androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.SEND_SMS
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (granted) {
            autoSmsEnabled = true
        }
    }

    var pendingTripConfig by remember { mutableStateOf<TripConfig?>(null) }
    var showPermissionDialog by remember { mutableStateOf(false) }

    val updateLeadTime: (Int) -> Unit = { newLead ->
        val clampedLead = newLead.coerceIn(1, 60)
        leadTimeMinutes = clampedLead
        if (preAlertMinutes <= clampedLead) {
            preAlertMinutes = (clampedLead + 2).coerceAtMost(60)
        }
        val maxFinal = maxOf(1, clampedLead - 1)
        if (finalAlertMinutes > maxFinal) {
            finalAlertMinutes = maxFinal
        }
    }

    val effectiveVibration = if (vibrationEnabled) {
        defaultPreferences.vibrationPattern.takeUnless { it == VibrationPatternType.OFF }
            ?: VibrationPatternType.DISTINCT_DOUBLE
    } else {
        VibrationPatternType.OFF
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = localized(isArabic, "إعداد تنبيه الرحلة", "Trip Alert Setup"),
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
        }
    ) { innerPadding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            // Destination Summary Card
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) { heading() }
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = localized(isArabic, "الوجهة المختارة", "Selected Destination"),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(text = place.name, style = MaterialTheme.typography.headlineSmall)
                    if (place.address.isNotBlank()) {
                        Text(
                            text = place.address,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 1. Primary Lead Time — Dropdown + Custom Stepper Underneath
            AccessibleSectionHeader(
                title = localized(isArabic, "وقت التنبيه الرئيسي قبل الوصول", "Primary Alert Lead Time")
            )
            val leadPresetValues = listOf(2, 3, 5, 10, 15, 20, 30)
            val leadOptions = leadPresetValues.map { min ->
                min to localized(
                    isArabic,
                    "قبل ${AnnouncementFormatter.formatMinutesArabic(min)}",
                    "$min minutes before arrival"
                )
            }
            val selectedLeadLabel = localized(
                isArabic,
                "قبل ${AnnouncementFormatter.formatMinutesArabic(leadTimeMinutes)}",
                "$leadTimeMinutes minutes before arrival"
            )
            AccessibleDropdownSelector(
                label = localized(isArabic, "اختيار وقت التنبيه", "Select Lead Time"),
                selectedLabel = selectedLeadLabel,
                options = leadOptions,
                isSelected = { it == leadTimeMinutes },
                onSelect = { min, _ -> updateLeadTime(min) }
            )

            AccessibleMinutesStepper(
                isArabic = isArabic,
                label = localized(isArabic, "تخصيص الدقائق", "Custom Lead Time"),
                valueMinutes = leadTimeMinutes,
                minValue = 1,
                maxValue = 60,
                onValueChange = updateLeadTime
            )

            // 2. Wake-Up Mode: Repeat Alert Dropdown + Custom Stepper + Danger Alarm + Extra Milestones
            AccessibleSectionHeader(
                title = localized(isArabic, "وضع الإيقاظ وتعدد التنبيهات", "Wake-Up Mode & Repeats")
            )
            val repeatOptions = listOf(
                1 to localized(isArabic, "مرة واحدة (1x)", "Once (1x)"),
                2 to localized(isArabic, "مرتين (2x)", "Twice (2x)"),
                3 to localized(isArabic, "3 مرات", "3 times"),
                5 to localized(isArabic, "5 مرات", "5 times"),
                0 to localized(isArabic, "تكرار مستمر حتى أستيقظ (إسكات / غفوة)", "Continuous until Silence / Snooze")
            )
            val selectedRepeatLabel = when (alertRepeatCount) {
                0 -> localized(isArabic, "تكرار مستمر حتى أستيقظ (إسكات / غفوة)", "Continuous until Silence / Snooze")
                1 -> localized(isArabic, "مرة واحدة (1x)", "Once (1x)")
                2 -> localized(isArabic, "مرتين (2x)", "Twice (2x)")
                else -> localized(isArabic, "$alertRepeatCount مرات", "$alertRepeatCount times")
            }
            AccessibleDropdownSelector(
                label = localized(isArabic, "عدد مرات تكرار التنبيه", "Alert Repeat Count"),
                selectedLabel = selectedRepeatLabel,
                options = repeatOptions,
                isSelected = { it == alertRepeatCount },
                onSelect = { count, _ -> alertRepeatCount = count }
            )
            if (alertRepeatCount > 0) {
                AccessibleMinutesStepper(
                    isArabic = isArabic,
                    label = localized(isArabic, "تخصيص عدد مرات التكرار", "Custom Repeat Count"),
                    valueMinutes = alertRepeatCount,
                    minValue = 1,
                    maxValue = 10,
                    unitFormatter = { v ->
                        localized(isArabic, "$v مرات لكل تنبيه", "$v times per alert")
                    },
                    onValueChange = { alertRepeatCount = it }
                )
            }

            AccessibleToggleRow(
                title = localized(isArabic, "صوت الخطر عند الاقتراب النهائي (اختياري)", "Danger Siren on Final Approach (Optional)"),
                subtitle = localized(
                    isArabic,
                    "يشغّل صافرة/جرس إنذار قوي قبل الوصول مباشرة لإيقاظ النائم",
                    "Plays a loud wake-up danger alarm right before/at your station"
                ),
                checked = dangerAlarmEnabled,
                onCheckedChange = { dangerAlarmEnabled = it }
            )
            if (dangerAlarmEnabled) {
                OutlinedButton(
                    onClick = { onTestDangerAlarm(audioChannel) },
                    enabled = !isTestingInternalChime && !isTestingAudio,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                ) {
                    Text(
                        text = localized(isArabic, "اختبار صوت الخطر الآن", "Test Danger Alarm Sound"),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            Text(
                text = localized(
                    isArabic,
                    "تنبيهات صوتية إضافية لهذه الرحلة (يمكن اختيار أكثر من وقت):",
                    "Extra voice alert milestones for this trip (select multiple):"
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            // Spacious 2x3 grid so every milestone tile has a wide, comfortable TalkBack target
            listOf(listOf(20, 15, 12), listOf(8, 3, 1)).forEach { rowValues ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    rowValues.forEach { min ->
                        val selected = min in extraAlertMinutes
                        AccessibleChoiceTile(
                            label = localized(isArabic, "$min دقائق", "$min min"),
                            selectedOption = selected,
                            onSelect = {
                                extraAlertMinutes = if (selected) {
                                    extraAlertMinutes - min
                                } else {
                                    (extraAlertMinutes + min).distinct().sortedDescending()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 3. Periodic Current-Place Spoken Announcement — Dropdown + Custom Underneath
            AccessibleSectionHeader(
                title = localized(isArabic, "نطق المكان الحالي دوريًا", "Periodic Place Announcement")
            )
            AccessibleToggleRow(
                title = localized(isArabic, "نطق مكانك الحالي كل فترة زمنية", "Speak Current Location Periodically"),
                subtitle = if (periodicEnabled) {
                    localized(
                        isArabic,
                        "سيتم نطق اسم المكان الحالي كل ${AnnouncementFormatter.formatMinutesArabic(periodicIntervalMinutes)}",
                        "Speaks your current place every $periodicIntervalMinutes minutes"
                    )
                } else {
                    localized(
                        isArabic,
                        "فعّل هذا الخيار ليخبرك التطبيق بمكانك الحالي طوال الرحلة",
                        "Enable to hear where you currently are at regular intervals"
                    )
                },
                checked = periodicEnabled,
                onCheckedChange = { periodicEnabled = it }
            )
            if (periodicEnabled) {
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
                        "كل ${AnnouncementFormatter.formatMinutesArabic(periodicIntervalMinutes)}",
                        "Every $periodicIntervalMinutes min"
                    ),
                    options = periodicOptions,
                    isSelected = { it == periodicIntervalMinutes },
                    onSelect = { interval, _ -> periodicIntervalMinutes = interval }
                )
                AccessibleMinutesStepper(
                    isArabic = isArabic,
                    label = localized(isArabic, "تخصيص فترة النطق", "Custom Interval"),
                    valueMinutes = periodicIntervalMinutes,
                    minValue = 1,
                    maxValue = 30,
                    onValueChange = { periodicIntervalMinutes = it }
                )
            }

            // 4. Optional Pre-alert & Final Alert — Dropdown + Custom Stepper Underneath
            AccessibleSectionHeader(
                title = localized(isArabic, "تنبيه مسبق وتنبيه أخير", "Pre-Alert & Final Alert")
            )
            AccessibleToggleRow(
                title = localized(isArabic, "تنبيه مسبق (للاستعداد)", "Pre-Alert (Early Heads-Up)"),
                subtitle = localized(
                    isArabic,
                    "قبل الوصول بـ ${AnnouncementFormatter.formatMinutesArabic(preAlertMinutes)}",
                    "$preAlertMinutes minutes before arrival"
                ),
                checked = preAlertEnabled,
                onCheckedChange = { preAlertEnabled = it }
            )
            if (preAlertEnabled) {
                val minPre = (leadTimeMinutes + 1).coerceAtMost(60)
                val prePresets = listOf(minPre + 2, minPre + 5, 10, 15, 20, 30, 45)
                    .filter { it in minPre..60 }
                    .distinct()
                    .sorted()
                if (prePresets.isNotEmpty()) {
                    AccessibleDropdownSelector(
                        label = localized(isArabic, "اختيار وقت التنبيه المسبق", "Select Pre-Alert Time"),
                        selectedLabel = localized(
                            isArabic,
                            "قبل ${AnnouncementFormatter.formatMinutesArabic(preAlertMinutes)}",
                            "$preAlertMinutes min before arrival"
                        ),
                        options = prePresets.map { m ->
                            m to localized(isArabic, "قبل ${AnnouncementFormatter.formatMinutesArabic(m)}", "$m min before arrival")
                        },
                        isSelected = { it == preAlertMinutes },
                        onSelect = { m, _ -> preAlertMinutes = m }
                    )
                }
                AccessibleMinutesStepper(
                    isArabic = isArabic,
                    label = localized(isArabic, "تخصيص وقت التنبيه المسبق", "Custom Pre-Alert Minutes"),
                    valueMinutes = preAlertMinutes.coerceIn(minPre, 60),
                    minValue = minPre,
                    maxValue = 60,
                    onValueChange = { preAlertMinutes = it }
                )
            }

            AccessibleToggleRow(
                title = localized(isArabic, "تنبيه أخير قبل النزول", "Final Alert Before Arrival"),
                subtitle = localized(
                    isArabic,
                    "قبل الوصول بـ ${AnnouncementFormatter.formatMinutesArabic(finalAlertMinutes)}",
                    "$finalAlertMinutes minutes before arrival"
                ),
                checked = finalAlertEnabled,
                onCheckedChange = { finalAlertEnabled = it }
            )
            if (finalAlertEnabled) {
                val maxFinal = maxOf(1, leadTimeMinutes - 1)
                val finalPresets = (1..minOf(maxFinal, 5)).toList()
                AccessibleDropdownSelector(
                    label = localized(isArabic, "اختيار وقت التنبيه الأخير", "Select Final Alert Time"),
                    selectedLabel = localized(
                        isArabic,
                        "قبل ${AnnouncementFormatter.formatMinutesArabic(finalAlertMinutes)}",
                        "$finalAlertMinutes min before arrival"
                    ),
                    options = finalPresets.map { m ->
                        m to localized(isArabic, "قبل ${AnnouncementFormatter.formatMinutesArabic(m)}", "$m min before arrival")
                    },
                    isSelected = { it == finalAlertMinutes },
                    onSelect = { m, _ -> finalAlertMinutes = m }
                )
                AccessibleMinutesStepper(
                    isArabic = isArabic,
                    label = localized(isArabic, "تخصيص وقت التنبيه الأخير", "Custom Final Alert Minutes"),
                    valueMinutes = finalAlertMinutes.coerceIn(1, maxFinal),
                    minValue = 1,
                    maxValue = maxFinal,
                    onValueChange = { finalAlertMinutes = it }
                )
            }

            // 5. Audio Channel Selector + Quick Sound Tests
            AccessibleSectionHeader(
                title = localized(isArabic, "قناة الصوت واختبار التنبيه", "Internal Alert Channel & Sound Test")
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                AccessibleChoiceTile(
                    label = localized(isArabic, "قناة المنبه", "Alarm"),
                    subtitle = localized(isArabic, "(أعلى أولوية)", "(High Priority)"),
                    selectedOption = audioChannel == AlertAudioChannel.ALARM,
                    onSelect = { audioChannel = AlertAudioChannel.ALARM },
                    modifier = Modifier.weight(1f)
                )
                AccessibleChoiceTile(
                    label = localized(isArabic, "خفض الوسائط", "Media Duck"),
                    selectedOption = audioChannel == AlertAudioChannel.MEDIA_DUCKING,
                    onSelect = { audioChannel = AlertAudioChannel.MEDIA_DUCKING },
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = { onTestInternalChime(audioChannel) },
                    enabled = !isTestingInternalChime && !isTestingAudio,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 56.dp)
                ) {
                    Icon(imageVector = Icons.Default.MusicNote, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = localized(isArabic, "اختبار الصوت الداخلي", "Test Chime"),
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                OutlinedButton(
                    onClick = { onTestFullVoiceAlert(audioChannel, effectiveVibration) },
                    enabled = !isTestingAudio && !isTestingInternalChime,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 56.dp)
                ) {
                    Icon(imageVector = Icons.Default.RecordVoiceOver, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = localized(isArabic, "اختبار النطق", "Test Voice"),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            // 6. Vibration & Offline Radius Dropdown
            AccessibleToggleRow(
                title = localized(isArabic, "الاهتزاز المميز للتنبيه", "Distinct Haptic Vibration"),
                subtitle = localized(
                    isArabic,
                    "يتكرر الاهتزاز مع كل تكرار للتنبيه الصوتي",
                    "Repeats strong tactile pulses with every wake-up cycle"
                ),
                checked = vibrationEnabled,
                onCheckedChange = { vibrationEnabled = it }
            )

            AccessibleSectionHeader(
                title = localized(isArabic, "نطاق التنبيه الاحتياطي بدون إنترنت", "Offline Radius Fallback")
            )
            val radiusOptions = listOf(
                300 to localized(isArabic, "300 متر", "300 m"),
                500 to localized(isArabic, "500 متر", "500 m"),
                800 to localized(isArabic, "800 متر", "800 m"),
                1000 to localized(isArabic, "1 كيلومتر", "1 km"),
                1500 to localized(isArabic, "1.5 كيلومتر", "1.5 km"),
                2000 to localized(isArabic, "2 كيلومتر", "2 km"),
                3000 to localized(isArabic, "3 كيلومتر", "3 km"),
                5000 to localized(isArabic, "5 كيلومتر (للقطارات والطرق السريعة)", "5 km (Trains & Highways)")
            )
            val selectedRadiusLabel = radiusOptions.firstOrNull { it.first == offlineRadiusMeters }?.second
                ?: if (offlineRadiusMeters >= 1000) {
                    localized(isArabic, "${offlineRadiusMeters / 1000.0} كيلومتر", "${offlineRadiusMeters / 1000.0} km")
                } else {
                    localized(isArabic, "$offlineRadiusMeters متر", "$offlineRadiusMeters m")
                }
            AccessibleDropdownSelector(
                label = localized(isArabic, "مسافة التنبيه الاحتياطية", "Offline Fallback Radius"),
                selectedLabel = selectedRadiusLabel,
                options = radiusOptions,
                isSelected = { it == offlineRadiusMeters },
                onSelect = { radius, _ -> offlineRadiusMeters = radius }
            )

            // 7. Traffic Delay Alerts & Auto-SMS Sharing for this Trip
            AccessibleSectionHeader(
                title = localized(isArabic, "الزحام ومشاركة الرحلة بـ SMS", "Traffic Alerts & Auto-SMS Sharing")
            )
            AccessibleToggleRow(
                isArabic = isArabic,
                title = localized(isArabic, "تنبيه التأخير والزحام وحوادث الطريق", "Traffic & Road Delay Alerts"),
                subtitle = localized(
                    isArabic,
                    "ينبهك صوتياً عند التوقف المطوّل أو الزحام الشديد أو زيادة وقت الوصول",
                    "Speaks an alert when congestion, prolonged standstill, or major ETA delay is detected"
                ),
                checked = trafficAlertsEnabled,
                onCheckedChange = { trafficAlertsEnabled = it }
            )

            val hasSmsNumber = enabledContactsCount > 0 || defaultPreferences.smsContactPhone.isNotBlank()
            val smsRecipientLabel = if (enabledContactsCount > 1) {
                localized(isArabic, "$enabledContactsCount جهات اتصال مفعّلة", "$enabledContactsCount enabled contacts")
            } else {
                defaultPreferences.smsContactName.ifBlank {
                    defaultPreferences.smsContactPhone.ifBlank {
                        localized(isArabic, "جهة اتصال واحدة مفعّلة", "1 enabled contact")
                    }
                }
            }
            AccessibleToggleRow(
                isArabic = isArabic,
                title = localized(isArabic, "إرسال رسائل SMS تلقائية بالموقع والوصول", "Auto-Send Location & ETA SMS"),
                subtitle = if (hasSmsNumber) {
                    localized(
                        isArabic,
                        "إلى $smsRecipientLabel • عند بدء الرحلة وربع ونصف المسافة والتأخير والوصول",
                        "To $smsRecipientLabel • On start, 25%, 50%, delay & arrival"
                    )
                } else {
                    localized(
                        isArabic,
                        "يمكنك إضافة جهات الاتصال من إعدادات التنبيهات أو مباشرة من شاشة الرحلة",
                        "Add contacts in Alert Settings or right inside the Trip screen"
                    )
                },
                checked = autoSmsEnabled && hasSmsNumber,
                onCheckedChange = { wantEnabled ->
                    if (!hasSmsNumber) return@AccessibleToggleRow
                    if (wantEnabled) {
                        val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                            context,
                            android.Manifest.permission.SEND_SMS
                        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                        if (granted) {
                            autoSmsEnabled = true
                        } else {
                            smsPermissionLauncher.launch(arrayOf(android.Manifest.permission.SEND_SMS, android.Manifest.permission.READ_PHONE_STATE))
                        }
                    } else {
                        autoSmsEnabled = false
                    }
                }
            )

            // 8. Simulated Demo Toggle
            AccessibleToggleRow(
                isArabic = isArabic,
                title = localized(isArabic, "وضع المحاكاة التجريبي (للاختبار)", "Simulated Demo Trip (Indoor Testing)"),
                subtitle = localized(
                    isArabic,
                    "يحاكي المسار والاقتراب من المحطة حتى الوصول لتجربة التنبيهات والنطق والزحام وانقطاع الإنترنت",
                    "Simulates the route until arrival to test alerts, periodic speech, traffic delays, and offline fallback"
                ),
                checked = simulatedDemo,
                onCheckedChange = { simulatedDemo = it }
            )

            Spacer(modifier = Modifier.height(6.dp))

            val buildTripConfig: (Boolean) -> TripConfig = { isDemo ->
                TripConfig(
                    destination = place,
                    leadTimeMinutes = leadTimeMinutes,
                    preAlertMinutes = if (preAlertEnabled && preAlertMinutes > leadTimeMinutes) preAlertMinutes else null,
                    finalAlertMinutes = if (finalAlertEnabled && finalAlertMinutes < leadTimeMinutes) finalAlertMinutes else null,
                    extraAlertMinutes = extraAlertMinutes,
                    alertRepeatCount = alertRepeatCount,
                    dangerAlarmEnabled = dangerAlarmEnabled,
                    dangerAlarmSound = defaultPreferences.dangerAlarmSound,
                    offlineRadiusMeters = offlineRadiusMeters,
                    audioChannel = audioChannel,
                    alertSound = defaultPreferences.alertSound,
                    customSoundUri = defaultPreferences.customSoundUri,
                    vibrationPattern = effectiveVibration,
                    periodicAnnouncementEnabled = periodicEnabled,
                    periodicAnnouncementIntervalMinutes = periodicIntervalMinutes,
                    autoSmsEnabled = autoSmsEnabled && hasSmsNumber,
                    smsContactName = defaultPreferences.smsContactName,
                    smsContactPhone = defaultPreferences.smsContactPhone,
                    smsIntervalMinutes = defaultPreferences.smsIntervalMinutes,
                    smsDistanceStepMeters = defaultPreferences.smsDistanceStepMeters,
                    smsEtaChangeThresholdMinutes = defaultPreferences.smsEtaChangeThresholdMinutes,
                    smsOnStatusChange = defaultPreferences.smsOnStatusChange,
                    smsSendOnTripStart = defaultPreferences.smsSendOnTripStart,
                    smsSendOnQuarterDistance = defaultPreferences.smsSendOnQuarterDistance,
                    smsSendOnHalfDistance = defaultPreferences.smsSendOnHalfDistance,
                    smsSendOnDelay = defaultPreferences.smsSendOnDelay,
                    smsSendOnArrival = defaultPreferences.smsSendOnArrival,
                    tripStartSoundEnabled = defaultPreferences.tripStartSoundEnabled,
                    stageVoiceAnnouncementsEnabled = defaultPreferences.stageVoiceAnnouncementsEnabled,
                    effectsVolumePercent = defaultPreferences.effectsVolumePercent,
                    autoCloseOnArrival = defaultPreferences.autoStopAfterArrival,
                    trafficDelayAlertsEnabled = trafficAlertsEnabled,
                    trafficDelayThresholdMinutes = defaultPreferences.trafficDelayThresholdMinutes,
                    isSimulatedDemo = isDemo
                )
            }

            // Prominent Start Trip Button
            AccessiblePrimaryButton(
                text = if (simulatedDemo) {
                    localized(isArabic, "ابدأ محاكاة المسار الآن", "Start Simulated Route Now")
                } else {
                    localized(isArabic, "بدء الرحلة", "Start Trip")
                },
                icon = Icons.Default.PlayArrow,
                onClick = {
                    if (isTripAlreadyActive) {
                        showActiveTripGuardDialog = true
                        return@AccessiblePrimaryButton
                    }
                    val config = buildTripConfig(simulatedDemo)
                    if (simulatedDemo || nextMissingPermissionStage(context) == PermissionStage.READY) {
                        onStartTripConfirmed(config)
                    } else {
                        pendingTripConfig = config
                        showPermissionDialog = true
                    }
                },
                modifier = Modifier.defaultMinSize(minHeight = 66.dp)
            )

            // Dedicated One-Tap Route Simulation Button (starts immediately without needing GPS permission)
            if (!simulatedDemo) {
                OutlinedButton(
                    onClick = {
                        if (isTripAlreadyActive) {
                            showActiveTripGuardDialog = true
                        } else {
                            onStartTripConfirmed(buildTripConfig(true))
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 58.dp)
                ) {
                    Icon(imageVector = Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = localized(isArabic, "محاكاة المسار حتى الوصول (تجربة فورية)", "Simulate Route Until Arrival (Quick Demo)"),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (showActiveTripGuardDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showActiveTripGuardDialog = false },
            title = {
                Text(
                    text = localized(isArabic, "توجد رحلة نشطة حاليًا", "A Trip Is Already Active"),
                    style = MaterialTheme.typography.headlineSmall
                )
            },
            text = {
                Text(
                    text = localized(
                        isArabic,
                        "لا يمكن بدء رحلة جديدة أثناء وجود رحلة نشطة أو متوقفة مؤقتًا. يرجى إنهاء الرحلة الحالية أولًا.",
                        "You cannot start a new trip while another trip is active or paused. Please end the current trip first."
                    ),
                    style = MaterialTheme.typography.bodyLarge
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = { showActiveTripGuardDialog = false }
                ) {
                    Text(localized(isArabic, "حسنًا", "OK"))
                }
            }
        )
    }

    if (showPermissionDialog && pendingTripConfig != null) {
        StagedPermissionFlowDialog(
            isArabic = isArabic,
            onDismiss = { showPermissionDialog = false },
            onPermissionsReady = {
                showPermissionDialog = false
                pendingTripConfig?.let { onStartTripConfirmed(it) }
                pendingTripConfig = null
            }
        )
    }
}

@Composable
private fun AccessibleMinutesStepper(
    isArabic: Boolean,
    label: String,
    valueMinutes: Int,
    minValue: Int,
    maxValue: Int,
    unitFormatter: ((Int) -> String)? = null,
    onValueChange: (Int) -> Unit
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = label, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = unitFormatter?.invoke(valueMinutes) ?: localized(
                        isArabic,
                        AnnouncementFormatter.formatMinutesArabic(valueMinutes),
                        "$valueMinutes min"
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalIconButton(
                    onClick = { onValueChange((valueMinutes - 1).coerceAtLeast(minValue)) },
                    enabled = valueMinutes > minValue,
                    modifier = Modifier
                        .size(54.dp)
                        .semantics {
                            contentDescription = localized(isArabic, "تقليل $label", "Decrease $label")
                        }
                ) {
                    Icon(imageVector = Icons.Default.Remove, contentDescription = null)
                }
                FilledTonalIconButton(
                    onClick = { onValueChange((valueMinutes + 1).coerceAtMost(maxValue)) },
                    enabled = valueMinutes < maxValue,
                    modifier = Modifier
                        .size(54.dp)
                        .semantics {
                            contentDescription = localized(isArabic, "زيادة $label", "Increase $label")
                        }
                ) {
                    Icon(imageVector = Icons.Default.Add, contentDescription = null)
                }
            }
        }
    }
}

@Composable
private fun AccessibleToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    isArabic: Boolean = true
) {
    Card(
        onClick = { onCheckedChange(!checked) },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 68.dp)
            .semantics(mergeDescendants = true) {
                stateDescription = if (checked) {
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
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = null
            )
        }
    }
}
