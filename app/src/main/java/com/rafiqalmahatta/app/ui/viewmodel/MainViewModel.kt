package com.rafiqalmahatta.app.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.rafiqalmahatta.app.di.AppContainer
import com.rafiqalmahatta.app.domain.engine.AnnouncementFormatter
import com.rafiqalmahatta.app.domain.model.AlertAudioChannel
import com.rafiqalmahatta.app.domain.model.AlertPreferences
import com.rafiqalmahatta.app.domain.model.AlertSoundOption
import com.rafiqalmahatta.app.domain.model.AlertStage
import com.rafiqalmahatta.app.domain.model.AppLanguage
import com.rafiqalmahatta.app.domain.model.AppVolumeMode
import com.rafiqalmahatta.app.domain.model.DangerAlarmSound
import com.rafiqalmahatta.app.domain.model.PlaceCategory
import com.rafiqalmahatta.app.domain.model.PlaceSearchResult
import com.rafiqalmahatta.app.domain.model.SavedPlace
import com.rafiqalmahatta.app.domain.model.ThemeMode
import com.rafiqalmahatta.app.domain.model.TripConfig
import com.rafiqalmahatta.app.domain.model.TripHistoryEntry
import com.rafiqalmahatta.app.domain.model.TripState
import com.rafiqalmahatta.app.domain.model.TtsEngineInfo
import com.rafiqalmahatta.app.domain.model.VibrationPatternType
import com.rafiqalmahatta.app.domain.model.WhereAmIResult
import com.rafiqalmahatta.app.service.TripTrackingService
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(
    private val container: AppContainer
) : ViewModel() {

    val savedPlaces: StateFlow<List<SavedPlace>> = container.savedPlaceRepository.savedPlaces
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val preferences: StateFlow<AlertPreferences> = container.alertPreferencesRepository.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AlertPreferences())

    val tripState: StateFlow<TripState> = container.activeTripRepository.tripState

    val tripHistory: StateFlow<List<TripHistoryEntry>> = container.tripHistoryRepository.recentTrips
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val accessibilityEvents: SharedFlow<String> = container.activeTripRepository.accessibilityEvents

    val availableTtsEngines: StateFlow<List<TtsEngineInfo>> = container.alertAudioManager.availableTtsEngines

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchResults = MutableStateFlow<List<PlaceSearchResult>>(emptyList())
    val searchResults: StateFlow<List<PlaceSearchResult>> = _searchResults.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _selectedPlaceForSetup = MutableStateFlow<SavedPlace?>(null)
    val selectedPlaceForSetup: StateFlow<SavedPlace?> = _selectedPlaceForSetup.asStateFlow()

    private val _isTestingAudio = MutableStateFlow(false)
    val isTestingAudio: StateFlow<Boolean> = _isTestingAudio.asStateFlow()

    private val _isTestingInternalChime = MutableStateFlow(false)
    val isTestingInternalChime: StateFlow<Boolean> = _isTestingInternalChime.asStateFlow()

    private val _whereAmIResult = MutableStateFlow<WhereAmIResult?>(null)
    val whereAmIResult: StateFlow<WhereAmIResult?> = _whereAmIResult.asStateFlow()

    private val _isLocatingWhereAmI = MutableStateFlow(false)
    val isLocatingWhereAmI: StateFlow<Boolean> = _isLocatingWhereAmI.asStateFlow()

    private val _whereAmIError = MutableStateFlow<String?>(null)
    val whereAmIError: StateFlow<String?> = _whereAmIError.asStateFlow()

    private val _nearbyLandmarksResult = MutableStateFlow<com.rafiqalmahatta.app.domain.places.NearbyLandmarksResult?>(null)
    val nearbyLandmarksResult: StateFlow<com.rafiqalmahatta.app.domain.places.NearbyLandmarksResult?> = _nearbyLandmarksResult.asStateFlow()

    private val _isLocatingNearbyLandmarks = MutableStateFlow(false)
    val isLocatingNearbyLandmarks: StateFlow<Boolean> = _isLocatingNearbyLandmarks.asStateFlow()

    private val _nearbyLandmarksError = MutableStateFlow<String?>(null)
    val nearbyLandmarksError: StateFlow<String?> = _nearbyLandmarksError.asStateFlow()

    private val _sharedLocationNotice = MutableStateFlow<String?>(null)
    val sharedLocationNotice: StateFlow<String?> = _sharedLocationNotice.asStateFlow()

    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            val prefs = container.alertPreferencesRepository.getCurrent()
            container.alertAudioManager.ensureTtsEngine(prefs.ttsEnginePackage)
            container.alertAudioManager.refreshAvailableEngines()
            val effectiveFeed = prefs.updateManifestUrl.trim()
                .ifBlank { com.rafiqalmahatta.app.BuildConfig.DEFAULT_UPDATE_FEED_URL.trim() }
            if (effectiveFeed.isNotBlank()) {
                val arabic = AnnouncementFormatter.isArabic(prefs.language)
                container.appUpdateManager.checkForUpdates(
                    rawFeedUrl = effectiveFeed,
                    isArabic = arabic,
                    silentOnNoUpdateOrError = true
                )
            }
        }
    }

    fun hasLocationPermission(): Boolean = container.deviceLocationFetcher.hasLocationPermission()

    fun hasFineLocationPermission(): Boolean = container.deviceLocationFetcher.hasFineLocationPermission()

    fun refreshTtsEngines() {
        container.alertAudioManager.refreshAvailableEngines()
    }

    fun selectTtsEngine(enginePackage: String?, engineLabel: String? = null) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update { it.copy(ttsEnginePackage = enginePackage) }
            container.alertAudioManager.ensureTtsEngine(enginePackage)

            val prefs = container.alertPreferencesRepository.getCurrent()
            val arabic = AnnouncementFormatter.isArabic(prefs.language)
            val chosenName = engineLabel ?: if (arabic) "محرك النظام الافتراضي" else "System default engine"
            val sample = if (arabic) {
                "تم اختيار محرك النطق: $chosenName. مرحباً بك في رفيق المحطة."
            } else {
                "Selected speech engine: $chosenName. Welcome to Rafiq Al-Mahatta."
            }
            container.activeTripRepository.emitAccessibilityAnnouncement(sample)
            container.alertAudioManager.playProximityAlert(
                message = sample,
                channel = prefs.audioChannel,
                soundOption = prefs.alertSound,
                language = prefs.language,
                speechRate = prefs.ttsSpeechRate,
                pitch = prefs.ttsPitch,
                playChimeFirst = false,
                ttsEnginePackage = enginePackage,
                volumeMode = prefs.volumeMode,
                customVolumePercent = prefs.customVolumePercent
            )
        }
    }

    fun updateAlertRepeatCount(repeatCount: Int) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update {
                it.copy(alertRepeatCount = repeatCount.coerceIn(0, 10))
            }
        }
    }

    fun toggleDefaultExtraAlertMinute(minute: Int) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update { current ->
                val updated = if (minute in current.extraAlertMinutes) {
                    current.extraAlertMinutes - minute
                } else {
                    (current.extraAlertMinutes + minute).distinct().sortedDescending()
                }
                current.copy(extraAlertMinutes = updated)
            }
        }
    }

    fun updateDangerAlarmEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update { it.copy(dangerAlarmEnabled = enabled) }
            val prefs = container.alertPreferencesRepository.getCurrent()
            val arabic = AnnouncementFormatter.isArabic(prefs.language)
            val msg = if (enabled) {
                if (arabic) "تم تفعيل صوت الخطر لإيقاظ النائم عند الاقتراب النهائي." else "Danger wake-up alarm enabled."
            } else {
                if (arabic) "تم إيقاف صوت الخطر." else "Danger wake-up alarm turned off."
            }
            container.activeTripRepository.emitAccessibilityAnnouncement(msg)
        }
    }

    fun updateDangerAlarmSound(sound: DangerAlarmSound) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update { it.copy(dangerAlarmSound = sound) }
            val prefs = container.alertPreferencesRepository.getCurrent()
            container.alertAudioManager.previewDangerAlarm(
                dangerSound = sound,
                channel = prefs.audioChannel,
                volumeMode = prefs.volumeMode,
                customVolumePercent = prefs.customVolumePercent
            )
        }
    }

    fun testDangerAlarm(
        channelOverride: AlertAudioChannel? = null,
        dangerSoundOverride: DangerAlarmSound? = null
    ) {
        if (_isTestingInternalChime.value || _isTestingAudio.value) return
        viewModelScope.launch {
            _isTestingInternalChime.value = true
            try {
                val prefs = container.alertPreferencesRepository.getCurrent()
                container.hapticManager.vibrateForAlert(AlertStage.FINAL_ALERT, prefs.vibrationPattern)
                container.alertAudioManager.previewDangerAlarm(
                    dangerSound = dangerSoundOverride ?: prefs.dangerAlarmSound,
                    channel = channelOverride ?: prefs.audioChannel,
                    volumeMode = prefs.volumeMode,
                    customVolumePercent = prefs.customVolumePercent
                )
            } finally {
                _isTestingInternalChime.value = false
            }
        }
    }

    fun updateVolumeMode(mode: AppVolumeMode) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update { it.copy(volumeMode = mode) }
            val prefs = container.alertPreferencesRepository.getCurrent()
            val arabic = AnnouncementFormatter.isArabic(prefs.language)
            val msg = when (mode) {
                AppVolumeMode.FOLLOW_SYSTEM -> if (arabic) {
                    "تم ضبط مستوى صوت التطبيق ليتبع مستوى صوت النظام."
                } else {
                    "App volume set to follow system volume."
                }
                AppVolumeMode.CUSTOM_APP_VOLUME -> if (arabic) {
                    "تم تفعيل مستوى صوت مخصص للتطبيق بنسبة ${(prefs.customVolumePercent * 100).toInt()} بالمئة."
                } else {
                    "Custom app volume enabled at ${(prefs.customVolumePercent * 100).toInt()} percent."
                }
            }
            container.activeTripRepository.emitAccessibilityAnnouncement(msg)
        }
    }

    fun updateCustomVolumePercent(percent: Float) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update {
                it.copy(customVolumePercent = percent.coerceIn(0.10f, 1.0f))
            }
        }
    }

    fun locateAndSpeakWhereAmI() {
        if (_isLocatingWhereAmI.value) return
        viewModelScope.launch {
            _isLocatingWhereAmI.value = true
            _whereAmIError.value = null
            try {
                val prefs = container.alertPreferencesRepository.getCurrent()
                val arabic = AnnouncementFormatter.isArabic(prefs.language)

                if (!container.deviceLocationFetcher.isLocationEnabled()) {
                    val err = if (arabic) {
                        "خدمة الموقع (GPS) غير مفعّلة على الجهاز. يرجى تفعيل الموقع من شريط الإعدادات السريعة ثم المحاولة مجدداً."
                    } else {
                        "GPS / Location services are turned off. Please enable Location and try again."
                    }
                    _whereAmIError.value = err
                    container.activeTripRepository.emitAccessibilityAnnouncement(err)
                    return@launch
                }

                val fix = container.deviceLocationFetcher.getCurrentLocationFix()
                if (fix == null) {
                    val err = if (arabic) {
                        "تعذّر تحديد موقعك حالياً. تأكد من تفعيل GPS ومنح إذن الموقع الدقيق."
                    } else {
                        "Could not acquire GPS location. Make sure GPS and precise location permission are enabled."
                    }
                    _whereAmIError.value = err
                    container.activeTripRepository.emitAccessibilityAnnouncement(err)
                    return@launch
                }

                val placeName = container.reverseGeocoderProvider.resolvePlaceName(
                    location = fix.point,
                    language = prefs.language,
                    allowNetwork = true
                )

                val approxOnly = !fix.isPrecisePermissionGranted
                _whereAmIResult.value = WhereAmIResult(
                    placeName = placeName,
                    location = fix.point,
                    resolvedAtMillis = System.currentTimeMillis(),
                    accuracyMeters = fix.accuracyMeters,
                    isApproximateOnly = approxOnly,
                    isStaleFallback = fix.isStaleFallback
                )

                val accuracyHint = when {
                    approxOnly -> if (arabic) {
                        " تنبيه: الإذن الحالي تقريبي فقط، فعّل الموقع الدقيق من إعدادات التطبيق لدقة أفضل."
                    } else {
                        " Note: only approximate location permission is granted."
                    }
                    fix.accuracyMeters != null && fix.accuracyMeters > 80f -> if (arabic) {
                        " دقة الإشارة حالياً حوالي ${fix.accuracyMeters.toInt()} متر."
                    } else {
                        " Signal accuracy is about ${fix.accuracyMeters.toInt()} meters."
                    }
                    else -> ""
                }

                val spoken = if (arabic) {
                    "موقعك الحالي الآن هو: $placeName.$accuracyHint"
                } else {
                    "Your current location is: $placeName.$accuracyHint"
                }
                container.activeTripRepository.emitAccessibilityAnnouncement(spoken)

                container.alertAudioManager.playProximityAlert(
                    message = spoken,
                    channel = prefs.audioChannel,
                    soundOption = prefs.alertSound,
                    language = prefs.language,
                    speechRate = prefs.ttsSpeechRate,
                    pitch = prefs.ttsPitch,
                    playChimeFirst = true,
                    customSoundUri = prefs.customSoundUri,
                    ttsEnginePackage = prefs.ttsEnginePackage,
                    volumeMode = prefs.volumeMode,
                    customVolumePercent = prefs.customVolumePercent
                )
            } finally {
                _isLocatingWhereAmI.value = false
            }
        }
    }

    fun saveWhereAmIToFavorites(customLabel: String? = null) {
        val current = _whereAmIResult.value ?: return
        viewModelScope.launch {
            val prefs = container.alertPreferencesRepository.getCurrent()
            val name = customLabel?.takeIf { it.isNotBlank() } ?: current.placeName
            container.savedPlaceRepository.save(
                SavedPlace(
                    name = name,
                    address = current.placeName,
                    latitude = current.location.latitude,
                    longitude = current.location.longitude,
                    category = PlaceCategory.FAVORITE,
                    defaultLeadTimeMinutes = prefs.defaultLeadTimeMinutes,
                    defaultOfflineRadiusMeters = prefs.offlineRadiusMeters,
                    isFavorite = true,
                    lastUsedAtMillis = System.currentTimeMillis()
                )
            )
            val msg = if (AnnouncementFormatter.isArabic(prefs.language)) {
                "تم حفظ موقعك الحالي ($name) في المفضلة."
            } else {
                "Saved your current location ($name) to favorites."
            }
            container.activeTripRepository.emitAccessibilityAnnouncement(msg)
        }
    }

    fun locateAndSpeakNearbyLandmarks() {
        if (_isLocatingNearbyLandmarks.value) return
        viewModelScope.launch {
            _isLocatingNearbyLandmarks.value = true
            _nearbyLandmarksError.value = null
            try {
                val prefs = container.alertPreferencesRepository.getCurrent()
                val arabic = AnnouncementFormatter.isArabic(prefs.language)

                if (!container.deviceLocationFetcher.isLocationEnabled()) {
                    val err = if (arabic) {
                        "خدمة الموقع (GPS) غير مفعّلة. يرجى تفعيل الموقع ثم المحاولة مجدداً."
                    } else {
                        "GPS / Location services are turned off. Please enable Location and try again."
                    }
                    _nearbyLandmarksError.value = err
                    container.activeTripRepository.emitAccessibilityAnnouncement(err)
                    return@launch
                }

                val fix = container.deviceLocationFetcher.getCurrentLocationFix()
                if (fix == null) {
                    val err = if (arabic) {
                        "تعذّر تحديد موقعك للبحث عن المعالم القريبة. تأكد من تفعيل GPS ومنح إذن الموقع الدقيق."
                    } else {
                        "Could not acquire GPS fix to find nearby landmarks."
                    }
                    _nearbyLandmarksError.value = err
                    container.activeTripRepository.emitAccessibilityAnnouncement(err)
                    return@launch
                }

                val landmarks = container.nearbyLandmarksProvider.findNearbyLandmarks(
                    origin = fix.point,
                    language = prefs.language,
                    allowNetwork = true
                )

                _nearbyLandmarksResult.value = com.rafiqalmahatta.app.domain.places.NearbyLandmarksResult(
                    landmarks = landmarks,
                    origin = fix.point,
                    accuracyMeters = fix.accuracyMeters,
                    isApproximateOnly = !fix.isPrecisePermissionGranted,
                    resolvedAtMillis = System.currentTimeMillis()
                )

                val spoken = com.rafiqalmahatta.app.domain.places.HybridNearbyLandmarksProvider
                    .formatSpokenSummary(landmarks, prefs.language)
                container.activeTripRepository.emitAccessibilityAnnouncement(spoken)

                container.alertAudioManager.playProximityAlert(
                    message = spoken,
                    channel = prefs.audioChannel,
                    soundOption = prefs.alertSound,
                    language = prefs.language,
                    speechRate = prefs.ttsSpeechRate,
                    pitch = prefs.ttsPitch,
                    playChimeFirst = true,
                    customSoundUri = prefs.customSoundUri,
                    ttsEnginePackage = prefs.ttsEnginePackage,
                    volumeMode = prefs.volumeMode,
                    customVolumePercent = prefs.customVolumePercent
                )
            } finally {
                _isLocatingNearbyLandmarks.value = false
            }
        }
    }

    fun dismissNearbyLandmarks() {
        _nearbyLandmarksResult.value = null
        _nearbyLandmarksError.value = null
    }

    fun selectNearbyLandmarkForSetup(landmark: com.rafiqalmahatta.app.domain.places.NearbyLandmark) {
        val prefs = preferences.value
        _selectedPlaceForSetup.value = SavedPlace(
            name = landmark.name,
            address = landmark.typeLabel,
            latitude = landmark.latitude,
            longitude = landmark.longitude,
            category = landmark.category,
            defaultLeadTimeMinutes = prefs.defaultLeadTimeMinutes,
            defaultOfflineRadiusMeters = prefs.offlineRadiusMeters
        )
    }

    fun saveNearbyLandmarkToFavorites(landmark: com.rafiqalmahatta.app.domain.places.NearbyLandmark) {
        viewModelScope.launch {
            val prefs = preferences.value
            val existing = savedPlaces.value.firstOrNull {
                it.name == landmark.name ||
                    (kotlin.math.abs(it.latitude - landmark.latitude) < 0.0004 &&
                        kotlin.math.abs(it.longitude - landmark.longitude) < 0.0004)
            }
            if (existing != null) {
                if (!existing.isFavorite) {
                    container.savedPlaceRepository.toggleFavorite(existing)
                }
            } else {
                container.savedPlaceRepository.save(
                    SavedPlace(
                        name = landmark.name,
                        address = landmark.typeLabel,
                        latitude = landmark.latitude,
                        longitude = landmark.longitude,
                        category = landmark.category,
                        defaultLeadTimeMinutes = prefs.defaultLeadTimeMinutes,
                        defaultOfflineRadiusMeters = prefs.offlineRadiusMeters,
                        isFavorite = true,
                        lastUsedAtMillis = System.currentTimeMillis()
                    )
                )
            }
            val msg = if (AnnouncementFormatter.isArabic(prefs.language)) {
                "تمت إضافة ${landmark.name} إلى المفضلة."
            } else {
                "Added ${landmark.name} to favorites."
            }
            container.activeTripRepository.emitAccessibilityAnnouncement(msg)
        }
    }

    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
        if (query.isBlank()) {
            _sharedLocationNotice.value = null
            _searchResults.value = emptyList()
            _isSearching.value = false
            searchJob?.cancel()
            return
        }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _isSearching.value = true
            delay(300L)
            try {
                _searchResults.value = container.placePickerProvider.searchPlaces(query)
            } finally {
                _isSearching.value = false
            }
        }
    }

    fun triggerImmediateSearch() {
        val query = _searchQuery.value.trim()
        if (query.isBlank()) return
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _isSearching.value = true
            try {
                val results = container.placePickerProvider.searchPlaces(query)
                _searchResults.value = results
                val arabic = AnnouncementFormatter.isArabic(preferences.value.language)
                val msg = if (results.isEmpty()) {
                    if (arabic) "لم يتم العثور على نتائج مطابقة." else "No matching results found."
                } else {
                    if (arabic) {
                        "تم العثور على ${results.size} نتيجة. الأولى: ${results.first().name}."
                    } else {
                        "Found ${results.size} results. First: ${results.first().name}."
                    }
                }
                container.activeTripRepository.emitAccessibilityAnnouncement(msg)
            } finally {
                _isSearching.value = false
            }
        }
    }

    fun clearSharedLocationNotice() {
        _sharedLocationNotice.value = null
    }

    fun pasteAndSearchFromClipboard(clipboardText: String) {
        val trimmed = clipboardText.trim()
        if (trimmed.isBlank()) return
        val arabic = AnnouncementFormatter.isArabic(preferences.value.language)
        _searchQuery.value = trimmed
        _sharedLocationNotice.value = if (arabic) {
            "تم لصق الرابط وجارٍ تحليل الموقع..."
        } else {
            "Pasted link. Resolving location..."
        }
        resolveAndAnnounceLinkOrQuery(trimmed, fromShareSheet = false)
    }

    fun handleIncomingSharedText(rawText: String, subject: String? = null) {
        val combined = buildString {
            val cleanSubject = subject?.trim().orEmpty()
            val cleanBody = rawText.trim()
            if (cleanSubject.isNotBlank() && !cleanBody.contains(cleanSubject, ignoreCase = true)) {
                append(cleanSubject)
                if (cleanBody.isNotBlank()) append('\n')
            }
            append(cleanBody)
        }.trim()

        if (combined.isBlank()) return

        val arabic = AnnouncementFormatter.isArabic(preferences.value.language)
        _searchQuery.value = combined
        _sharedLocationNotice.value = if (arabic) {
            "تم استلام موقع مشترك وجارٍ تحليله..."
        } else {
            "Received shared location. Resolving..."
        }
        container.activeTripRepository.emitAccessibilityAnnouncement(_sharedLocationNotice.value!!)
        resolveAndAnnounceLinkOrQuery(combined, fromShareSheet = true)
    }

    private fun resolveAndAnnounceLinkOrQuery(query: String, fromShareSheet: Boolean) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _isSearching.value = true
            try {
                val results = container.placePickerProvider.searchPlaces(query)
                _searchResults.value = results
                val arabic = AnnouncementFormatter.isArabic(preferences.value.language)
                val notice = if (results.isNotEmpty()) {
                    val topName = results.first().name
                    if (fromShareSheet) {
                        if (arabic) {
                            "تم استلام الموقع المشترك: $topName. اضغط على النتيجة لبدء إعداد الرحلة."
                        } else {
                            "Shared location ready: $topName. Tap the result to set up your trip."
                        }
                    } else {
                        if (arabic) {
                            "تم تحليل الرابط: $topName. اضغط على النتيجة لبدء إعداد الرحلة."
                        } else {
                            "Link resolved: $topName. Tap the result to set up your trip."
                        }
                    }
                } else {
                    if (arabic) {
                        "تعذّر استخراج إحداثيات من الرابط. تأكد من اتصالك بالإنترنت أو جرّب البحث باسم المكان."
                    } else {
                        "Could not extract location from the link. Check internet connection or search by place name."
                    }
                }
                _sharedLocationNotice.value = notice
                container.activeTripRepository.emitAccessibilityAnnouncement(notice)
            } finally {
                _isSearching.value = false
            }
        }
    }

    fun selectPlaceForSetup(place: SavedPlace) {
        _selectedPlaceForSetup.value = place
    }

    fun selectSearchResultForSetup(result: PlaceSearchResult, saveToFavorites: Boolean = false) {
        val prefs = preferences.value
        val place = SavedPlace(
            name = result.name,
            address = result.subtitle,
            latitude = result.latitude,
            longitude = result.longitude,
            category = result.category,
            defaultLeadTimeMinutes = prefs.defaultLeadTimeMinutes,
            defaultOfflineRadiusMeters = prefs.offlineRadiusMeters,
            isFavorite = saveToFavorites
        )
        _selectedPlaceForSetup.value = place
        if (saveToFavorites) {
            viewModelScope.launch {
                val id = container.savedPlaceRepository.save(place)
                _selectedPlaceForSetup.value = place.copy(id = id)
            }
        }
    }

    fun saveSearchResultToFavorites(result: PlaceSearchResult) {
        viewModelScope.launch {
            val prefs = preferences.value
            val existing = savedPlaces.value.firstOrNull {
                it.name == result.name ||
                    (kotlin.math.abs(it.latitude - result.latitude) < 0.0004 &&
                        kotlin.math.abs(it.longitude - result.longitude) < 0.0004)
            }
            if (existing != null) {
                if (!existing.isFavorite) {
                    container.savedPlaceRepository.toggleFavorite(existing)
                }
            } else {
                container.savedPlaceRepository.save(
                    SavedPlace(
                        name = result.name,
                        address = result.subtitle,
                        latitude = result.latitude,
                        longitude = result.longitude,
                        category = result.category,
                        defaultLeadTimeMinutes = prefs.defaultLeadTimeMinutes,
                        defaultOfflineRadiusMeters = prefs.offlineRadiusMeters,
                        isFavorite = true,
                        lastUsedAtMillis = System.currentTimeMillis()
                    )
                )
            }
            val msg = if (AnnouncementFormatter.isArabic(prefs.language)) {
                "تمت إضافة ${result.name} إلى المفضلة."
            } else {
                "Added ${result.name} to favorites."
            }
            container.activeTripRepository.emitAccessibilityAnnouncement(msg)
        }
    }

    fun addSavedPlace(
        name: String,
        address: String,
        latitude: Double,
        longitude: Double,
        category: PlaceCategory,
        leadTimeMinutes: Int,
        isFavorite: Boolean = true
    ) {
        viewModelScope.launch {
            val prefs = preferences.value
            val place = SavedPlace(
                name = name.trim(),
                address = address.trim(),
                latitude = latitude,
                longitude = longitude,
                category = category,
                defaultLeadTimeMinutes = leadTimeMinutes.coerceIn(1, 60),
                defaultOfflineRadiusMeters = prefs.offlineRadiusMeters,
                isFavorite = isFavorite,
                lastUsedAtMillis = System.currentTimeMillis()
            )
            container.savedPlaceRepository.save(place)
            val msg = if (AnnouncementFormatter.isArabic(prefs.language)) {
                if (isFavorite) "تم حفظ ${place.name} في المفضلة." else "تم حفظ ${place.name}."
            } else {
                if (isFavorite) "Saved ${place.name} to favorites." else "Saved ${place.name}."
            }
            container.activeTripRepository.emitAccessibilityAnnouncement(msg)
        }
    }

    fun updateSavedPlace(place: SavedPlace) {
        viewModelScope.launch {
            val prefs = preferences.value
            val sanitized = place.copy(
                name = place.name.trim(),
                address = place.address.trim(),
                defaultLeadTimeMinutes = place.defaultLeadTimeMinutes.coerceIn(1, 60),
                lastUsedAtMillis = System.currentTimeMillis()
            )
            container.savedPlaceRepository.save(sanitized)
            val msg = if (AnnouncementFormatter.isArabic(prefs.language)) {
                "تم تحديث ${sanitized.name}."
            } else {
                "Updated ${sanitized.name}."
            }
            container.activeTripRepository.emitAccessibilityAnnouncement(msg)
        }
    }

    fun selectHistoryEntryForSetup(entry: TripHistoryEntry) {
        val prefs = preferences.value
        val existing = savedPlaces.value.firstOrNull {
            it.name == entry.destinationName ||
                (kotlin.math.abs(it.latitude - entry.destinationLat) < 0.0005 &&
                    kotlin.math.abs(it.longitude - entry.destinationLng) < 0.0005)
        }
        _selectedPlaceForSetup.value = existing ?: SavedPlace(
            name = entry.destinationName,
            address = "",
            latitude = entry.destinationLat,
            longitude = entry.destinationLng,
            category = PlaceCategory.STATION,
            defaultLeadTimeMinutes = prefs.defaultLeadTimeMinutes,
            defaultOfflineRadiusMeters = prefs.offlineRadiusMeters
        )
    }

    suspend fun captureCurrentLocationForEditor(): Pair<com.rafiqalmahatta.app.domain.model.GeoPoint, String>? {
        if (!container.deviceLocationFetcher.hasLocationPermission()) return null
        if (!container.deviceLocationFetcher.isLocationEnabled()) return null
        val fix = container.deviceLocationFetcher.getCurrentLocationFix() ?: return null
        val prefs = container.alertPreferencesRepository.getCurrent()
        val placeName = container.reverseGeocoderProvider.resolvePlaceName(
            location = fix.point,
            language = prefs.language,
            allowNetwork = true
        )
        return fix.point to placeName
    }

    fun updateDefaultLeadTimeMinutes(minutes: Int) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update {
                it.copy(defaultLeadTimeMinutes = minutes.coerceIn(1, 60))
            }
        }
    }

    fun updateDefaultOfflineRadiusMeters(meters: Int) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update {
                it.copy(offlineRadiusMeters = meters.coerceIn(200, 10_000))
            }
        }
    }

    fun updateKeepScreenOnDuringTrip(enabled: Boolean) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update {
                it.copy(keepScreenOnDuringTrip = enabled)
            }
        }
    }

    fun updateAutoStopAfterArrival(enabled: Boolean) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update {
                it.copy(autoStopAfterArrival = enabled)
            }
        }
    }

    suspend fun exportBackupJson(): String {
        val currentPrefs = container.alertPreferencesRepository.getCurrent()
        val currentPlaces = savedPlaces.value
        return com.rafiqalmahatta.app.data.backup.BackupManager.serializeToJson(
            places = currentPlaces,
            preferences = currentPrefs
        )
    }

    suspend fun importBackupJson(json: String): Pair<Boolean, String> {
        val currentPrefs = container.alertPreferencesRepository.getCurrent()
        val arabic = AnnouncementFormatter.isArabic(currentPrefs.language)
        val parsed = com.rafiqalmahatta.app.data.backup.BackupManager.parseFromJson(json, currentPrefs)
            ?: return false to if (arabic) {
                "تعذّر قراءة ملف النسخة الاحتياطية. تأكد أنه ملف JSON صالح من رفيق المحطة."
            } else {
                "Could not read backup file. Make sure it is a valid Rafiq Al-Mahatta JSON backup."
            }

        var importedCount = 0
        val existingPlaces = savedPlaces.value
        for (incoming in parsed.places) {
            val duplicate = existingPlaces.any { ex ->
                ex.name.equals(incoming.name, ignoreCase = true) ||
                    (kotlin.math.abs(ex.latitude - incoming.latitude) < 0.0004 &&
                        kotlin.math.abs(ex.longitude - incoming.longitude) < 0.0004)
            }
            if (!duplicate) {
                container.savedPlaceRepository.save(incoming.copy(id = 0L))
                importedCount++
            }
        }

        parsed.preferences?.let { restoredPrefs ->
            container.alertPreferencesRepository.update { restoredPrefs }
        }

        val summary = if (arabic) {
            "تمت استعادة الإعدادات وإضافة $importedCount مكان جديد بنجاح."
        } else {
            "Restored settings and imported $importedCount new places successfully."
        }
        container.activeTripRepository.emitAccessibilityAnnouncement(summary)
        return true to summary
    }

    fun deletePlace(place: SavedPlace) {
        viewModelScope.launch {
            container.savedPlaceRepository.delete(place)
            val prefs = preferences.value
            val msg = if (AnnouncementFormatter.isArabic(prefs.language)) {
                "تم حذف ${place.name}."
            } else {
                "Deleted ${place.name}."
            }
            container.activeTripRepository.emitAccessibilityAnnouncement(msg)
        }
    }

    fun toggleFavorite(place: SavedPlace) {
        viewModelScope.launch {
            container.savedPlaceRepository.toggleFavorite(place)
            val prefs = preferences.value
            val nowFav = !place.isFavorite
            val msg = if (AnnouncementFormatter.isArabic(prefs.language)) {
                if (nowFav) "تمت إضافة ${place.name} إلى المفضلة." else "تمت إزالة ${place.name} من المفضلة."
            } else {
                if (nowFav) "Added ${place.name} to favorites." else "Removed ${place.name} from favorites."
            }
            container.activeTripRepository.emitAccessibilityAnnouncement(msg)
        }
    }

    fun startTrip(context: Context, config: TripConfig) {
        TripTrackingService.startTrip(context, config)
    }

    fun snoozeTrip(context: Context) {
        TripTrackingService.snoozeTrip(context)
    }

    fun silenceActiveAlert(context: Context) {
        TripTrackingService.silenceCurrentAlert(context)
    }

    fun stopTrip(context: Context) {
        TripTrackingService.stopTrip(context)
    }

    fun toggleOfflineSimulation(context: Context) {
        TripTrackingService.toggleOfflineSimulation(context)
    }

    fun setActiveTripPeriodicAnnouncement(context: Context, enabled: Boolean, intervalMinutes: Int? = null) {
        TripTrackingService.setPeriodicAnnouncement(context, enabled, intervalMinutes)
    }

    fun readActiveTripStatusAloud() {
        val active = (tripState.value as? TripState.Active)?.snapshot ?: return
        if (_isTestingAudio.value) return
        viewModelScope.launch {
            _isTestingAudio.value = true
            try {
                val prefs = container.alertPreferencesRepository.getCurrent()
                val text = AnnouncementFormatter.formatLiveStatusReadout(active, prefs.language)
                container.alertAudioManager.playProximityAlert(
                    message = text,
                    channel = active.config.audioChannel,
                    soundOption = prefs.alertSound,
                    language = prefs.language,
                    speechRate = prefs.ttsSpeechRate,
                    pitch = prefs.ttsPitch,
                    playChimeFirst = true,
                    customSoundUri = prefs.customSoundUri,
                    ttsEnginePackage = prefs.ttsEnginePackage,
                    volumeMode = prefs.volumeMode,
                    customVolumePercent = prefs.customVolumePercent
                )
            } finally {
                _isTestingAudio.value = false
            }
        }
    }

    fun updateLanguage(language: AppLanguage) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update { it.copy(language = language) }
        }
    }

    fun updateThemeMode(themeMode: ThemeMode) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update { it.copy(themeMode = themeMode) }
            val prefs = container.alertPreferencesRepository.getCurrent()
            val arabic = AnnouncementFormatter.isArabic(prefs.language)
            val msg = when (themeMode) {
                ThemeMode.DARK -> if (arabic) "تم تفعيل الوضع الداكن." else "Dark mode enabled."
                ThemeMode.LIGHT -> if (arabic) "تم تفعيل الوضع الفاتح." else "Light mode enabled."
                ThemeMode.SYSTEM -> if (arabic) "تم ضبط المظهر حسب النظام." else "Theme set to follow system."
            }
            container.activeTripRepository.emitAccessibilityAnnouncement(msg)
        }
    }

    fun toggleDarkMode(currentlyDark: Boolean) {
        updateThemeMode(if (currentlyDark) ThemeMode.LIGHT else ThemeMode.DARK)
    }

    fun updatePeriodicAnnouncementDefaults(enabled: Boolean, intervalMinutes: Int? = null) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update { current ->
                current.copy(
                    periodicAnnouncementEnabled = enabled,
                    periodicAnnouncementIntervalMinutes = (intervalMinutes ?: current.periodicAnnouncementIntervalMinutes)
                        .coerceIn(1, 30)
                )
            }
        }
    }

    fun updateAudioChannel(channel: AlertAudioChannel) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update { it.copy(audioChannel = channel) }
        }
    }

    fun updateAlertSound(sound: AlertSoundOption) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update { it.copy(alertSound = sound) }
            val prefs = container.alertPreferencesRepository.getCurrent()
            container.alertAudioManager.previewChime(
                soundOption = sound,
                channel = prefs.audioChannel,
                customSoundUri = prefs.customSoundUri,
                volumeMode = prefs.volumeMode,
                customVolumePercent = prefs.customVolumePercent
            )
        }
    }

    fun setCustomDeviceAudio(uriString: String, displayName: String) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update {
                it.copy(
                    alertSound = AlertSoundOption.CUSTOM_DEVICE_AUDIO,
                    customSoundUri = uriString,
                    customSoundDisplayName = displayName
                )
            }
            val prefs = container.alertPreferencesRepository.getCurrent()
            val msg = if (AnnouncementFormatter.isArabic(prefs.language)) {
                "تم اختيار الصوت المخصص: $displayName."
            } else {
                "Selected custom sound: $displayName."
            }
            container.activeTripRepository.emitAccessibilityAnnouncement(msg)
            container.alertAudioManager.previewChime(
                soundOption = AlertSoundOption.CUSTOM_DEVICE_AUDIO,
                channel = prefs.audioChannel,
                customSoundUri = uriString,
                volumeMode = prefs.volumeMode,
                customVolumePercent = prefs.customVolumePercent
            )
        }
    }

    fun updateVibrationPattern(pattern: VibrationPatternType) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update { it.copy(vibrationPattern = pattern) }
            container.hapticManager.vibrateForAlert(AlertStage.PRIMARY_ALERT, pattern)
        }
    }

    fun updateTtsSpeechRate(rate: Float) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update {
                it.copy(ttsSpeechRate = rate.coerceIn(0.6f, 1.8f))
            }
        }
    }

    fun updateTtsPitch(pitch: Float) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update {
                it.copy(ttsPitch = pitch.coerceIn(0.7f, 1.4f))
            }
        }
    }

    fun testInternalSoundOnly(
        channelOverride: AlertAudioChannel? = null,
        soundOverride: AlertSoundOption? = null
    ) {
        if (_isTestingInternalChime.value || _isTestingAudio.value) return
        viewModelScope.launch {
            _isTestingInternalChime.value = true
            try {
                val prefs = container.alertPreferencesRepository.getCurrent()
                container.alertAudioManager.previewChime(
                    soundOption = soundOverride ?: prefs.alertSound,
                    channel = channelOverride ?: prefs.audioChannel,
                    customSoundUri = prefs.customSoundUri,
                    volumeMode = prefs.volumeMode,
                    customVolumePercent = prefs.customVolumePercent
                )
            } finally {
                _isTestingInternalChime.value = false
            }
        }
    }

    fun testVoiceAlert(
        channelOverride: AlertAudioChannel? = null,
        soundOverride: AlertSoundOption? = null,
        vibrationOverride: VibrationPatternType? = null
    ) {
        if (_isTestingAudio.value || _isTestingInternalChime.value) return
        viewModelScope.launch {
            _isTestingAudio.value = true
            try {
                val prefs = container.alertPreferencesRepository.getCurrent()
                val sampleText = AnnouncementFormatter.formatSampleVoiceTest(prefs.language)
                container.hapticManager.vibrateForAlert(
                    AlertStage.PRIMARY_ALERT,
                    vibrationOverride ?: prefs.vibrationPattern
                )
                container.alertAudioManager.playProximityAlert(
                    message = sampleText,
                    channel = channelOverride ?: prefs.audioChannel,
                    soundOption = soundOverride ?: prefs.alertSound,
                    language = prefs.language,
                    speechRate = prefs.ttsSpeechRate,
                    pitch = prefs.ttsPitch,
                    customSoundUri = prefs.customSoundUri,
                    ttsEnginePackage = prefs.ttsEnginePackage,
                    volumeMode = prefs.volumeMode,
                    customVolumePercent = prefs.customVolumePercent
                )
            } finally {
                _isTestingAudio.value = false
            }
        }
    }

    fun updateAutoSmsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update { it.copy(autoSmsEnabled = enabled) }
        }
    }

    fun updateSmsContact(name: String, phone: String) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update {
                it.copy(
                    smsContactName = name.trim(),
                    smsContactPhone = phone.trim()
                )
            }
        }
    }

    fun updateSmsIntervalMinutes(minutes: Int) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update {
                it.copy(smsIntervalMinutes = minutes.coerceIn(0, 60))
            }
        }
    }

    fun updateSmsDistanceStepMeters(meters: Int) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update {
                it.copy(smsDistanceStepMeters = meters.coerceIn(0, 50_000))
            }
        }
    }

    fun updateSmsEtaChangeThresholdMinutes(minutes: Int) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update {
                it.copy(smsEtaChangeThresholdMinutes = minutes.coerceIn(0, 60))
            }
        }
    }

    fun updateSmsOnStatusChange(enabled: Boolean) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update { it.copy(smsOnStatusChange = enabled) }
        }
    }

    fun updateTrafficDelayAlertsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update { it.copy(trafficDelayAlertsEnabled = enabled) }
        }
    }

    fun updateTrafficDelayThresholdMinutes(minutes: Int) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update {
                it.copy(trafficDelayThresholdMinutes = minutes.coerceIn(2, 20))
            }
        }
    }

    fun hasSmsPermission(): Boolean = container.autoSmsManager.hasSmsPermission()

    fun sendTestSms(): Pair<Boolean, String> {
        val prefs = preferences.value
        val arabic = AnnouncementFormatter.isArabic(prefs.language)
        val phone = prefs.smsContactPhone.trim()
        if (phone.isBlank()) {
            return false to if (arabic) {
                "يرجى إدخال رقم الهاتف أو اختياره من جهات الاتصال أولاً."
            } else {
                "Please enter a phone number or pick one from contacts first."
            }
        }
        val body = com.rafiqalmahatta.app.sms.AutoSmsFormatter.formatTripSms(
            reason = com.rafiqalmahatta.app.sms.SmsUpdateReason.TEST_MESSAGE,
            destinationName = "",
            currentPlaceName = null,
            currentLocation = null,
            estimatedMinutesRemaining = null,
            remainingDistanceMeters = null,
            language = prefs.language
        )
        return when (val result = container.autoSmsManager.sendSms(phone, body)) {
            is com.rafiqalmahatta.app.sms.SmsSendResult.Sent -> {
                val recipient = prefs.smsContactName.ifBlank { phone }
                val simAr = result.usedSimSlot?.let { if (it == 1) " عبر الشريحة الأولى" else " عبر الشريحة $it" }.orEmpty()
                val simEn = result.usedSimSlot?.let { " via SIM $it" }.orEmpty()
                val msg = if (arabic) {
                    "تم إرسال الرسالة التجريبية إلى $recipient$simAr."
                } else {
                    "Test SMS sent directly to $recipient$simEn."
                }
                container.activeTripRepository.emitAccessibilityAnnouncement(msg)
                viewModelScope.launch {
                    container.alertAudioManager.playProximityAlert(
                        message = msg,
                        channel = prefs.audioChannel,
                        soundOption = AlertSoundOption.CHIME_GENTLE,
                        language = prefs.language,
                        speechRate = prefs.ttsSpeechRate,
                        pitch = prefs.ttsPitch,
                        playChimeFirst = false,
                        ttsEnginePackage = prefs.ttsEnginePackage,
                        volumeMode = prefs.volumeMode,
                        customVolumePercent = prefs.customVolumePercent
                    )
                }
                true to msg
            }
            com.rafiqalmahatta.app.sms.SmsSendResult.MissingPermission -> {
                false to if (arabic) {
                    "يرجى منح إذن إرسال الرسائل النصية (SMS) أولاً."
                } else {
                    "Please grant SEND_SMS permission first."
                }
            }
            com.rafiqalmahatta.app.sms.SmsSendResult.InvalidPhoneNumber -> {
                false to if (arabic) {
                    "رقم الهاتف غير صالح. يرجى التأكد من الرقم."
                } else {
                    "Phone number is invalid. Please check the number."
                }
            }
            is com.rafiqalmahatta.app.sms.SmsSendResult.SecurityBlocked -> {
                false to if (arabic) {
                    "قيّد النظام الإرسال المباشر (يرجى منح إذن الرسائل والهاتف والسماح بالإعدادات المقيدة للتطبيق)."
                } else {
                    "Android/OEM restricted direct SMS (${result.details}). Please check SMS & Phone permissions."
                }
            }
            is com.rafiqalmahatta.app.sms.SmsSendResult.Failed -> {
                false to if (arabic) {
                    "تعذّر إرسال الرسالة: ${result.reason}"
                } else {
                    "Failed to send SMS: ${result.reason}"
                }
            }
        }
    }

    fun openActiveTripSmsComposer() {
        val active = (tripState.value as? TripState.Active)?.snapshot ?: return
        val phone = active.config.smsContactPhone.trim()
        if (phone.isBlank()) return
        val prefs = preferences.value
        val body = com.rafiqalmahatta.app.sms.AutoSmsFormatter.formatTripSms(
            reason = com.rafiqalmahatta.app.sms.SmsUpdateReason.MANUAL_NOW,
            destinationName = active.config.destination.name,
            currentPlaceName = active.currentPlaceName,
            currentLocation = active.currentLocation,
            estimatedMinutesRemaining = active.estimatedMinutesRemaining,
            remainingDistanceMeters = active.remainingDistanceMeters,
            trafficCondition = active.trafficStatus,
            trafficDelayMinutes = active.trafficDelayMinutes,
            language = prefs.language
        )
        container.autoSmsManager.openSmsComposerFallback(phone, body)
    }

    fun sendActiveTripSmsNow(context: Context) {
        TripTrackingService.sendSmsUpdateNow(context)
    }

    fun setActiveTripAutoSmsEnabled(context: Context, enabled: Boolean) {
        TripTrackingService.setAutoSmsEnabled(context, enabled)
    }

    fun updateFontScale(scale: Float) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update {
                it.copy(fontScale = scale.coerceIn(0.85f, 1.45f))
            }
        }
    }

    fun updateActiveTripSmsContact(context: Context, name: String, phone: String, enableAutoSms: Boolean) {
        val cleanName = name.trim()
        val cleanPhone = phone.trim()
        viewModelScope.launch {
            container.alertPreferencesRepository.update {
                it.copy(
                    smsContactName = cleanName,
                    smsContactPhone = cleanPhone,
                    autoSmsEnabled = if (cleanPhone.isNotBlank()) enableAutoSms else false
                )
            }
        }
        TripTrackingService.updateSmsContact(
            context = context,
            name = cleanName,
            phone = cleanPhone,
            enableAutoSms = enableAutoSms && cleanPhone.isNotBlank()
        )
    }

    fun simulateTrafficDelay(context: Context) {
        TripTrackingService.simulateTrafficDelay(context)
    }

    val appUpdateState = container.appUpdateManager.state

    fun updateUpdateManifestUrl(url: String) {
        viewModelScope.launch {
            container.alertPreferencesRepository.update {
                it.copy(updateManifestUrl = url.trim())
            }
        }
    }

    fun checkForAppUpdates(feedUrlOverride: String? = null) {
        viewModelScope.launch {
            val prefs = container.alertPreferencesRepository.getCurrent()
            val arabic = AnnouncementFormatter.isArabic(prefs.language)
            val url = (feedUrlOverride ?: prefs.updateManifestUrl).trim()
            if (feedUrlOverride != null && url != prefs.updateManifestUrl) {
                container.alertPreferencesRepository.update { it.copy(updateManifestUrl = url) }
            }
            val result = container.appUpdateManager.checkForUpdates(url, isArabic = arabic)
            val announcement = when (result) {
                is com.rafiqalmahatta.app.update.AppUpdateState.UpdateAvailable ->
                    if (arabic) "يتوفر إصدار جديد: ${result.release.versionName}."
                    else "New update available: ${result.release.versionName}."
                is com.rafiqalmahatta.app.update.AppUpdateState.UpToDate ->
                    if (arabic) "تطبيقك محدث بالفعل على آخر إصدار (${result.currentVersionName})."
                    else "Your app is already up to date (${result.currentVersionName})."
                is com.rafiqalmahatta.app.update.AppUpdateState.Error -> result.message
                else -> null
            }
            announcement?.let { container.activeTripRepository.emitAccessibilityAnnouncement(it) }
        }
    }

    fun downloadAppUpdate(release: com.rafiqalmahatta.app.update.AppReleaseInfo) {
        viewModelScope.launch {
            val prefs = container.alertPreferencesRepository.getCurrent()
            val arabic = AnnouncementFormatter.isArabic(prefs.language)
            val result = container.appUpdateManager.downloadAndPrepareApk(release, isArabic = arabic)
            if (result is com.rafiqalmahatta.app.update.AppUpdateState.ReadyToInstall) {
                val started = container.appUpdateManager.launchApkInstaller(result.apkFile)
                val msg = if (started) {
                    if (arabic) "اكتمل تحميل التحديث وتم فتح شاشة التثبيت." else "Update downloaded. Installer opened."
                } else {
                    if (arabic) "اكتمل التحميل. يرجى السماح للتطبيق بتثبيت التحديثات ثم اضغط تثبيت الآن."
                    else "Download complete. Please allow install unknown apps, then tap Install Now."
                }
                container.activeTripRepository.emitAccessibilityAnnouncement(msg)
            } else if (result is com.rafiqalmahatta.app.update.AppUpdateState.Error) {
                container.activeTripRepository.emitAccessibilityAnnouncement(result.message)
            }
        }
    }

    fun installPreparedApk(apkFile: java.io.File): Boolean {
        return container.appUpdateManager.launchApkInstaller(apkFile)
    }

    fun installLocalApkUri(uri: android.net.Uri) {
        viewModelScope.launch {
            val prefs = container.alertPreferencesRepository.getCurrent()
            val arabic = AnnouncementFormatter.isArabic(prefs.language)
            val result = container.appUpdateManager.copyLocalApkForInstall(uri, isArabic = arabic)
            if (result is com.rafiqalmahatta.app.update.AppUpdateState.ReadyToInstall) {
                container.appUpdateManager.launchApkInstaller(result.apkFile)
            } else if (result is com.rafiqalmahatta.app.update.AppUpdateState.Error) {
                container.activeTripRepository.emitAccessibilityAnnouncement(result.message)
            }
        }
    }

    fun resetAppUpdateState() {
        container.appUpdateManager.resetState()
    }

    fun clearTripHistory() {
        viewModelScope.launch {
            container.tripHistoryRepository.clearAll()
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(container) as T
        }
    }
}
