package com.rafiqalmahatta.app.ui.settings

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.ContactsContract
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Traffic
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.rafiqalmahatta.app.BuildConfig
import com.rafiqalmahatta.app.domain.engine.AnnouncementFormatter
import com.rafiqalmahatta.app.domain.model.AlertAudioChannel
import com.rafiqalmahatta.app.domain.model.AlertPreferences
import com.rafiqalmahatta.app.domain.model.AlertSoundOption
import com.rafiqalmahatta.app.domain.model.AppLanguage
import com.rafiqalmahatta.app.domain.model.AppVolumeMode
import com.rafiqalmahatta.app.domain.model.DangerAlarmSound
import com.rafiqalmahatta.app.domain.model.ThemeMode
import com.rafiqalmahatta.app.domain.model.TripHistoryEntry
import com.rafiqalmahatta.app.domain.model.TtsEngineInfo
import com.rafiqalmahatta.app.domain.model.VibrationPatternType
import com.rafiqalmahatta.app.ui.accessibility.AccessibleChoiceTile
import com.rafiqalmahatta.app.ui.accessibility.AccessibleDropdownSelector
import com.rafiqalmahatta.app.ui.accessibility.AccessiblePrimaryButton
import com.rafiqalmahatta.app.ui.accessibility.AccessibleSectionHeader
import com.rafiqalmahatta.app.ui.accessibility.localized
import com.rafiqalmahatta.app.update.AppReleaseInfo
import com.rafiqalmahatta.app.update.AppUpdateState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private enum class SettingsSection {
    GENERAL,
    UI,
    VOICE,
    ALERTS_MUSIC,
    SMS_TRAFFIC,
    HISTORY_BACKUP,
    SYSTEM_ABOUT
}

/**
 * Tab 3 — Settings & Accessibility Screen organized into 7 clean Android-style Sections (أقسام):
 * 1. عام (General: Language, Default Trip Lead Time, Offline Radius, Periodic Speech, Auto-Stop on Arrival)
 * 2. واجهات المستخدم (UI: Dark/Light/System Theme, Keep Screen On During Active Trip)
 * 3. الصوت ومحرك النطق (Voice & TTS: Audio/Voice tests, App Volume Mode, TTS Engine Dropdown, Rate & Pitch)
 * 4. التنبيهات والموسيقى والإيقاظ (Alerts & Music: 15 Alert Sounds incl. Alarm/Clock/Timer, Danger Wake-Up Alarm w/ 8 Sounds, Repeats, Milestones, Channel & Haptics)
 * 5. مشاركة SMS وتنبيهات الزحام (Auto-SMS contact & schedule, Traffic & road incident delay alerts)
 * 6. سجل الرحلات والنسخ الاحتياطي (History & Backup: JSON Export/Import, Stats, Repeatable History)
 * 7. البطارية والنظام والتحديثات (Battery Optimization, App Permissions, In-App Updater, About v2.2)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    isArabic: Boolean,
    preferences: AlertPreferences,
    availableTtsEngines: List<TtsEngineInfo>,
    tripHistory: List<TripHistoryEntry>,
    isTestingAudio: Boolean,
    isTestingInternalChime: Boolean,
    appUpdateState: AppUpdateState = AppUpdateState.Idle,
    onSelectTtsEngine: (packageName: String?, label: String?) -> Unit,
    onRefreshTtsEngines: () -> Unit,
    onUpdateVolumeMode: (AppVolumeMode) -> Unit,
    onUpdateCustomVolumePercent: (Float) -> Unit,
    onUpdateDangerAlarmEnabled: (Boolean) -> Unit,
    onUpdateDangerAlarmSound: (DangerAlarmSound) -> Unit,
    onTestDangerAlarm: () -> Unit,
    onUpdateAlertRepeatCount: (Int) -> Unit,
    onToggleDefaultExtraAlertMinute: (Int) -> Unit,
    onUpdateDefaultLeadTimeMinutes: (Int) -> Unit = {},
    onUpdateDefaultOfflineRadiusMeters: (Int) -> Unit = {},
    onUpdateKeepScreenOnDuringTrip: (Boolean) -> Unit = {},
    onUpdateAutoStopAfterArrival: (Boolean) -> Unit = {},
    onUpdateFontScale: (Float) -> Unit = {},
    onUpdateAutoSmsEnabled: (Boolean) -> Unit = {},
    onUpdateSmsContact: (name: String, phone: String) -> Unit = { _, _ -> },
    onUpdateSmsDistanceStepMeters: (Int) -> Unit = {},
    onUpdateSmsEtaChangeThresholdMinutes: (Int) -> Unit = {},
    onUpdateSmsOnStatusChange: (Boolean) -> Unit = {},
    onSendTestSms: () -> Pair<Boolean, String> = { false to "" },
    onUpdateTrafficDelayAlertsEnabled: (Boolean) -> Unit = {},
    onUpdateTrafficDelayThresholdMinutes: (Int) -> Unit = {},
    onUpdateManifestUrl: (String) -> Unit = {},
    onCheckForUpdates: (String?) -> Unit = {},
    onDownloadUpdate: (AppReleaseInfo) -> Unit = {},
    onInstallPreparedApk: (File) -> Boolean = { false },
    onInstallLocalApkUri: (Uri) -> Unit = {},
    onResetUpdateState: () -> Unit = {},
    onExportBackupJson: suspend () -> String = { "{}" },
    onImportBackupJson: suspend (String) -> Pair<Boolean, String> = { false to "" },
    onUpdateLanguage: (AppLanguage) -> Unit,
    onUpdateThemeMode: (ThemeMode) -> Unit,
    onUpdatePeriodicDefaults: (enabled: Boolean, intervalMinutes: Int?) -> Unit,
    onUpdateAudioChannel: (AlertAudioChannel) -> Unit,
    onUpdateAlertSound: (AlertSoundOption) -> Unit,
    onSelectCustomAudioFile: (uriString: String, displayName: String) -> Unit,
    onUpdateVibrationPattern: (VibrationPatternType) -> Unit,
    onUpdateTtsRate: (Float) -> Unit,
    onUpdateTtsPitch: (Float) -> Unit,
    onTestInternalSound: () -> Unit,
    onTestVoice: () -> Unit,
    onRepeatHistoryTrip: (TripHistoryEntry) -> Unit = {},
    onClearHistory: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var activeSectionName by rememberSaveable { mutableStateOf<String?>(null) }
    val activeSection = activeSectionName?.let { runCatching { SettingsSection.valueOf(it) }.getOrNull() }
    var isIgnoringBatteryOpt by remember { mutableStateOf(checkIgnoringBatteryOptimizations(context)) }
    var showClearHistoryDialog by remember { mutableStateOf(false) }

    var pendingSmsAction by remember { mutableStateOf<String?>(null) }

    BackHandler(enabled = activeSection != null) {
        activeSectionName = null
    }

    // Refresh battery optimization state & installed TTS engines when returning from Android Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isIgnoringBatteryOpt = checkIgnoringBatteryOptimizations(context)
                onRefreshTtsEngines()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val smsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingSmsAction
        pendingSmsAction = null
        if (granted) {
            when (action) {
                "enable" -> onUpdateAutoSmsEnabled(true)
                "test" -> {
                    val (_, msg) = onSendTestSms()
                    if (msg.isNotBlank()) scope.launch { snackbarHostState.showSnackbar(msg) }
                }
            }
        } else {
            scope.launch {
                snackbarHostState.showSnackbar(
                    localized(
                        isArabic,
                        "يرجى منح إذن إرسال الرسائل النصية (SMS) لتفعيل هذه الميزة.",
                        "Please grant SEND_SMS permission to use automated SMS sharing."
                    )
                )
            }
        }
    }

    val contactPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.data ?: return@rememberLauncherForActivityResult
            val picked = resolveContactFromUri(context, uri)
            if (picked != null) {
                onUpdateSmsContact(picked.first, picked.second)
                scope.launch {
                    snackbarHostState.showSnackbar(
                        localized(
                            isArabic,
                            "تم اختيار جهة الاتصال: ${picked.first.ifBlank { picked.second }}",
                            "Selected contact: ${picked.first.ifBlank { picked.second }}"
                        )
                    )
                }
            }
        }
    }

    val localApkPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            onInstallLocalApkUri(uri)
        }
    }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val displayName = resolveUriDisplayName(context, uri)
                ?: localized(isArabic, "ملف صوتي من الجهاز", "Device Audio File")
            onSelectCustomAudioFile(uri.toString(), displayName)
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val ok = runCatching {
                    val json = onExportBackupJson()
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(json.toByteArray(Charsets.UTF_8))
                        } ?: error("Cannot open output stream")
                    }
                }.isSuccess
                snackbarHostState.showSnackbar(
                    if (ok) {
                        localized(isArabic, "تم حفظ النسخة الاحتياطية بنجاح.", "Backup exported successfully.")
                    } else {
                        localized(isArabic, "تعذّر حفظ النسخة الاحتياطية.", "Failed to export backup.")
                    }
                )
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val jsonText = runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    }
                }.getOrNull()
                if (jsonText.isNullOrBlank()) {
                    snackbarHostState.showSnackbar(
                        localized(isArabic, "تعذّر قراءة الملف المحدد.", "Could not read selected file.")
                    )
                } else {
                    val (_, msg) = onImportBackupJson(jsonText)
                    if (msg.isNotBlank()) {
                        snackbarHostState.showSnackbar(msg)
                    }
                }
            }
        }
    }

    val topBarTitle = when (activeSection) {
        null -> localized(isArabic, "الإعدادات", "Settings")
        SettingsSection.GENERAL -> localized(isArabic, "عام", "General")
        SettingsSection.UI -> localized(isArabic, "واجهات المستخدم", "User Interface")
        SettingsSection.VOICE -> localized(isArabic, "الصوت ومحرك النطق", "Voice & TTS Engine")
        SettingsSection.ALERTS_MUSIC -> localized(isArabic, "التنبيهات والموسيقى والإيقاظ", "Alerts, Music & Wake-Up")
        SettingsSection.SMS_TRAFFIC -> localized(isArabic, "مشاركة SMS وتنبيهات الزحام", "Auto-SMS & Traffic Alerts")
        SettingsSection.HISTORY_BACKUP -> localized(isArabic, "سجل الرحلات والنسخ الاحتياطي", "Trip History & Backup")
        SettingsSection.SYSTEM_ABOUT -> localized(isArabic, "البطارية والتحديثات وحول التطبيق", "Battery, Updates & About")
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = topBarTitle,
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() }
                    )
                },
                navigationIcon = {
                    if (activeSection != null) {
                        IconButton(
                            onClick = { activeSectionName = null },
                            modifier = Modifier
                                .size(56.dp)
                                .semantics {
                                    contentDescription = localized(isArabic, "رجوع", "Back")
                                }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = null
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        key(activeSection) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                when (activeSection) {
                    null -> {
                        val langSummary = when (preferences.language) {
                            AppLanguage.ARABIC -> "العربية"
                            AppLanguage.ENGLISH -> "English"
                            AppLanguage.SYSTEM -> localized(isArabic, "لغة النظام", "System")
                        }
                        val themeSummary = when (preferences.themeMode) {
                            ThemeMode.DARK -> localized(isArabic, "الوضع الداكن", "Dark Mode")
                            ThemeMode.LIGHT -> localized(isArabic, "الوضع الفاتح", "Light Mode")
                            ThemeMode.SYSTEM -> localized(isArabic, "حسب النظام", "System Theme")
                        }
                        val volumeSummary = if (preferences.volumeMode == AppVolumeMode.CUSTOM_APP_VOLUME) {
                            localized(isArabic, "صوت مخصص ${(preferences.customVolumePercent * 100).roundToInt()}%", "Custom ${(preferences.customVolumePercent * 100).roundToInt()}%")
                        } else {
                            localized(isArabic, "مع صوت النظام", "System Volume")
                        }
                        val dangerSummary = if (preferences.dangerAlarmEnabled) {
                            localized(isArabic, "صوت الخطر مفعّل", "Danger alarm ON")
                        } else {
                            localized(isArabic, "صوت الخطر متوقف", "Danger alarm OFF")
                        }
                        val smsSummary = if (preferences.autoSmsEnabled && preferences.smsContactPhone.isNotBlank()) {
                            val who = preferences.smsContactName.ifBlank { preferences.smsContactPhone }
                            localized(isArabic, "SMS مفعّل ($who)", "Auto-SMS ON ($who)")
                        } else {
                            localized(isArabic, "SMS متوقف", "Auto-SMS OFF")
                        }
                        val trafficSummary = if (preferences.trafficDelayAlertsEnabled) {
                            localized(isArabic, "تنبيه الزحام مفعّل", "Traffic alerts ON")
                        } else {
                            localized(isArabic, "تنبيه الزحام متوقف", "Traffic alerts OFF")
                        }
                        val batterySummary = if (isIgnoringBatteryOpt) {
                            localized(isArabic, "البطارية غير مقيدة", "Battery unrestricted")
                        } else {
                            localized(isArabic, "يُنصح باستثناء البطارية", "Battery optimization active")
                        }

                        SettingsSectionCard(
                            icon = Icons.Default.Tune,
                            title = localized(isArabic, "عام", "General"),
                            summary = localized(
                                isArabic,
                                "$langSummary • تنبيه قبل ${AnnouncementFormatter.formatMinutesArabic(preferences.defaultLeadTimeMinutes)} • النطق الدوري والإيقاف التلقائي",
                                "$langSummary • ${preferences.defaultLeadTimeMinutes} min default • Periodic speech & Auto-stop"
                            ),
                            onClick = { activeSectionName = SettingsSection.GENERAL.name }
                        )

                        val fontPct = (preferences.fontScale * 100).roundToInt()
                        SettingsSectionCard(
                            icon = Icons.Default.Palette,
                            title = localized(isArabic, "واجهات المستخدم", "User Interface"),
                            summary = localized(
                                isArabic,
                                "$themeSummary • حجم الخط $fontPct% • ${if (preferences.keepScreenOnDuringTrip) "إبقاء الشاشة مضاءة" else "الشاشة تلقائياً"}",
                                "$themeSummary • Font $fontPct% • ${if (preferences.keepScreenOnDuringTrip) "Keep screen on" else "Normal timeout"}"
                            ),
                            onClick = { activeSectionName = SettingsSection.UI.name }
                        )

                        SettingsSectionCard(
                            icon = Icons.Default.RecordVoiceOver,
                            title = localized(isArabic, "الصوت ومحرك النطق", "Voice & TTS Engine"),
                            summary = localized(
                                isArabic,
                                "$volumeSummary • سرعة ${(preferences.ttsSpeechRate * 100).roundToInt()}% • اختيار محرك النطق واختبار الصوت",
                                "$volumeSummary • Rate ${(preferences.ttsSpeechRate * 100).roundToInt()}% • TTS Engine & Audio Test"
                            ),
                            onClick = { activeSectionName = SettingsSection.VOICE.name }
                        )

                        SettingsSectionCard(
                            icon = Icons.Default.NotificationsActive,
                            title = localized(isArabic, "التنبيهات والموسيقى والإيقاظ", "Alerts, Music & Wake-Up"),
                            summary = localized(
                                isArabic,
                                "موسيقى، منبه، ساعة، مؤقت • $dangerSummary • الاهتزاز والتكرار",
                                "Music, Alarm, Clock, Timer • $dangerSummary • Haptics & Repeats"
                            ),
                            onClick = { activeSectionName = SettingsSection.ALERTS_MUSIC.name }
                        )

                        SettingsSectionCard(
                            icon = Icons.Default.Sms,
                            title = localized(isArabic, "مشاركة SMS وتنبيهات الزحام", "Auto-SMS & Traffic Alerts"),
                            summary = "$smsSummary • $trafficSummary",
                            onClick = { activeSectionName = SettingsSection.SMS_TRAFFIC.name }
                        )

                        SettingsSectionCard(
                            icon = Icons.Default.History,
                            title = localized(isArabic, "سجل الرحلات والنسخ الاحتياطي", "Trip History & Backup"),
                            summary = localized(
                                isArabic,
                                "${tripHistory.size} رحلة مسجلة • تصدير واستعادة الأماكن والإعدادات (JSON)",
                                "${tripHistory.size} recorded trips • Export & Import backup (JSON)"
                            ),
                            onClick = { activeSectionName = SettingsSection.HISTORY_BACKUP.name }
                        )

                        val updateSummary = when (val st = appUpdateState) {
                            is AppUpdateState.UpdateAvailable -> localized(
                                isArabic,
                                "تحديث جديد متوفر (${st.release.versionName}) — اضغط للتحميل!",
                                "New update available (${st.release.versionName}) — Tap to install!"
                            )
                            else -> localized(
                                isArabic,
                                "التحديثات التلقائية • $batterySummary • الإصدار ${BuildConfig.VERSION_NAME}",
                                "Auto-updates • $batterySummary • v${BuildConfig.VERSION_NAME}"
                            )
                        }
                        SettingsSectionCard(
                            icon = Icons.Default.SystemUpdate,
                            title = localized(isArabic, "البطارية والتحديثات وحول التطبيق", "Battery, Updates & About"),
                            summary = updateSummary,
                            onClick = { activeSectionName = SettingsSection.SYSTEM_ABOUT.name }
                        )
                    }

                    // SECTION 1: عام (GENERAL)
                    SettingsSection.GENERAL -> {
                        AccessibleSectionHeader(
                            title = localized(isArabic, "لغة التطبيق والتنبيه الصوتي", "App & Voice Language")
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            AccessibleChoiceTile(
                                label = "العربية",
                                selectedOption = preferences.language == AppLanguage.ARABIC,
                                onSelect = { onUpdateLanguage(AppLanguage.ARABIC) },
                                modifier = Modifier.weight(1f)
                            )
                            AccessibleChoiceTile(
                                label = "English",
                                selectedOption = preferences.language == AppLanguage.ENGLISH,
                                onSelect = { onUpdateLanguage(AppLanguage.ENGLISH) },
                                modifier = Modifier.weight(1f)
                            )
                            AccessibleChoiceTile(
                                label = localized(isArabic, "النظام", "System"),
                                selectedOption = preferences.language == AppLanguage.SYSTEM,
                                onSelect = { onUpdateLanguage(AppLanguage.SYSTEM) },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        AccessibleSectionHeader(
                            title = localized(isArabic, "وقت التنبيه الافتراضي للرحلات الجديدة", "Default Trip Alert Lead Time")
                        )
                        val defaultLeadOptions = listOf(2, 3, 5, 10, 15, 20, 30).map { min ->
                            min to localized(
                                isArabic,
                                "قبل ${AnnouncementFormatter.formatMinutesArabic(min)}",
                                "$min min before arrival"
                            )
                        }
                        AccessibleDropdownSelector(
                            label = localized(isArabic, "اختيار الدقائق الافتراضية", "Default Lead Time"),
                            selectedLabel = localized(
                                isArabic,
                                "قبل ${AnnouncementFormatter.formatMinutesArabic(preferences.defaultLeadTimeMinutes)}",
                                "${preferences.defaultLeadTimeMinutes} min before arrival"
                            ),
                            options = defaultLeadOptions,
                            isSelected = { it == preferences.defaultLeadTimeMinutes },
                            onSelect = { min, _ -> onUpdateDefaultLeadTimeMinutes(min) }
                        )
                        SettingsNumericStepper(
                            isArabic = isArabic,
                            title = localized(isArabic, "تخصيص الدقائق الافتراضية", "Custom Default Minutes"),
                            valueText = localized(
                                isArabic,
                                AnnouncementFormatter.formatMinutesArabic(preferences.defaultLeadTimeMinutes),
                                "${preferences.defaultLeadTimeMinutes} min"
                            ),
                            canDecrease = preferences.defaultLeadTimeMinutes > 1,
                            canIncrease = preferences.defaultLeadTimeMinutes < 60,
                            onDecrease = { onUpdateDefaultLeadTimeMinutes((preferences.defaultLeadTimeMinutes - 1).coerceAtLeast(1)) },
                            onIncrease = { onUpdateDefaultLeadTimeMinutes((preferences.defaultLeadTimeMinutes + 1).coerceAtMost(60)) }
                        )

                        AccessibleSectionHeader(
                            title = localized(isArabic, "نطاق التنبيه الاحتياطي بدون إنترنت", "Default Offline Fallback Radius")
                        )
                        val defaultRadiusOptions = listOf(
                            300 to localized(isArabic, "300 متر", "300 m"),
                            500 to localized(isArabic, "500 متر", "500 m"),
                            800 to localized(isArabic, "800 متر", "800 m"),
                            1000 to localized(isArabic, "1 كيلومتر", "1 km"),
                            1500 to localized(isArabic, "1.5 كيلومتر", "1.5 km"),
                            2000 to localized(isArabic, "2 كيلومتر", "2 km"),
                            3000 to localized(isArabic, "3 كيلومتر", "3 km"),
                            5000 to localized(isArabic, "5 كيلومتر", "5 km")
                        )
                        val selectedDefaultRadiusLabel = defaultRadiusOptions.firstOrNull {
                            it.first == preferences.offlineRadiusMeters
                        }?.second ?: "${preferences.offlineRadiusMeters} m"
                        AccessibleDropdownSelector(
                            label = localized(isArabic, "المسافة الافتراضية بدون إنترنت", "Default Offline Radius"),
                            selectedLabel = selectedDefaultRadiusLabel,
                            options = defaultRadiusOptions,
                            isSelected = { it == preferences.offlineRadiusMeters },
                            onSelect = { radius, _ -> onUpdateDefaultOfflineRadiusMeters(radius) }
                        )

                        AccessibleSectionHeader(
                            title = localized(isArabic, "نطق المكان الحالي كل فترة زمنية", "Periodic Location Announcement")
                        )
                        SettingsToggleCard(
                            isArabic = isArabic,
                            title = localized(isArabic, "تفعيل نطق المكان دوريًا افتراضياً", "Enable Periodic Place Speech by Default"),
                            subtitle = localized(
                                isArabic,
                                "ينطق اسم المكان الحالي كل ${AnnouncementFormatter.formatMinutesArabic(preferences.periodicAnnouncementIntervalMinutes)} أثناء الرحلة",
                                "Speaks your current location every ${preferences.periodicAnnouncementIntervalMinutes} minutes"
                            ),
                            checked = preferences.periodicAnnouncementEnabled,
                            onToggle = {
                                onUpdatePeriodicDefaults(
                                    !preferences.periodicAnnouncementEnabled,
                                    preferences.periodicAnnouncementIntervalMinutes
                                )
                            }
                        )
                        if (preferences.periodicAnnouncementEnabled) {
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
                                    "كل ${AnnouncementFormatter.formatMinutesArabic(preferences.periodicAnnouncementIntervalMinutes)}",
                                    "Every ${preferences.periodicAnnouncementIntervalMinutes} min"
                                ),
                                options = periodicOptions,
                                isSelected = { it == preferences.periodicAnnouncementIntervalMinutes },
                                onSelect = { interval, _ -> onUpdatePeriodicDefaults(true, interval) }
                            )
                            SettingsNumericStepper(
                                isArabic = isArabic,
                                title = localized(isArabic, "تخصيص فترة النطق", "Custom Interval"),
                                valueText = localized(
                                    isArabic,
                                    AnnouncementFormatter.formatMinutesArabic(preferences.periodicAnnouncementIntervalMinutes),
                                    "${preferences.periodicAnnouncementIntervalMinutes} min"
                                ),
                                canDecrease = preferences.periodicAnnouncementIntervalMinutes > 1,
                                canIncrease = preferences.periodicAnnouncementIntervalMinutes < 30,
                                onDecrease = {
                                    onUpdatePeriodicDefaults(true, (preferences.periodicAnnouncementIntervalMinutes - 1).coerceAtLeast(1))
                                },
                                onIncrease = {
                                    onUpdatePeriodicDefaults(true, (preferences.periodicAnnouncementIntervalMinutes + 1).coerceAtMost(30))
                                }
                            )
                        }

                        AccessibleSectionHeader(
                            title = localized(isArabic, "إدارة الرحلة تلقائياً", "Automatic Trip Behavior")
                        )
                        SettingsToggleCard(
                            isArabic = isArabic,
                            title = localized(isArabic, "إيقاف التتبع تلقائياً بعد الوصول", "Auto-Stop Tracking After Arrival"),
                            subtitle = localized(
                                isArabic,
                                "بعد صدور تنبيه الوصول بـ 45 ثانية، يتم إنهاء الرحلة تلقائياً لتوفير البطارية وحفظها كمكتملة.",
                                "Automatically ends tracking 45 seconds after arrival alert completes to save battery."
                            ),
                            checked = preferences.autoStopAfterArrival,
                            onToggle = { onUpdateAutoStopAfterArrival(!preferences.autoStopAfterArrival) }
                        )
                    }

                    // SECTION 2: واجهات المستخدم (USER INTERFACE)
                    SettingsSection.UI -> {
                        AccessibleSectionHeader(
                            title = localized(isArabic, "المظهر (الوضع الداكن / الفاتح)", "Appearance (Dark / Light Mode)")
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            AccessibleChoiceTile(
                                label = localized(isArabic, "داكن", "Dark"),
                                selectedOption = preferences.themeMode == ThemeMode.DARK,
                                onSelect = { onUpdateThemeMode(ThemeMode.DARK) },
                                modifier = Modifier.weight(1f)
                            )
                            AccessibleChoiceTile(
                                label = localized(isArabic, "فاتح", "Light"),
                                selectedOption = preferences.themeMode == ThemeMode.LIGHT,
                                onSelect = { onUpdateThemeMode(ThemeMode.LIGHT) },
                                modifier = Modifier.weight(1f)
                            )
                            AccessibleChoiceTile(
                                label = localized(isArabic, "النظام", "System"),
                                selectedOption = preferences.themeMode == ThemeMode.SYSTEM,
                                onSelect = { onUpdateThemeMode(ThemeMode.SYSTEM) },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        AccessibleSectionHeader(
                            title = localized(isArabic, "حجم الخط داخل التطبيق", "In-App Font Size")
                        )
                        val fontScaleOptions = listOf(
                            0.85f to localized(isArabic, "صغير (85%)", "Small (85%)"),
                            1.00f to localized(isArabic, "عادي (100%)", "Normal (100%)"),
                            1.15f to localized(isArabic, "كبير (115%)", "Large (115%)"),
                            1.30f to localized(isArabic, "كبير جداً (130%)", "Extra Large (130%)"),
                            1.45f to localized(isArabic, "ضخم للرؤية الضعيفة (145%)", "Huge for Low Vision (145%)")
                        )
                        val fontPct = (preferences.fontScale * 100).roundToInt()
                        val selectedFontLabel = fontScaleOptions.firstOrNull {
                            kotlin.math.abs(it.first - preferences.fontScale) < 0.03f
                        }?.second ?: localized(isArabic, "مخصص ($fontPct%)", "Custom ($fontPct%)")

                        AccessibleDropdownSelector(
                            label = localized(isArabic, "اختيار حجم الخط", "Select Font Size"),
                            selectedLabel = selectedFontLabel,
                            options = fontScaleOptions,
                            isSelected = { kotlin.math.abs(it - preferences.fontScale) < 0.03f },
                            onSelect = { scale, _ -> onUpdateFontScale(scale) }
                        )

                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(16.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = localized(isArabic, "تخصيص حجم الخط: $fontPct%", "Custom Font Scale: $fontPct%"),
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    if (kotlin.math.abs(preferences.fontScale - 1.0f) > 0.02f) {
                                        TextButton(onClick = { onUpdateFontScale(1.0f) }) {
                                            Text(localized(isArabic, "إعادة 100%", "Reset 100%"))
                                        }
                                    }
                                }
                                Slider(
                                    value = preferences.fontScale,
                                    onValueChange = { raw ->
                                        val snapped = (raw * 20f).roundToInt() / 20f
                                        onUpdateFontScale(snapped.coerceIn(0.85f, 1.45f))
                                    },
                                    valueRange = 0.85f..1.45f,
                                    steps = 11,
                                    modifier = Modifier.semantics {
                                        contentDescription = localized(isArabic, "حجم الخط $fontPct%", "Font size $fontPct%")
                                    }
                                )
                                Text(
                                    text = localized(
                                        isArabic,
                                        "معاينة النص: متبقي 5 دقائق على الوصول إلى محطة السادات.",
                                        "Text Preview: About 5 minutes remaining to Sadat Station."
                                    ),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        AccessibleSectionHeader(
                            title = localized(isArabic, "شاشة الرحلة النشطة", "Active Trip Display")
                        )
                        SettingsToggleCard(
                            isArabic = isArabic,
                            title = localized(isArabic, "إبقاء الشاشة مضاءة أثناء الرحلة", "Keep Screen On During Active Trip"),
                            subtitle = localized(
                                isArabic,
                                "يمنع إطفاء الشاشة تلقائياً أثناء فتح شاشة الرحلة النشطة لسهولة المتابعة ولمس الأزرار بسرعة.",
                                "Prevents screen timeout while viewing the Active Trip screen for quick access to controls."
                            ),
                            checked = preferences.keepScreenOnDuringTrip,
                            onToggle = { onUpdateKeepScreenOnDuringTrip(!preferences.keepScreenOnDuringTrip) }
                        )
                    }

                    // SECTION 3: الصوت ومحرك النطق (VOICE & TTS ENGINE)
                    SettingsSection.VOICE -> {
                        AccessibleSectionHeader(
                            title = localized(isArabic, "اختبار الصوت الداخلي والنطق", "Test Internal Sound & Voice")
                        )
                        AccessiblePrimaryButton(
                            text = if (isTestingInternalChime) {
                                localized(isArabic, "جارٍ تشغيل الصوت الداخلي...", "Playing Internal Sound...")
                            } else {
                                localized(isArabic, "اختبار الصوت الداخلي (الموسيقى)", "Test Internal Musical Chime")
                            },
                            icon = Icons.Default.MusicNote,
                            enabled = !isTestingInternalChime && !isTestingAudio,
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary,
                            onClick = onTestInternalSound,
                            modifier = Modifier.defaultMinSize(minHeight = 60.dp)
                        )
                        AccessiblePrimaryButton(
                            text = if (isTestingAudio) {
                                localized(isArabic, "جارٍ تشغيل اختبار النطق الكامل...", "Playing Full Voice Test...")
                            } else {
                                localized(isArabic, "اختبار الصوت الكامل (الموسيقى + النطق)", "Test Voice & Musical Chime")
                            },
                            icon = Icons.Default.RecordVoiceOver,
                            enabled = !isTestingAudio && !isTestingInternalChime,
                            onClick = onTestVoice,
                            modifier = Modifier.defaultMinSize(minHeight = 62.dp)
                        )

                        AccessibleSectionHeader(
                            title = localized(isArabic, "مستوى صوت التطبيق", "App Volume Control")
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            AccessibleChoiceTile(
                                label = localized(isArabic, "مع صوت النظام", "System Volume"),
                                selectedOption = preferences.volumeMode == AppVolumeMode.FOLLOW_SYSTEM,
                                onSelect = { onUpdateVolumeMode(AppVolumeMode.FOLLOW_SYSTEM) },
                                modifier = Modifier.weight(1f)
                            )
                            AccessibleChoiceTile(
                                label = localized(isArabic, "مستوى مخصص للتطبيق", "Custom App Volume"),
                                selectedOption = preferences.volumeMode == AppVolumeMode.CUSTOM_APP_VOLUME,
                                onSelect = { onUpdateVolumeMode(AppVolumeMode.CUSTOM_APP_VOLUME) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (preferences.volumeMode == AppVolumeMode.CUSTOM_APP_VOLUME) {
                            val volPct = (preferences.customVolumePercent * 100).roundToInt()
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(16.dp)
                                ) {
                                    Text(
                                        text = localized(
                                            isArabic,
                                            "مستوى صوت التطبيق المخصص: $volPct%",
                                            "Custom App Volume: $volPct%"
                                        ),
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = localized(
                                            isArabic,
                                            "يضبط الصوت بدقة أثناء التنبيه فقط ثم يعيد صوت هاتفك لمستواه الأصلي تلقائياً.",
                                            "Applies this exact volume during alerts only, then restores your phone's original volume automatically."
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Slider(
                                        value = preferences.customVolumePercent,
                                        onValueChange = onUpdateCustomVolumePercent,
                                        valueRange = 0.10f..1.0f,
                                        steps = 8,
                                        modifier = Modifier.semantics {
                                            contentDescription = localized(isArabic, "مستوى الصوت $volPct%", "Volume $volPct%")
                                        }
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        listOf(0.50f to "50%", 0.75f to "75%", 1.00f to "100%").forEach { (value, label) ->
                                            AccessibleChoiceTile(
                                                label = label,
                                                selectedOption = kotlin.math.abs(preferences.customVolumePercent - value) < 0.04f,
                                                onSelect = { onUpdateCustomVolumePercent(value) },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            AccessibleSectionHeader(
                                title = localized(isArabic, "اختيار محرك النطق على جهازك", "Select Device TTS Engine"),
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = onRefreshTtsEngines,
                                modifier = Modifier
                                    .size(48.dp)
                                    .semantics {
                                        contentDescription = localized(isArabic, "تحديث", "Refresh")
                                    }
                            ) {
                                Icon(imageVector = Icons.Default.Refresh, contentDescription = null)
                            }
                        }
                        Text(
                            text = localized(
                                isArabic,
                                "اختر المحرك المفضل لنطق التنبيهات (مثل Google أو Vocalizer أو Acapela أو eSpeak). سيقرأ التطبيق جملة تجريبية فور اختيار المحرك.",
                                "Pick any TTS engine installed on your phone (Google, Vocalizer, Acapela, eSpeak, etc.). A voice sample plays right away."
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        val ttsOptions: List<Pair<String?, String>> = buildList {
                            add(null to localized(isArabic, "محرك النظام الافتراضي (تلقائي)", "System Default TTS Engine"))
                            availableTtsEngines.forEach { engine ->
                                val suffix = if (engine.isSystemDefault) {
                                    localized(isArabic, " (الافتراضي)", " (Default)")
                                } else ""
                                add(engine.packageName to "${engine.label}$suffix")
                            }
                        }
                        val selectedTtsLabel = ttsOptions.firstOrNull { (pkg, _) ->
                            if (preferences.ttsEnginePackage.isNullOrBlank()) pkg == null
                            else pkg == preferences.ttsEnginePackage
                        }?.second ?: localized(isArabic, "محرك النظام الافتراضي (تلقائي)", "System Default TTS Engine")

                        AccessibleDropdownSelector(
                            label = localized(isArabic, "محرك النطق", "TTS Engine"),
                            selectedLabel = selectedTtsLabel,
                            options = ttsOptions,
                            isSelected = { pkg ->
                                if (preferences.ttsEnginePackage.isNullOrBlank()) pkg == null
                                else pkg == preferences.ttsEnginePackage
                            },
                            onSelect = { pkg, label ->
                                val rawLabel = availableTtsEngines.firstOrNull { it.packageName == pkg }?.label
                                onSelectTtsEngine(pkg, rawLabel ?: label)
                            }
                        )

                        AccessibleSectionHeader(
                            title = localized(isArabic, "سرعة ونبرة النطق", "Speech Rate & Pitch")
                        )
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                val ratePercent = (preferences.ttsSpeechRate * 100).roundToInt()
                                Text(
                                    text = localized(isArabic, "سرعة النطق: $ratePercent%", "Speech Rate: $ratePercent%"),
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Slider(
                                    value = preferences.ttsSpeechRate,
                                    onValueChange = onUpdateTtsRate,
                                    valueRange = 0.6f..1.8f,
                                    steps = 11,
                                    modifier = Modifier.semantics {
                                        contentDescription = localized(isArabic, "سرعة النطق $ratePercent%", "Speech rate $ratePercent%")
                                    }
                                )

                                Spacer(modifier = Modifier.height(8.dp))
                                val pitchPercent = (preferences.ttsPitch * 100).roundToInt()
                                Text(
                                    text = localized(isArabic, "نبرة الصوت: $pitchPercent%", "Voice Pitch: $pitchPercent%"),
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Slider(
                                    value = preferences.ttsPitch,
                                    onValueChange = onUpdateTtsPitch,
                                    valueRange = 0.7f..1.4f,
                                    steps = 6,
                                    modifier = Modifier.semantics {
                                        contentDescription = localized(isArabic, "نبرة الصوت $pitchPercent%", "Voice pitch $pitchPercent%")
                                    }
                                )
                            }
                        }
                    }

                    // SECTION 4: التنبيهات والموسيقى والإيقاظ (ALERTS, MUSIC, ALARM, CLOCK, TIMER & HAPTICS)
                    SettingsSection.ALERTS_MUSIC -> {
                        AccessibleSectionHeader(
                            title = localized(isArabic, "الموسيقى والأصوات الداخلية قبل النطق", "Intro Music, Alarm, Clock & Timer Sounds")
                        )

                        val musicOptions: List<Pair<AlertSoundOption, String>> = buildList {
                            if (!preferences.customSoundUri.isNullOrBlank()) {
                                val customLabel = preferences.customSoundDisplayName
                                    ?: localized(isArabic, "صوت مخصص من الجهاز", "Custom Device Audio")
                                add(
                                    AlertSoundOption.CUSTOM_DEVICE_AUDIO to localized(
                                        isArabic,
                                        "صوت من جهازي: $customLabel",
                                        "My Device: $customLabel"
                                    )
                                )
                            }
                            add(
                                AlertSoundOption.CHIME_MUSICAL_INTRO to localized(
                                    isArabic,
                                    "موسيقى إعلان الرحلات (الطيران/المترو)",
                                    "Transit / Cabin Announcement Chime"
                                )
                            )
                            add(
                                AlertSoundOption.CHIME_CITYRAIL to localized(
                                    isArabic,
                                    "نغمة إعلان قطار المدينة (CityRail)",
                                    "CityRail Station Broadcast Chime"
                                )
                            )
                            add(
                                AlertSoundOption.CHIME_DOORBELL_CC0 to localized(
                                    isArabic,
                                    "نغمة الجرس الموسيقي المزدوج",
                                    "Musical Two-Tone Chime"
                                )
                            )
                            add(
                                AlertSoundOption.CHIME_VIBRANT_BELL_CC0 to localized(
                                    isArabic,
                                    "نغمة الجرس الرنّان الدافئ",
                                    "Warm Vibrant Bell Chime"
                                )
                            )
                            add(
                                AlertSoundOption.CHIME_STATION to localized(isArabic, "نغمة المحطة الثلاثية", "Station 3-Tone Chord")
                            )
                            add(
                                AlertSoundOption.CHIME_GENTLE to localized(isArabic, "نغمة هادئة", "Gentle Chime")
                            )
                            add(
                                AlertSoundOption.CHIME_URGENT to localized(isArabic, "نغمة قوية للأماكن المزدحمة", "Urgent Transit Chime")
                            )
                            add(
                                AlertSoundOption.ALARM_CLASSIC_BELL to localized(isArabic, "منبه: جرس المنبه الكلاسيكي", "Alarm: Classic Twin-Bell")
                            )
                            add(
                                AlertSoundOption.ALARM_DIGITAL_WAKEUP to localized(isArabic, "منبه: منبه رقمي متصاعد", "Alarm: Rising Digital Wake-Up")
                            )
                            add(
                                AlertSoundOption.CLOCK_WESTMINSTER_CHIME to localized(isArabic, "ساعة: دقات ساعة حائط (ويستمنستر)", "Clock: Westminster Wall Chime")
                            )
                            add(
                                AlertSoundOption.CLOCK_TICK_BELL to localized(isArabic, "ساعة: تكتكة ساعة وجرس نحاسي", "Clock: Ticking & Brass Bell")
                            )
                            add(
                                AlertSoundOption.TIMER_DIGITAL_COUNTDOWN to localized(isArabic, "مؤقت: صفارة مؤقت رقمي", "Timer: Digital Countdown Beeps")
                            )
                            add(
                                AlertSoundOption.TIMER_RING_BELL to localized(isArabic, "مؤقت: رنين مؤقت ميكانيكي", "Timer: Mechanical Kitchen Ring")
                            )
                            add(
                                AlertSoundOption.SYNTHESIZED_TONE to localized(isArabic, "نغمة مولّدة احتياطية", "Synthesized Fallback Tone")
                            )
                        }
                        val selectedMusicLabel = musicOptions.firstOrNull { it.first == preferences.alertSound }?.second
                            ?: musicOptions.first().second

                        AccessibleDropdownSelector(
                            label = localized(isArabic, "اختيار الصوت / الموسيقى قبل النطق", "Select Alert Sound / Music"),
                            selectedLabel = selectedMusicLabel,
                            options = musicOptions,
                            isSelected = { it == preferences.alertSound },
                            onSelect = { option, _ -> onUpdateAlertSound(option) }
                        )

                        OutlinedButton(
                            onClick = { audioPickerLauncher.launch(arrayOf("audio/*")) },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 56.dp)
                        ) {
                            Icon(imageVector = Icons.Default.AudioFile, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = localized(isArabic, "اختيار صوت / موسيقى من جهازي", "Pick Custom Audio from My Device"),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        AccessibleSectionHeader(
                            title = localized(isArabic, "صوت الخطر والمنبه لإيقاظ النائم (اختياري)", "Danger / Alarm / Timer Wake-Up (Optional)")
                        )
                        Card(
                            onClick = { onUpdateDangerAlarmEnabled(!preferences.dangerAlarmEnabled) },
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (preferences.dangerAlarmEnabled) {
                                    MaterialTheme.colorScheme.errorContainer
                                } else {
                                    MaterialTheme.colorScheme.surface
                                }
                            ),
                            border = BorderStroke(
                                1.5.dp,
                                if (preferences.dangerAlarmEnabled) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 72.dp)
                                .semantics(mergeDescendants = true) {
                                    stateDescription = if (preferences.dangerAlarmEnabled) {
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
                                    Text(
                                        text = localized(
                                            isArabic,
                                            "تفعيل صوت الخطر عند الاقتراب النهائي من المحطة",
                                            "Enable Loud Wake-Up Alarm on Final Approach"
                                        ),
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = localized(
                                            isArabic,
                                            "يصدر صوت خطر أو منبه أو مؤقت قوي عند التنبيه الأخير والوصول لإيقاظ النائم.",
                                            "Plays an unmistakable siren, alarm clock, or timer sound on final alert & arrival."
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = preferences.dangerAlarmEnabled,
                                    onCheckedChange = null
                                )
                            }
                        }

                        val dangerSoundOptions = listOf(
                            DangerAlarmSound.DANGER_SIREN_KLAXON to localized(isArabic, "خطر: صافرة خطر قوية (Klaxon)", "Danger: Loud Siren Klaxon"),
                            DangerAlarmSound.DANGER_FIRE_ALARM_BELL to localized(isArabic, "خطر: جرس إنذار حريق قوي", "Danger: Fire Alarm Bell"),
                            DangerAlarmSound.DANGER_EMERGENCY_SIREN to localized(isArabic, "خطر: صفارة طوارئ متموجة", "Danger: Sweeping Emergency Siren"),
                            DangerAlarmSound.DANGER_ALARM_CLASSIC_BELL to localized(isArabic, "منبه: جرس المنبه الكلاسيكي", "Alarm: Classic Twin-Bell Alarm"),
                            DangerAlarmSound.DANGER_ALARM_DIGITAL_WAKEUP to localized(isArabic, "منبه: منبه رقمي متصاعد", "Alarm: Rising Digital Alarm"),
                            DangerAlarmSound.DANGER_CLOCK_CHIME to localized(isArabic, "ساعة: دقات ساعة حائط", "Clock: Hourly Wall Chime"),
                            DangerAlarmSound.DANGER_TIMER_COUNTDOWN to localized(isArabic, "مؤقت: صفارة مؤقت رقمي سريع", "Timer: Digital Countdown Beeps"),
                            DangerAlarmSound.DANGER_TIMER_RING_BELL to localized(isArabic, "مؤقت: رنين مؤقت ميكانيكي", "Timer: Mechanical Timer Bell")
                        )
                        val selectedDangerLabel = dangerSoundOptions.firstOrNull { it.first == preferences.dangerAlarmSound }?.second
                            ?: dangerSoundOptions.first().second

                        AccessibleDropdownSelector(
                            label = localized(isArabic, "اختيار صوت الخطر / المنبه / المؤقت", "Select Wake-Up Alarm Sound"),
                            selectedLabel = selectedDangerLabel,
                            options = dangerSoundOptions,
                            isSelected = { it == preferences.dangerAlarmSound },
                            onSelect = { sound, _ -> onUpdateDangerAlarmSound(sound) }
                        )

                        OutlinedButton(
                            onClick = onTestDangerAlarm,
                            enabled = !isTestingInternalChime && !isTestingAudio,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 56.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = localized(isArabic, "اختبار صوت الخطر الآن", "Test Wake-Up Alarm Now"),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        AccessibleSectionHeader(
                            title = localized(isArabic, "وضع الإيقاظ — عدد مرات تكرار التنبيه", "Wake-Up Mode — Alert Repeat Count")
                        )
                        val repeatOptions = listOf(
                            1 to localized(isArabic, "مرة واحدة (1x)", "Once (1x)"),
                            2 to localized(isArabic, "مرتين (2x)", "Twice (2x)"),
                            3 to localized(isArabic, "3 مرات", "3 times"),
                            5 to localized(isArabic, "5 مرات", "5 times"),
                            0 to localized(isArabic, "تكرار مستمر حتى أستيقظ (إسكات / غفوة)", "Continuous until Silence / Snooze")
                        )
                        val selectedRepeatLabel = when (preferences.alertRepeatCount) {
                            0 -> localized(isArabic, "تكرار مستمر حتى أستيقظ (إسكات / غفوة)", "Continuous until Silence / Snooze")
                            1 -> localized(isArabic, "مرة واحدة (1x)", "Once (1x)")
                            2 -> localized(isArabic, "مرتين (2x)", "Twice (2x)")
                            else -> localized(isArabic, "${preferences.alertRepeatCount} مرات", "${preferences.alertRepeatCount} times")
                        }
                        AccessibleDropdownSelector(
                            label = localized(isArabic, "عدد مرات تكرار التنبيه", "Alert Repeat Count"),
                            selectedLabel = selectedRepeatLabel,
                            options = repeatOptions,
                            isSelected = { it == preferences.alertRepeatCount },
                            onSelect = { count, _ -> onUpdateAlertRepeatCount(count) }
                        )

                        if (preferences.alertRepeatCount > 0) {
                            RepeatCountStepper(
                                isArabic = isArabic,
                                repeatCount = preferences.alertRepeatCount,
                                onChange = onUpdateAlertRepeatCount
                            )
                        }

                        AccessibleSectionHeader(
                            title = localized(isArabic, "تنبيهات إيقاظ إضافية افتراضية", "Default Extra Wake-Up Milestones")
                        )
                        listOf(listOf(20, 15, 12), listOf(8, 3, 1)).forEach { rowValues ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                rowValues.forEach { min ->
                                    AccessibleChoiceTile(
                                        label = localized(isArabic, "$min دقائق", "$min min"),
                                        selectedOption = min in preferences.extraAlertMinutes,
                                        onSelect = { onToggleDefaultExtraAlertMinute(min) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }

                        AccessibleSectionHeader(
                            title = localized(isArabic, "قناة الصوت والاهتزاز الافتراضية", "Default Audio Channel & Haptics")
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            AccessibleChoiceTile(
                                label = localized(isArabic, "قناة المنبه", "Alarm Channel"),
                                selectedOption = preferences.audioChannel == AlertAudioChannel.ALARM,
                                onSelect = { onUpdateAudioChannel(AlertAudioChannel.ALARM) },
                                modifier = Modifier.weight(1f)
                            )
                            AccessibleChoiceTile(
                                label = localized(isArabic, "خفض الوسائط", "Media Ducking"),
                                selectedOption = preferences.audioChannel == AlertAudioChannel.MEDIA_DUCKING,
                                onSelect = { onUpdateAudioChannel(AlertAudioChannel.MEDIA_DUCKING) },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            AccessibleChoiceTile(
                                label = localized(isArabic, "مزدوج", "Double"),
                                selectedOption = preferences.vibrationPattern == VibrationPatternType.DISTINCT_DOUBLE,
                                onSelect = { onUpdateVibrationPattern(VibrationPatternType.DISTINCT_DOUBLE) },
                                modifier = Modifier.weight(1f)
                            )
                            AccessibleChoiceTile(
                                label = localized(isArabic, "قوي", "Strong"),
                                selectedOption = preferences.vibrationPattern == VibrationPatternType.STRONG_URGENT,
                                onSelect = { onUpdateVibrationPattern(VibrationPatternType.STRONG_URGENT) },
                                modifier = Modifier.weight(1f)
                            )
                            AccessibleChoiceTile(
                                label = localized(isArabic, "إيقاف", "Off"),
                                selectedOption = preferences.vibrationPattern == VibrationPatternType.OFF,
                                onSelect = { onUpdateVibrationPattern(VibrationPatternType.OFF) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // SECTION 5: سجل الرحلات والنسخ الاحتياطي (TRIP HISTORY & JSON BACKUP)
                    SettingsSection.HISTORY_BACKUP -> {
                        AccessibleSectionHeader(
                            title = localized(isArabic, "النسخ الاحتياطي للأماكن والإعدادات", "Backup & Restore Places & Settings")
                        )
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(16.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Backup,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = localized(
                                            isArabic,
                                            "احفظ نسخة من أماكنك المفضلة وإعدادات الصوت في ملف JSON لنقلها لهاتف آخر أو استعادتها لاحقاً.",
                                            "Save your saved places and voice preferences to a JSON file to transfer or restore anytime."
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                AccessiblePrimaryButton(
                                    text = localized(isArabic, "تصدير نسخة احتياطية (JSON)", "Export Backup (JSON)"),
                                    icon = Icons.Default.CloudUpload,
                                    onClick = {
                                        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                                        exportBackupLauncher.launch("rafiq-al-mahatta-backup-$stamp.json")
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 56.dp)
                                )
                                OutlinedButton(
                                    onClick = {
                                        importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 56.dp)
                                ) {
                                    Icon(imageVector = Icons.Default.CloudDownload, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = localized(isArabic, "استعادة نسخة احتياطية", "Import Backup File"),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                        }

                        val completedCount = tripHistory.count { it.completedSuccessfully }
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics(mergeDescendants = true) {}
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp)
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = "${tripHistory.size}",
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Text(
                                        text = localized(isArabic, "إجمالي الرحلات", "Total Trips"),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = "$completedCount",
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Text(
                                        text = localized(isArabic, "اكتملت بالوصول", "Completed"),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            AccessibleSectionHeader(
                                title = localized(isArabic, "سجل الرحلات (اضغط لإعادة الرحلة)", "Recent Trips (Tap to Repeat)"),
                                modifier = Modifier.weight(1f)
                            )
                            if (tripHistory.isNotEmpty()) {
                                TextButton(onClick = { showClearHistoryDialog = true }) {
                                    Text(localized(isArabic, "مسح السجل", "Clear"))
                                }
                            }
                        }

                        if (tripHistory.isEmpty()) {
                            Text(
                                text = localized(isArabic, "لا توجد رحلات مسجلة بعد.", "No recorded trips yet."),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            tripHistory.take(15).forEach { entry ->
                                Card(
                                    onClick = { onRepeatHistoryTrip(entry) },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .semantics(mergeDescendants = true) {}
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(14.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(text = entry.destinationName, style = MaterialTheme.typography.titleMedium)
                                            val statusText = if (entry.completedSuccessfully) {
                                                localized(isArabic, "اكتملت بالوصول", "Completed")
                                            } else {
                                                localized(isArabic, "أُوقفت يدوياً", "Stopped manually")
                                            }
                                            Text(
                                                text = "$statusText • ${localized(isArabic, "التنبيهات: ${entry.alertsTriggeredCount}", "Alerts: ${entry.alertsTriggeredCount}")}",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Default.Replay,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // SECTION 5: مشاركة SMS وتنبيهات الزحام (AUTO-SMS & TRAFFIC ALERTS)
                    SettingsSection.SMS_TRAFFIC -> {
                        var draftContactName by remember(preferences.smsContactName) { mutableStateOf(preferences.smsContactName) }
                        var draftContactPhone by remember(preferences.smsContactPhone) { mutableStateOf(preferences.smsContactPhone) }

                        AccessibleSectionHeader(
                            title = localized(isArabic, "رسائل SMS التلقائية لجهة اتصال", "Automated Trip SMS Updates")
                        )

                        SettingsToggleCard(
                            isArabic = isArabic,
                            title = localized(isArabic, "تفعيل إرسال SMS بالموقع وموعد الوصول", "Enable Auto-SMS Location & ETA Sharing"),
                            subtitle = localized(
                                isArabic,
                                "يرسل رسالة نصية تلقائياً بالموقع الحالي ورابط الخريطة والوصول التقريبي أثناء الرحلة.",
                                "Automatically sends SMS updates with your location, map link, and ETA during trips."
                            ),
                            checked = preferences.autoSmsEnabled,
                            onToggle = {
                                if (!preferences.autoSmsEnabled) {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.SEND_SMS
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        onUpdateAutoSmsEnabled(true)
                                    } else {
                                        pendingSmsAction = "enable"
                                        smsPermissionLauncher.launch(Manifest.permission.SEND_SMS)
                                    }
                                } else {
                                    onUpdateAutoSmsEnabled(false)
                                }
                            }
                        )

                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(14.dp)
                            ) {
                                Text(
                                    text = localized(isArabic, "جهة الاتصال المستلمة للرسائل", "Trusted SMS Contact"),
                                    style = MaterialTheme.typography.titleMedium
                                )
                                OutlinedButton(
                                    onClick = {
                                        val pickIntent = Intent(
                                            Intent.ACTION_PICK,
                                            ContactsContract.CommonDataKinds.Phone.CONTENT_URI
                                        )
                                        runCatching { contactPickerLauncher.launch(pickIntent) }
                                            .onFailure {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar(
                                                        localized(isArabic, "تعذّر فتح جهات الاتصال. يمكنك كتابة الرقم يدوياً.", "Could not open Contacts. You can type the number manually.")
                                                    )
                                                }
                                            }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 52.dp)
                                ) {
                                    Icon(imageVector = Icons.Default.Contacts, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = localized(isArabic, "اختيار رقم من جهات الاتصال", "Pick from Contacts"),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }

                                OutlinedTextField(
                                    value = draftContactName,
                                    onValueChange = { draftContactName = it },
                                    singleLine = true,
                                    label = { Text(localized(isArabic, "اسم جهة الاتصال (اختياري)", "Contact Name (Optional)")) },
                                    modifier = Modifier.fillMaxWidth()
                                )

                                OutlinedTextField(
                                    value = draftContactPhone,
                                    onValueChange = { draftContactPhone = it },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                    label = { Text(localized(isArabic, "رقم الهاتف (مثال: 010xxxxxxxx)", "Phone Number")) },
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    AccessiblePrimaryButton(
                                        text = localized(isArabic, "حفظ الرقم", "Save Contact"),
                                        onClick = {
                                            onUpdateSmsContact(draftContactName, draftContactPhone)
                                            scope.launch {
                                                snackbarHostState.showSnackbar(
                                                    localized(isArabic, "تم حفظ بيانات جهة الاتصال.", "SMS contact saved.")
                                                )
                                            }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 52.dp)
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            onUpdateSmsContact(draftContactName, draftContactPhone)
                                            val granted = ContextCompat.checkSelfPermission(
                                                context,
                                                Manifest.permission.SEND_SMS
                                            ) == PackageManager.PERMISSION_GRANTED
                                            if (granted) {
                                                val (_, msg) = onSendTestSms()
                                                if (msg.isNotBlank()) scope.launch { snackbarHostState.showSnackbar(msg) }
                                            } else {
                                                pendingSmsAction = "test"
                                                smsPermissionLauncher.launch(Manifest.permission.SEND_SMS)
                                            }
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 52.dp)
                                    ) {
                                        Icon(imageVector = Icons.Default.Sms, contentDescription = null)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(localized(isArabic, "اختبار SMS", "Test SMS"))
                                    }
                                }
                            }
                        }

                        val smsDistanceOptions = listOf(
                            0 to localized(isArabic, "فقط عند تغيّر موعد الوصول والحالة", "Arrival-time & status changes only"),
                            500 to localized(isArabic, "كل 500 متر", "Every 500 m"),
                            1000 to localized(isArabic, "كل 1 كيلومتر", "Every 1 km"),
                            2000 to localized(isArabic, "كل 2 كيلومتر", "Every 2 km"),
                            3000 to localized(isArabic, "كل 3 كيلومتر", "Every 3 km"),
                            5000 to localized(isArabic, "كل 5 كيلومتر", "Every 5 km"),
                            10000 to localized(isArabic, "كل 10 كيلومتر", "Every 10 km")
                        )
                        val selectedDistanceStepLabel = when {
                            preferences.smsDistanceStepMeters <= 0 ->
                                localized(isArabic, "فقط عند تغيّر موعد الوصول والحالة", "Arrival-time & status changes only")
                            preferences.smsDistanceStepMeters < 1000 ->
                                localized(isArabic, "كل ${preferences.smsDistanceStepMeters} متر", "Every ${preferences.smsDistanceStepMeters} m")
                            preferences.smsDistanceStepMeters % 1000 == 0 ->
                                localized(isArabic, "كل ${preferences.smsDistanceStepMeters / 1000} كيلومتر", "Every ${preferences.smsDistanceStepMeters / 1000} km")
                            else -> {
                                val km = String.format(Locale.US, "%.1f", preferences.smsDistanceStepMeters / 1000.0)
                                localized(isArabic, "كل $km كيلومتر", "Every $km km")
                            }
                        }
                        AccessibleDropdownSelector(
                            label = localized(isArabic, "مسافة إرسال تحديث SMS تلقائياً", "Distance-Based SMS Trigger"),
                            selectedLabel = selectedDistanceStepLabel,
                            options = smsDistanceOptions,
                            isSelected = { it == preferences.smsDistanceStepMeters },
                            onSelect = { meters, _ -> onUpdateSmsDistanceStepMeters(meters) }
                        )

                        if (preferences.smsDistanceStepMeters > 0) {
                            SettingsNumericStepper(
                                isArabic = isArabic,
                                title = localized(isArabic, "تخصيص مسافة إرسال SMS", "Custom SMS Distance Step"),
                                valueText = selectedDistanceStepLabel,
                                canDecrease = preferences.smsDistanceStepMeters > 500,
                                canIncrease = preferences.smsDistanceStepMeters < 20_000,
                                onDecrease = {
                                    onUpdateSmsDistanceStepMeters((preferences.smsDistanceStepMeters - 500).coerceAtLeast(500))
                                },
                                onIncrease = {
                                    onUpdateSmsDistanceStepMeters((preferences.smsDistanceStepMeters + 500).coerceAtMost(20_000))
                                }
                            )
                        }

                        val smsEtaShiftOptions = listOf(
                            0 to localized(isArabic, "متوقف", "Off"),
                            3 to localized(isArabic, "عند تغيّر الموعد بـ 3 دقائق فأكثر", "When arrival shifts by 3+ min"),
                            5 to localized(isArabic, "عند تغيّر الموعد بـ 5 دقائق فأكثر", "When arrival shifts by 5+ min"),
                            10 to localized(isArabic, "عند تغيّر الموعد بـ 10 دقائق فأكثر", "When arrival shifts by 10+ min"),
                            15 to localized(isArabic, "عند تغيّر الموعد بـ 15 دقيقة فأكثر", "When arrival shifts by 15+ min")
                        )
                        val selectedEtaShiftLabel = when (preferences.smsEtaChangeThresholdMinutes) {
                            0 -> localized(isArabic, "متوقف", "Off")
                            else -> localized(
                                isArabic,
                                "عند تغيّر الموعد بـ ${AnnouncementFormatter.formatMinutesArabic(preferences.smsEtaChangeThresholdMinutes)} فأكثر",
                                "When arrival shifts by ${preferences.smsEtaChangeThresholdMinutes}+ min"
                            )
                        }
                        AccessibleDropdownSelector(
                            label = localized(isArabic, "رسالة فورية عند تغيّر موعد الوصول (الساعة)", "Instant SMS on Arrival-Time Shift"),
                            selectedLabel = selectedEtaShiftLabel,
                            options = smsEtaShiftOptions,
                            isSelected = { it == preferences.smsEtaChangeThresholdMinutes },
                            onSelect = { min, _ -> onUpdateSmsEtaChangeThresholdMinutes(min) }
                        )

                        SettingsToggleCard(
                            isArabic = isArabic,
                            title = localized(isArabic, "إرسال SMS عند بدء الرحلة والوصول وتغيّر الحالة", "Send SMS on Start, Arrival & Status Changes"),
                            subtitle = localized(
                                isArabic,
                                "يرسل رسالة عند بدء الرحلة، الاقتراب، التأخير، وتأكيد الوصول للمكان المحدد تلقائياً.",
                                "Automatically sends SMS on trip start, approaching, traffic delay, and confirmed arrival at destination."
                            ),
                            checked = preferences.smsOnStatusChange,
                            onToggle = { onUpdateSmsOnStatusChange(!preferences.smsOnStatusChange) }
                        )

                        AccessibleSectionHeader(
                            title = localized(isArabic, "تنبيهات الزحام وحوادث وتوقف الطريق", "Traffic Congestion & Road Incident Alerts")
                        )

                        SettingsToggleCard(
                            isArabic = isArabic,
                            title = localized(isArabic, "تفعيل تنبيه التأخير والزحام المروري", "Enable Traffic & Road Delay Alerts"),
                            subtitle = localized(
                                isArabic,
                                "يرصد التوقف المطوّل على الطريق أو زيادة الوقت المتوقع للوصول وينبهك صوتياً (ويُبلغ جهة الاتصال بـ SMS عند التفعيل).",
                                "Detects prolonged road standstills, traffic jams, or ETA delays and speaks an alert (and notifies your SMS contact if enabled)."
                            ),
                            checked = preferences.trafficDelayAlertsEnabled,
                            onToggle = { onUpdateTrafficDelayAlertsEnabled(!preferences.trafficDelayAlertsEnabled) }
                        )

                        if (preferences.trafficDelayAlertsEnabled) {
                            val delayThresholdOptions = listOf(3, 4, 5, 8, 10).map { min ->
                                min to localized(
                                    isArabic,
                                    "عند تأخير ${AnnouncementFormatter.formatMinutesArabic(min)} فأكثر",
                                    "When delayed by $min+ minutes"
                                )
                            }
                            AccessibleDropdownSelector(
                                label = localized(isArabic, "حساسية تنبيه التأخير", "Delay Alert Sensitivity"),
                                selectedLabel = localized(
                                    isArabic,
                                    "عند تأخير ${AnnouncementFormatter.formatMinutesArabic(preferences.trafficDelayThresholdMinutes)} فأكثر",
                                    "When delayed by ${preferences.trafficDelayThresholdMinutes}+ minutes"
                                ),
                                options = delayThresholdOptions,
                                isSelected = { it == preferences.trafficDelayThresholdMinutes },
                                onSelect = { min, _ -> onUpdateTrafficDelayThresholdMinutes(min) }
                            )
                        }
                    }

                    // SECTION 7: البطارية والتحديثات وحول التطبيق (BATTERY, IN-APP UPDATER, PERMISSIONS & ABOUT)
                    SettingsSection.SYSTEM_ABOUT -> {
                        val hasBuiltInGitHubFeed = BuildConfig.DEFAULT_UPDATE_FEED_URL.isNotBlank()
                        var draftManifestUrl by remember(preferences.updateManifestUrl) {
                            mutableStateOf(preferences.updateManifestUrl)
                        }
                        var showCustomUrlEditor by rememberSaveable {
                            mutableStateOf(!hasBuiltInGitHubFeed || preferences.updateManifestUrl.isNotBlank())
                        }

                        AccessibleSectionHeader(
                            title = localized(isArabic, "التحقق من التحديثات والتثبيت من داخل التطبيق", "In-App Updates & Installer")
                        )
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(14.dp)
                            ) {
                                Text(
                                    text = localized(
                                        isArabic,
                                        "الإصدار المثبّت حالياً: ${BuildConfig.VERSION_NAME} (رقم البناء ${BuildConfig.VERSION_CODE})",
                                        "Installed version: v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})"
                                    ),
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = if (hasBuiltInGitHubFeed && preferences.updateManifestUrl.isBlank()) {
                                        localized(
                                            isArabic,
                                            "التحديث التلقائي مرتبط مباشرةً بـ GitHub. اضغط «التحقق من التحديثات الآن» لتحميل وتثبيت أحدث إصدار من داخل التطبيق بدون إدخال أي روابط.",
                                            "Automatic updates are connected directly to GitHub. Tap 'Check for Updates Now' to download and install the latest release without entering any links."
                                        )
                                    } else {
                                        localized(
                                            isArabic,
                                            "يتحقق التطبيق تلقائياً من آخر إصدار (GitHub Releases أو JSON أو APK مباشر) ويحمله ويثبته من داخل التطبيق.",
                                            "Checks GitHub Releases, a JSON manifest, or a direct APK link to download and install updates right inside the app."
                                        )
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                AccessiblePrimaryButton(
                                    text = when (appUpdateState) {
                                        is AppUpdateState.Checking -> localized(isArabic, "جارٍ التحقق من التحديثات...", "Checking for Updates...")
                                        else -> localized(isArabic, "التحقق من التحديثات الآن", "Check for Updates Now")
                                    },
                                    icon = Icons.Default.SystemUpdate,
                                    enabled = appUpdateState !is AppUpdateState.Checking && appUpdateState !is AppUpdateState.Downloading,
                                    onClick = {
                                        val feedToCheck = if (showCustomUrlEditor) {
                                            onUpdateManifestUrl(draftManifestUrl)
                                            draftManifestUrl
                                        } else {
                                            preferences.updateManifestUrl
                                        }
                                        onCheckForUpdates(feedToCheck)
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 56.dp)
                                )

                                if (hasBuiltInGitHubFeed) {
                                    TextButton(
                                        onClick = {
                                            if (showCustomUrlEditor) {
                                                draftManifestUrl = ""
                                                onUpdateManifestUrl("")
                                                showCustomUrlEditor = false
                                            } else {
                                                showCustomUrlEditor = true
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = if (showCustomUrlEditor) {
                                                localized(isArabic, "العودة للتحديث التلقائي من GitHub (بدون روابط)", "Switch Back to Automatic GitHub Updates")
                                            } else {
                                                localized(isArabic, "تخصيص رابط تحديثات آخر (اختياري)", "Use Custom Update URL (Optional)")
                                            }
                                        )
                                    }
                                }

                                if (showCustomUrlEditor) {
                                    OutlinedTextField(
                                        value = draftManifestUrl,
                                        onValueChange = { draftManifestUrl = it },
                                        singleLine = true,
                                        label = {
                                            Text(localized(isArabic, "رابط التحديثات المخصص (اتركه فارغاً لـ GitHub)", "Custom Update URL (Leave blank for GitHub)"))
                                        },
                                        trailingIcon = {
                                            IconButton(
                                                onClick = {
                                                    val clip = clipboardManager.getText()?.text?.trim().orEmpty()
                                                    if (clip.isNotBlank()) {
                                                        draftManifestUrl = clip
                                                        onUpdateManifestUrl(clip)
                                                    }
                                                },
                                                modifier = Modifier.semantics {
                                                    contentDescription = localized(isArabic, "لصق رابط", "Paste URL")
                                                }
                                            ) {
                                                Icon(imageVector = Icons.Default.ContentPaste, contentDescription = null)
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }

                                when (val st = appUpdateState) {
                                    is AppUpdateState.Checking -> {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Text(localized(isArabic, "جارٍ الاتصال بخادم التحديثات...", "Contacting update feed..."))
                                        }
                                    }
                                    is AppUpdateState.UpToDate -> {
                                        Text(
                                            text = localized(
                                                isArabic,
                                                "أنت تستخدم أحدث إصدار حالياً (${st.currentVersionName}).",
                                                "You are on the latest version (v${st.currentVersionName})."
                                            ),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                    }
                                    is AppUpdateState.UpdateAvailable -> {
                                        Card(
                                            shape = RoundedCornerShape(12.dp),
                                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(
                                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                                modifier = Modifier.padding(12.dp)
                                            ) {
                                                Text(
                                                    text = localized(
                                                        isArabic,
                                                        "يتوفر تحديث جديد: ${st.release.versionName}",
                                                        "New Update Available: ${st.release.versionName}"
                                                    ),
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                                )
                                                val notes = if (isArabic) st.release.changelogAr else st.release.changelogEn
                                                if (notes.isNotBlank()) {
                                                    Text(
                                                        text = notes,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                                    )
                                                }
                                                AccessiblePrimaryButton(
                                                    text = localized(isArabic, "تحميل وتثبيت التحديث الآن", "Download & Install Now"),
                                                    icon = Icons.Default.Download,
                                                    onClick = { onDownloadUpdate(st.release) },
                                                    modifier = Modifier.defaultMinSize(minHeight = 54.dp)
                                                )
                                            }
                                        }
                                    }
                                    is AppUpdateState.Downloading -> {
                                        val mbDone = String.format(Locale.US, "%.1f", st.downloadedBytes / (1024.0 * 1024.0))
                                        val progressLabel = if (st.progressPercent >= 0) {
                                            localized(isArabic, "جارٍ التحميل: ${st.progressPercent}% ($mbDone ميجابايت)", "Downloading: ${st.progressPercent}% ($mbDone MB)")
                                        } else {
                                            localized(isArabic, "جارٍ التحميل ($mbDone ميجابايت)...", "Downloading ($mbDone MB)...")
                                        }
                                        Text(text = progressLabel, style = MaterialTheme.typography.bodyLarge)
                                        if (st.progressPercent >= 0) {
                                            LinearProgressIndicator(
                                                progress = { st.progressPercent / 100f },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        } else {
                                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                        }
                                    }
                                    is AppUpdateState.ReadyToInstall -> {
                                        Text(
                                            text = localized(
                                                isArabic,
                                                "تم تجهيز التحديث (${st.release.versionName}) بنجاح.",
                                                "Update (${st.release.versionName}) is ready to install."
                                            ),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        AccessiblePrimaryButton(
                                            text = localized(isArabic, "تثبيت التحديث الآن", "Install Update Now"),
                                            icon = Icons.Default.InstallMobile,
                                            onClick = {
                                                val started = onInstallPreparedApk(st.apkFile)
                                                if (!started) {
                                                    scope.launch {
                                                        snackbarHostState.showSnackbar(
                                                            localized(
                                                                isArabic,
                                                                "يرجى تفعيل خيار «السماح بتثبيت التطبيقات من هذا المصدر» ثم اضغط تثبيت الآن مرة أخرى.",
                                                                "Please allow installing apps from this source, then tap Install Update Now again."
                                                            )
                                                        )
                                                    }
                                                }
                                            },
                                            modifier = Modifier.defaultMinSize(minHeight = 56.dp)
                                        )
                                    }
                                    is AppUpdateState.Error -> {
                                        Text(
                                            text = st.message,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                    AppUpdateState.Idle -> Unit
                                }

                                OutlinedButton(
                                    onClick = {
                                        onResetUpdateState()
                                        localApkPickerLauncher.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 52.dp)
                                ) {
                                    Icon(imageVector = Icons.Default.InstallMobile, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = localized(isArabic, "تثبيت تحديث من ملف APK على جهازي", "Install Update from Local APK File"),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                        }

                        AccessibleSectionHeader(
                            title = localized(isArabic, "استقرار العمل في الخلفية والبطارية", "Background Reliability & Battery")
                        )
                        BatteryOptimizationGuidanceCard(
                            isArabic = isArabic,
                            isUnrestricted = isIgnoringBatteryOpt,
                            onOpenBatterySettings = {
                                openBatteryOptimizationSettings(context)
                                isIgnoringBatteryOpt = checkIgnoringBatteryOptimizations(context)
                            }
                        )

                        OutlinedButton(
                            onClick = { openAppPermissionsSettings(context) },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 56.dp)
                        ) {
                            Icon(imageVector = Icons.Default.Security, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = localized(isArabic, "فتح أذونات التطبيق (الموقع والرسائل والخلفية)", "Open App Permissions (Location, SMS & Background)"),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        AccessibleSectionHeader(
                            title = localized(isArabic, "عن التطبيق", "About")
                        )
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics(mergeDescendants = true) {}
                        ) {
                            Row(
                                verticalAlignment = Alignment.Top,
                                modifier = Modifier.padding(16.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = localized(
                                            isArabic,
                                            "رفيق المحطة — الإصدار ${BuildConfig.VERSION_NAME}",
                                            "Rafiq Al-Mahatta — v${BuildConfig.VERSION_NAME}"
                                        ),
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = localized(
                                            isArabic,
                                            "تنبيه صوتي ذكي قبل وصولك لمحطتك، تحديد «أين أنا» و«المعالم القريبة»، رسائل SMS تلقائية بالموقع والوصول، تنبيهات الزحام وحوادث الطريق، وتحديثات مباشرة من داخل التطبيق.",
                                            "Accessible proximity voice alerts, Where Am I & Nearby Landmarks, automated SMS location/ETA sharing, traffic/incident delay alerts, and in-app updates."
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }

    if (showClearHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showClearHistoryDialog = false },
            title = {
                Text(
                    text = localized(isArabic, "مسح سجل الرحلات", "Clear Trip History"),
                    style = MaterialTheme.typography.headlineSmall
                )
            },
            text = {
                Text(
                    text = localized(
                        isArabic,
                        "هل تريد بالتأكيد مسح جميع الرحلات المسجلة؟ لن تتأثر الأماكن المفضلة.",
                        "Are you sure you want to clear all recorded trips? Your saved favorites will not be affected."
                    ),
                    style = MaterialTheme.typography.bodyLarge
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearHistory()
                        showClearHistoryDialog = false
                    }
                ) {
                    Text(
                        text = localized(isArabic, "مسح", "Clear"),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryDialog = false }) {
                    Text(localized(isArabic, "إلغاء", "Cancel"))
                }
            }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    icon: ImageVector,
    title: String,
    summary: String,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 76.dp)
            .semantics(mergeDescendants = true) {}
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SettingsToggleCard(
    isArabic: Boolean,
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: () -> Unit
) {
    Card(
        onClick = onToggle,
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
            Switch(checked = checked, onCheckedChange = null)
        }
    }
}

@Composable
private fun SettingsNumericStepper(
    isArabic: Boolean,
    title: String,
    valueText: String,
    canDecrease: Boolean,
    canIncrease: Boolean,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit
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
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalIconButton(
                    onClick = onDecrease,
                    enabled = canDecrease,
                    modifier = Modifier
                        .size(52.dp)
                        .semantics {
                            contentDescription = localized(isArabic, "تقليل", "Decrease")
                        }
                ) {
                    Icon(imageVector = Icons.Default.Remove, contentDescription = null)
                }
                FilledTonalIconButton(
                    onClick = onIncrease,
                    enabled = canIncrease,
                    modifier = Modifier
                        .size(52.dp)
                        .semantics {
                            contentDescription = localized(isArabic, "زيادة", "Increase")
                        }
                ) {
                    Icon(imageVector = Icons.Default.Add, contentDescription = null)
                }
            }
        }
    }
}

@Composable
private fun RepeatCountStepper(
    isArabic: Boolean,
    repeatCount: Int,
    onChange: (Int) -> Unit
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
                Text(
                    text = localized(isArabic, "تخصيص عدد مرات التكرار", "Custom Repeat Count"),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = localized(isArabic, "$repeatCount مرات لكل تنبيه", "$repeatCount times per alert"),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalIconButton(
                    onClick = { onChange((repeatCount - 1).coerceAtLeast(1)) },
                    enabled = repeatCount > 1,
                    modifier = Modifier
                        .size(52.dp)
                        .semantics {
                            contentDescription = localized(isArabic, "تقليل", "Decrease")
                        }
                ) {
                    Icon(imageVector = Icons.Default.Remove, contentDescription = null)
                }
                FilledTonalIconButton(
                    onClick = { onChange((repeatCount + 1).coerceAtMost(10)) },
                    enabled = repeatCount < 10,
                    modifier = Modifier
                        .size(52.dp)
                        .semantics {
                            contentDescription = localized(isArabic, "زيادة", "Increase")
                        }
                ) {
                    Icon(imageVector = Icons.Default.Add, contentDescription = null)
                }
            }
        }
    }
}

@Composable
private fun BatteryOptimizationGuidanceCard(
    isArabic: Boolean,
    isUnrestricted: Boolean,
    onOpenBatterySettings: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isUnrestricted) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.primaryContainer
            }
        ),
        border = BorderStroke(
            1.5.dp,
            if (isUnrestricted) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (isUnrestricted) Icons.Default.BatteryChargingFull else Icons.Default.BatteryAlert,
                    contentDescription = null,
                    tint = if (isUnrestricted) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    }
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = if (isUnrestricted) {
                        localized(isArabic, "استخدام البطارية غير مقيد (مثالي)", "Unrestricted Battery Enabled (Recommended)")
                    } else {
                        localized(isArabic, "يُنصح باستثناء التطبيق من توفير البطارية", "Allow Unrestricted Background Location")
                    },
                    style = MaterialTheme.typography.titleMedium
                )
            }
            Text(
                text = localized(
                    isArabic,
                    "قد توقف بعض هواتف أندرويد تتبع الموقع أو تؤخر التنبيه الصوتي عند إغلاق الشاشة لتوفير البطارية. اختيار «غير مقيد / Unrestricted» يضمن صدور التنبيه في وقته الدقيق قبل محطتك.",
                    "Some Android devices throttle GPS or delay voice alerts when the screen turns off. Setting Battery to 'Unrestricted' ensures your station alert always fires on time."
                ),
                style = MaterialTheme.typography.bodyMedium
            )
            OutlinedButton(
                onClick = onOpenBatterySettings,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 54.dp)
            ) {
                Text(
                    text = localized(isArabic, "فتح إعدادات البطارية للتطبيق", "Open Battery Optimization Settings"),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

private fun resolveUriDisplayName(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
    }.getOrNull()
}

private fun resolveContactFromUri(context: Context, uri: Uri): Pair<String, String>? {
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

private fun checkIgnoringBatteryOptimizations(context: Context): Boolean {
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
    return pm.isIgnoringBatteryOptimizations(context.packageName)
}

private fun openBatteryOptimizationSettings(context: Context) {
    val directIntent = Intent(
        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
        Uri.parse("package:${context.packageName}")
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    runCatching {
        context.startActivity(directIntent)
    }.onFailure {
        val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(fallback) }
    }
}

private fun openAppPermissionsSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null)
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}
