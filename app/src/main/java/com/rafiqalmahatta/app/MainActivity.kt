package com.rafiqalmahatta.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.rafiqalmahatta.app.domain.engine.AnnouncementFormatter
import com.rafiqalmahatta.app.domain.model.ThemeMode
import com.rafiqalmahatta.app.ui.accessibility.TalkBackEventAnnouncer
import com.rafiqalmahatta.app.ui.accessibility.localized
import com.rafiqalmahatta.app.ui.active.ActiveTripScreen
import com.rafiqalmahatta.app.ui.favorites.FavoritesScreen
import com.rafiqalmahatta.app.ui.home.SearchHomeScreen
import com.rafiqalmahatta.app.ui.settings.SettingsScreen
import com.rafiqalmahatta.app.ui.setup.TripSetupScreen
import com.rafiqalmahatta.app.ui.theme.RafiqAlMahattaTheme
import com.rafiqalmahatta.app.ui.viewmodel.MainViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.atomic.AtomicLong

private object Routes {
    const val SEARCH = "search"
    const val FAVORITES = "favorites"
    const val SETTINGS = "settings"
    const val SETUP = "setup"
    const val ACTIVE = "active"
}

private data class IncomingSharePayload(
    val eventId: Long,
    val rawText: String,
    val subject: String? = null
)

class MainActivity : ComponentActivity() {

    private val shareEventCounter = AtomicLong(0L)
    private val incomingShareFlow = MutableStateFlow<IncomingSharePayload?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleShareOrLocationIntent(intent)

        val container = (application as RafiqApplication).container
        setContent {
            val vm: MainViewModel = viewModel(factory = MainViewModel.Factory(container))
            val preferences by vm.preferences.collectAsStateWithLifecycle()
            val incomingShare by incomingShareFlow.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val isDarkTheme = when (preferences.themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> systemDark
            }

            RafiqAlMahattaTheme(darkTheme = isDarkTheme) {
                RafiqApp(
                    viewModel = vm,
                    isDarkTheme = isDarkTheme,
                    incomingShare = incomingShare,
                    onConsumeIncomingShare = { incomingShareFlow.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareOrLocationIntent(intent)
    }

    private fun handleShareOrLocationIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()
                val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim()
                val textPayload = sharedText?.takeIf { it.isNotBlank() } ?: subject?.takeIf { it.isNotBlank() }
                if (!textPayload.isNullOrBlank()) {
                    incomingShareFlow.value = IncomingSharePayload(
                        eventId = shareEventCounter.incrementAndGet(),
                        rawText = textPayload,
                        subject = subject
                    )
                }
            }
            Intent.ACTION_VIEW -> {
                val dataUri = intent.dataString?.trim()
                if (!dataUri.isNullOrBlank()) {
                    incomingShareFlow.value = IncomingSharePayload(
                        eventId = shareEventCounter.incrementAndGet(),
                        rawText = dataUri
                    )
                }
            }
        }
    }
}

@Composable
private fun RafiqApp(
    viewModel: MainViewModel,
    isDarkTheme: Boolean,
    incomingShare: IncomingSharePayload?,
    onConsumeIncomingShare: () -> Unit
) {
    val context = LocalContext.current
    val navController = rememberNavController()

    val savedPlaces by viewModel.savedPlaces.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val availableTtsEngines by viewModel.availableTtsEngines.collectAsStateWithLifecycle()
    val tripState by viewModel.tripState.collectAsStateWithLifecycle()
    val tripHistory by viewModel.tripHistory.collectAsStateWithLifecycle()
    val tripContacts by viewModel.tripContacts.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val isSearching by viewModel.isSearching.collectAsStateWithLifecycle()
    val selectedPlace by viewModel.selectedPlaceForSetup.collectAsStateWithLifecycle()
    val isTestingAudio by viewModel.isTestingAudio.collectAsStateWithLifecycle()
    val isTestingInternalChime by viewModel.isTestingInternalChime.collectAsStateWithLifecycle()
    val whereAmIResult by viewModel.whereAmIResult.collectAsStateWithLifecycle()
    val isLocatingWhereAmI by viewModel.isLocatingWhereAmI.collectAsStateWithLifecycle()
    val whereAmIError by viewModel.whereAmIError.collectAsStateWithLifecycle()
    val nearbyLandmarksResult by viewModel.nearbyLandmarksResult.collectAsStateWithLifecycle()
    val isLocatingNearbyLandmarks by viewModel.isLocatingNearbyLandmarks.collectAsStateWithLifecycle()
    val nearbyLandmarksError by viewModel.nearbyLandmarksError.collectAsStateWithLifecycle()
    val sharedLocationNotice by viewModel.sharedLocationNotice.collectAsStateWithLifecycle()
    val appUpdateState by viewModel.appUpdateState.collectAsStateWithLifecycle()
    val dismissedUpdateVersion by viewModel.dismissedUpdateVersion.collectAsStateWithLifecycle()
    val startupSplashState by viewModel.startupSplashState.collectAsStateWithLifecycle()
    val splashDismissed by viewModel.splashDismissed.collectAsStateWithLifecycle()

    var pendingSettingsSection by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var focusHomeTitleTrigger by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }

    val isArabic = AnnouncementFormatter.isArabic(preferences.language)
    val layoutDirection = if (isArabic) LayoutDirection.Rtl else LayoutDirection.Ltr

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute in listOf(Routes.SEARCH, Routes.FAVORITES, Routes.SETTINGS)

    // Auto-close Active Trip screen strictly once upon verified arrival & return focus to Home heading
    LaunchedEffect(Unit) {
        viewModel.tripAutoClosedEvents.collect { _ ->
            focusHomeTitleTrigger++
            navController.navigate(Routes.SEARCH) {
                popUpTo(Routes.SEARCH) { inclusive = true }
                launchSingleTop = true
            }
        }
    }

    LaunchedEffect(incomingShare?.eventId) {
        val payload = incomingShare ?: return@LaunchedEffect
        viewModel.dismissStartupSplash()
        viewModel.handleIncomingSharedText(payload.rawText, payload.subject)
        onConsumeIncomingShare()
        if (currentRoute != Routes.SEARCH) {
            navController.navigate(Routes.SEARCH) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    TalkBackEventAnnouncer(events = viewModel.accessibilityEvents)

    val baseDensity = LocalDensity.current
    val scaledDensity = Density(
        density = baseDensity.density,
        fontScale = (baseDensity.fontScale * preferences.fontScale).coerceIn(0.85f, 1.85f)
    )

    CompositionLocalProvider(
        LocalLayoutDirection provides layoutDirection,
        LocalDensity provides scaledDensity
    ) {
        if (!splashDismissed && tripState !is com.rafiqalmahatta.app.domain.model.TripState.Active && incomingShare == null) {
            com.rafiqalmahatta.app.ui.branding.StartupSplashUpdateScreen(
                isArabic = isArabic,
                splashState = startupSplashState,
                onContinueToApp = {
                    viewModel.dismissStartupSplash()
                    focusHomeTitleTrigger++
                }
            )
            return@CompositionLocalProvider
        }

        Scaffold(
            bottomBar = {
                if (showBottomBar) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        val tabs = listOf(
                            Triple(Routes.SEARCH, Icons.Default.Search, localized(isArabic, "البحث", "Search")),
                            Triple(Routes.FAVORITES, Icons.Default.Star, localized(isArabic, "المفضلة", "Favorites")),
                            Triple(Routes.SETTINGS, Icons.Default.Settings, localized(isArabic, "الإعدادات", "Settings"))
                        )
                        tabs.forEach { (route, icon, label) ->
                            val selected = currentRoute == route
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(imageVector = icon, contentDescription = null) },
                                label = { Text(text = label, style = MaterialTheme.typography.labelLarge) }
                            )
                        }
                    }
                }
            }
        ) { outerPadding ->
            NavHost(
                navController = navController,
                startDestination = Routes.SEARCH,
                modifier = Modifier.padding(outerPadding)
            ) {
                composable(Routes.SEARCH) {
                    SearchHomeScreen(
                        isArabic = isArabic,
                        isDarkTheme = isDarkTheme,
                        savedPlaces = savedPlaces,
                        searchQuery = searchQuery,
                        searchResults = searchResults,
                        isSearching = isSearching,
                        tripState = tripState,
                        hasLocationPermission = viewModel.hasLocationPermission(),
                        hasFineLocationPermission = viewModel.hasFineLocationPermission(),
                        whereAmIResult = whereAmIResult,
                        isLocatingWhereAmI = isLocatingWhereAmI,
                        whereAmIError = whereAmIError,
                        nearbyLandmarksResult = nearbyLandmarksResult,
                        isLocatingNearbyLandmarks = isLocatingNearbyLandmarks,
                        nearbyLandmarksError = nearbyLandmarksError,
                        sharedLocationNotice = sharedLocationNotice,
                        focusHomeTitleTrigger = focusHomeTitleTrigger,
                        appUpdateState = appUpdateState,
                        updateNotificationsEnabled = preferences.updateNotificationsEnabled,
                        dismissedUpdateVersion = dismissedUpdateVersion,
                        onDownloadUpdate = viewModel::downloadAppUpdate,
                        onInstallPreparedApk = viewModel::installPreparedApk,
                        onDismissUpdateForSession = viewModel::dismissUpdateBannerForSession,
                        onClearSharedLocationNotice = viewModel::clearSharedLocationNotice,
                        onLocateAndSpeakWhereAmI = viewModel::locateAndSpeakWhereAmI,
                        onSaveWhereAmIToFavorites = { viewModel.saveWhereAmIToFavorites() },
                        onLocateAndSpeakNearbyLandmarks = viewModel::locateAndSpeakNearbyLandmarks,
                        onDismissNearbyLandmarks = viewModel::dismissNearbyLandmarks,
                        onSelectNearbyLandmark = { landmark ->
                            viewModel.selectNearbyLandmarkForSetup(landmark)
                            navController.navigate(Routes.SETUP)
                        },
                        onSaveNearbyLandmarkToFavorites = viewModel::saveNearbyLandmarkToFavorites,
                        onSearchQueryChange = viewModel::onSearchQueryChanged,
                        onTriggerImmediateSearch = viewModel::triggerImmediateSearch,
                        onPasteLinkFromClipboard = viewModel::pasteAndSearchFromClipboard,
                        onSelectSavedPlace = { place ->
                            viewModel.selectPlaceForSetup(place)
                            navController.navigate(Routes.SETUP)
                        },
                        onSelectSearchResult = { result ->
                            viewModel.selectSearchResultForSetup(result)
                            navController.navigate(Routes.SETUP)
                        },
                        onSaveSearchResultToFavorites = viewModel::saveSearchResultToFavorites,
                        onCaptureCurrentGps = viewModel::captureCurrentLocationForEditor,
                        onAddManualPlace = viewModel::addSavedPlace,
                        onToggleDarkMode = { viewModel.toggleDarkMode(isDarkTheme) },
                        onOpenActiveTrip = { navController.navigate(Routes.ACTIVE) }
                    )
                }

                composable(Routes.FAVORITES) {
                    FavoritesScreen(
                        isArabic = isArabic,
                        savedPlaces = savedPlaces,
                        onSelectPlace = { place ->
                            viewModel.selectPlaceForSetup(place)
                            navController.navigate(Routes.SETUP)
                        },
                        onToggleFavorite = viewModel::toggleFavorite,
                        onDeletePlace = viewModel::deletePlace,
                        onUpdatePlace = viewModel::updateSavedPlace,
                        onCaptureCurrentGps = viewModel::captureCurrentLocationForEditor,
                        onAddManualPlace = viewModel::addSavedPlace
                    )
                }

                composable(Routes.SETTINGS) {
                    SettingsScreen(
                        isArabic = isArabic,
                        preferences = preferences,
                        availableTtsEngines = availableTtsEngines,
                        tripHistory = tripHistory,
                        tripContacts = tripContacts,
                        initialSectionName = pendingSettingsSection,
                        onConsumeInitialSection = { pendingSettingsSection = null },
                        isTestingAudio = isTestingAudio,
                        isTestingInternalChime = isTestingInternalChime,
                        appUpdateState = appUpdateState,
                        onSelectTtsEngine = viewModel::selectTtsEngine,
                        onRefreshTtsEngines = viewModel::refreshTtsEngines,
                        onUpdateVolumeMode = viewModel::updateVolumeMode,
                        onUpdateCustomVolumePercent = viewModel::updateCustomVolumePercent,
                        onUpdateDangerAlarmEnabled = viewModel::updateDangerAlarmEnabled,
                        onUpdateDangerAlarmSound = viewModel::updateDangerAlarmSound,
                        onTestDangerAlarm = { viewModel.testDangerAlarm() },
                        onUpdateAlertRepeatCount = viewModel::updateAlertRepeatCount,
                        onToggleDefaultExtraAlertMinute = viewModel::toggleDefaultExtraAlertMinute,
                        onUpdateDefaultLeadTimeMinutes = viewModel::updateDefaultLeadTimeMinutes,
                        onUpdateDefaultOfflineRadiusMeters = viewModel::updateDefaultOfflineRadiusMeters,
                        onUpdateKeepScreenOnDuringTrip = viewModel::updateKeepScreenOnDuringTrip,
                        onUpdateAutoStopAfterArrival = viewModel::updateAutoStopAfterArrival,
                        onUpdateFontScale = viewModel::updateFontScale,
                        onUpdateAutoSmsEnabled = viewModel::updateAutoSmsEnabled,
                        onUpdateSmsContact = viewModel::updateSmsContact,
                        onAddOrUpdateTripContact = viewModel::addOrUpdateTripContact,
                        onToggleTripContactEnabled = viewModel::toggleTripContactEnabled,
                        onDeleteTripContact = viewModel::deleteTripContact,
                        onUpdateSmsSendOnTripStart = viewModel::updateSmsSendOnTripStart,
                        onUpdateSmsSendOnQuarterDistance = viewModel::updateSmsSendOnQuarterDistance,
                        onUpdateSmsSendOnHalfDistance = viewModel::updateSmsSendOnHalfDistance,
                        onUpdateSmsSendOnDelay = viewModel::updateSmsSendOnDelay,
                        onUpdateSmsSendOnArrival = viewModel::updateSmsSendOnArrival,
                        onUpdateTripStartSoundEnabled = viewModel::updateTripStartSoundEnabled,
                        onUpdateStageVoiceAnnouncementsEnabled = viewModel::updateStageVoiceAnnouncementsEnabled,
                        onUpdateEffectsVolumePercent = viewModel::updateEffectsVolumePercent,
                        onPreviewTripStartSound = viewModel::previewTripStartSoundEffect,
                        onUpdateSmsDistanceStepMeters = viewModel::updateSmsDistanceStepMeters,
                        onUpdateSmsEtaChangeThresholdMinutes = viewModel::updateSmsEtaChangeThresholdMinutes,
                        onUpdateSmsOnStatusChange = viewModel::updateSmsOnStatusChange,
                        onSendTestSms = viewModel::sendTestSms,
                        onUpdateTrafficDelayAlertsEnabled = viewModel::updateTrafficDelayAlertsEnabled,
                        onUpdateTrafficDelayThresholdMinutes = viewModel::updateTrafficDelayThresholdMinutes,
                        onUpdateAutoCheckUpdatesOnLaunch = viewModel::updateAutoCheckUpdatesOnLaunch,
                        onUpdateAutoDownloadUpdates = viewModel::updateAutoDownloadUpdates,
                        onUpdateUpdateNotificationsEnabled = viewModel::updateUpdateNotificationsEnabled,
                        onUpdateManifestUrl = viewModel::updateUpdateManifestUrl,
                        onCheckForUpdates = viewModel::checkForAppUpdates,
                        onDownloadUpdate = viewModel::downloadAppUpdate,
                        onInstallPreparedApk = viewModel::installPreparedApk,
                        onInstallLocalApkUri = viewModel::installLocalApkUri,
                        onResetUpdateState = viewModel::resetAppUpdateState,
                        onExportBackupJson = viewModel::exportBackupJson,
                        onImportBackupJson = viewModel::importBackupJson,
                        onUpdateLanguage = viewModel::updateLanguage,
                        onUpdateThemeMode = viewModel::updateThemeMode,
                        onUpdatePeriodicDefaults = viewModel::updatePeriodicAnnouncementDefaults,
                        onUpdateAudioChannel = viewModel::updateAudioChannel,
                        onUpdateAlertSound = viewModel::updateAlertSound,
                        onSelectCustomAudioFile = viewModel::setCustomDeviceAudio,
                        onUpdateVibrationPattern = viewModel::updateVibrationPattern,
                        onUpdateTtsRate = viewModel::updateTtsSpeechRate,
                        onUpdateTtsPitch = viewModel::updateTtsPitch,
                        onTestInternalSound = { viewModel.testInternalSoundOnly() },
                        onTestVoice = { viewModel.testVoiceAlert() },
                        onRepeatHistoryTrip = { entry ->
                            viewModel.selectHistoryEntryForSetup(entry)
                            navController.navigate(Routes.SETUP)
                        },
                        onClearHistory = viewModel::clearTripHistory
                    )
                }

                composable(Routes.SETUP) {
                    val place = selectedPlace
                    if (place == null) {
                        navController.popBackStack()
                    } else {
                        TripSetupScreen(
                            isArabic = isArabic,
                            place = place,
                            defaultPreferences = preferences,
                            isTripAlreadyActive = tripState is com.rafiqalmahatta.app.domain.model.TripState.Active,
                            enabledContactsCount = tripContacts.count { it.isEnabled && it.phoneNumber.isNotBlank() },
                            isTestingAudio = isTestingAudio,
                            isTestingInternalChime = isTestingInternalChime,
                            onTestInternalChime = { channel ->
                                viewModel.testInternalSoundOnly(channelOverride = channel)
                            },
                            onTestDangerAlarm = { channel ->
                                viewModel.testDangerAlarm(channelOverride = channel)
                            },
                            onTestFullVoiceAlert = { channel, vibration ->
                                viewModel.testVoiceAlert(
                                    channelOverride = channel,
                                    vibrationOverride = vibration
                                )
                            },
                            onNavigateBack = { navController.popBackStack() },
                            onStartTripConfirmed = { config ->
                                if (viewModel.startTrip(context, config)) {
                                    navController.navigate(Routes.ACTIVE) {
                                        popUpTo(Routes.SEARCH)
                                    }
                                }
                            }
                        )
                    }
                }

                composable(Routes.ACTIVE) {
                    ActiveTripScreen(
                        isArabic = isArabic,
                        tripState = tripState,
                        tripContacts = tripContacts,
                        isReadingAloud = isTestingAudio,
                        keepScreenOn = preferences.keepScreenOnDuringTrip,
                        onPauseTrip = { viewModel.pauseTrip(context) },
                        onResumeTrip = { viewModel.resumeTrip(context) },
                        onAddOrUpdateContact = viewModel::addOrUpdateTripContact,
                        onToggleContactEnabled = viewModel::toggleTripContactEnabled,
                        onDeleteContact = viewModel::deleteTripContact,
                        onOpenAlertSettings = {
                            pendingSettingsSection = "SMS_TRAFFIC"
                            navController.navigate(Routes.SETTINGS) {
                                launchSingleTop = true
                            }
                        },
                        onReadStatusAloud = viewModel::readActiveTripStatusAloud,
                        onSilenceCurrentAlert = { viewModel.silenceActiveAlert(context) },
                        onUpdatePeriodicAnnouncement = { enabled, interval ->
                            viewModel.setActiveTripPeriodicAnnouncement(context, enabled, interval)
                        },
                        onSendSmsNow = { viewModel.sendActiveTripSmsNow(context) },
                        onOpenSmsComposerFallback = viewModel::openActiveTripSmsComposer,
                        onToggleAutoSms = { enabled -> viewModel.setActiveTripAutoSmsEnabled(context, enabled) },
                        onUpdateSmsContact = { name, phone, enable ->
                            viewModel.updateActiveTripSmsContact(context, name, phone, enable)
                        },
                        onSimulateTrafficDelay = { viewModel.simulateTrafficDelay(context) },
                        onSnooze = { viewModel.snoozeTrip(context) },
                        onStopTrip = {
                            viewModel.stopTrip(context)
                            focusHomeTitleTrigger++
                            navController.navigate(Routes.SEARCH) {
                                popUpTo(Routes.SEARCH) { inclusive = true }
                            }
                        },
                        onToggleOfflineSimulation = { viewModel.toggleOfflineSimulation(context) },
                        onNavigateBack = { navController.navigate(Routes.SEARCH) }
                    )
                }
            }
        }
    }
}
