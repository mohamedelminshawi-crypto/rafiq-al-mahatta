package com.rafiqalmahatta.app.domain.model

/**
 * Geographic coordinate point in decimal degrees (WGS84).
 */
data class GeoPoint(
    val latitude: Double,
    val longitude: Double
) {
    fun isValid(): Boolean =
        latitude in -90.0..90.0 && longitude in -180.0..180.0
}

enum class PlaceCategory {
    HOME,
    WORK,
    STATION,
    FAVORITE,
    CUSTOM
}

data class SavedPlace(
    val id: Long = 0L,
    val name: String,
    val address: String = "",
    val latitude: Double,
    val longitude: Double,
    val category: PlaceCategory = PlaceCategory.CUSTOM,
    val defaultLeadTimeMinutes: Int = 5,
    val defaultOfflineRadiusMeters: Int = 1000,
    val isFavorite: Boolean = false,
    val lastUsedAtMillis: Long = 0L
) {
    val location: GeoPoint
        get() = GeoPoint(latitude, longitude)
}

enum class AlertAudioChannel {
    ALARM,
    MEDIA_DUCKING
}

enum class AlertSoundOption {
    CHIME_MUSICAL_INTRO,
    CHIME_CITYRAIL,
    CHIME_DOORBELL_CC0,
    CHIME_VIBRANT_BELL_CC0,
    CHIME_STATION,
    CHIME_GENTLE,
    CHIME_URGENT,
    ALARM_CLASSIC_BELL,
    ALARM_DIGITAL_WAKEUP,
    CLOCK_WESTMINSTER_CHIME,
    CLOCK_TICK_BELL,
    TIMER_DIGITAL_COUNTDOWN,
    TIMER_RING_BELL,
    CUSTOM_DEVICE_AUDIO,
    SYNTHESIZED_TONE
}

/**
 * Optional high-urgency danger, alarm clock, clock, and timer wake-up sounds played
 * on final approach / arrival so sleeping passengers wake up reliably.
 */
enum class DangerAlarmSound {
    DANGER_SIREN_KLAXON,
    DANGER_FIRE_ALARM_BELL,
    DANGER_EMERGENCY_SIREN,
    DANGER_ALARM_CLASSIC_BELL,
    DANGER_ALARM_DIGITAL_WAKEUP,
    DANGER_CLOCK_CHIME,
    DANGER_TIMER_COUNTDOWN,
    DANGER_TIMER_RING_BELL
}

/**
 * Controls whether app alerts follow the device's system stream volume or use a dedicated
 * custom app volume level (temporarily applied during playback and restored cleanly afterward).
 */
enum class AppVolumeMode {
    FOLLOW_SYSTEM,
    CUSTOM_APP_VOLUME
}

enum class VibrationPatternType {
    GENTLE_PULSE,
    DISTINCT_DOUBLE,
    STRONG_URGENT,
    OFF
}

enum class AppLanguage {
    ARABIC,
    ENGLISH,
    SYSTEM
}

enum class ThemeMode {
    SYSTEM,
    DARK,
    LIGHT
}

data class TtsEngineInfo(
    val packageName: String,
    val label: String,
    val isSystemDefault: Boolean = false
)

enum class TrafficCondition {
    NORMAL,
    HEAVY_TRAFFIC,
    ROAD_STANDSTILL,
    SEVERE_INCIDENT
}

enum class TripLifecycleStatus {
    IDLE,
    ACTIVE,
    PAUSED,
    COMPLETED
}

/**
 * Trusted recipient contact persisted in Room for multi-contact trip SMS sharing.
 */
data class TripContact(
    val id: Long = 0L,
    val name: String,
    val phoneNumber: String,
    val isEnabled: Boolean = true,
    val createdAtMillis: Long = System.currentTimeMillis()
)

/**
 * Persistent global user preferences stored in Room.
 */
data class AlertPreferences(
    val defaultLeadTimeMinutes: Int = 5,
    val preAlertEnabled: Boolean = true,
    val preAlertMinutes: Int = 10,
    val finalAlertEnabled: Boolean = true,
    val finalAlertMinutes: Int = 2,
    val extraAlertMinutes: List<Int> = emptyList(),
    val alertRepeatCount: Int = 2,
    val dangerAlarmEnabled: Boolean = false,
    val dangerAlarmSound: DangerAlarmSound = DangerAlarmSound.DANGER_SIREN_KLAXON,
    val volumeMode: AppVolumeMode = AppVolumeMode.FOLLOW_SYSTEM,
    val customVolumePercent: Float = 0.90f,
    val offlineRadiusMeters: Int = 1000,
    val audioChannel: AlertAudioChannel = AlertAudioChannel.ALARM,
    val alertSound: AlertSoundOption = AlertSoundOption.CHIME_MUSICAL_INTRO,
    val customSoundUri: String? = null,
    val customSoundDisplayName: String? = null,
    val vibrationPattern: VibrationPatternType = VibrationPatternType.DISTINCT_DOUBLE,
    val ttsEnginePackage: String? = null,
    val ttsSpeechRate: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val language: AppLanguage = AppLanguage.ARABIC,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val periodicAnnouncementEnabled: Boolean = false,
    val periodicAnnouncementIntervalMinutes: Int = 3,
    val keepScreenOnDuringTrip: Boolean = false,
    val autoStopAfterArrival: Boolean = true,
    val autoSmsEnabled: Boolean = false,
    val smsContactName: String = "",
    val smsContactPhone: String = "",
    val smsIntervalMinutes: Int = 10,
    val smsDistanceStepMeters: Int = 0,
    val smsEtaChangeThresholdMinutes: Int = 5,
    val smsOnStatusChange: Boolean = true,
    val smsSendOnTripStart: Boolean = true,
    val smsSendOnQuarterDistance: Boolean = true,
    val smsSendOnHalfDistance: Boolean = true,
    val smsSendOnDelay: Boolean = true,
    val smsSendOnArrival: Boolean = true,
    val tripStartSoundEnabled: Boolean = true,
    val stageVoiceAnnouncementsEnabled: Boolean = true,
    val effectsVolumePercent: Float = 0.85f,
    val trafficDelayAlertsEnabled: Boolean = true,
    val trafficDelayThresholdMinutes: Int = 4,
    val updateManifestUrl: String = "",
    val autoCheckUpdatesOnLaunch: Boolean = true,
    val autoDownloadUpdates: Boolean = false,
    val updateNotificationsEnabled: Boolean = true,
    val lastUpdateCheckAtMillis: Long = 0L,
    val lastUpdateCheckSummary: String = "",
    val fontScale: Float = 1.0f
)

/**
 * Active trip configuration created from Trip Setup screen.
 */
data class TripConfig(
    val destination: SavedPlace,
    val leadTimeMinutes: Int = 5,
    val preAlertMinutes: Int? = null,
    val finalAlertMinutes: Int? = 2,
    val extraAlertMinutes: List<Int> = emptyList(),
    val alertRepeatCount: Int = 2,
    val dangerAlarmEnabled: Boolean = false,
    val dangerAlarmSound: DangerAlarmSound = DangerAlarmSound.DANGER_SIREN_KLAXON,
    val offlineRadiusMeters: Int = 1000,
    val audioChannel: AlertAudioChannel = AlertAudioChannel.ALARM,
    val alertSound: AlertSoundOption = AlertSoundOption.CHIME_MUSICAL_INTRO,
    val customSoundUri: String? = null,
    val vibrationPattern: VibrationPatternType = VibrationPatternType.DISTINCT_DOUBLE,
    val periodicAnnouncementEnabled: Boolean = false,
    val periodicAnnouncementIntervalMinutes: Int = 3,
    val autoSmsEnabled: Boolean = false,
    val smsContactName: String = "",
    val smsContactPhone: String = "",
    val smsIntervalMinutes: Int = 10,
    val smsDistanceStepMeters: Int = 0,
    val smsEtaChangeThresholdMinutes: Int = 5,
    val smsOnStatusChange: Boolean = true,
    val smsSendOnTripStart: Boolean = true,
    val smsSendOnQuarterDistance: Boolean = true,
    val smsSendOnHalfDistance: Boolean = true,
    val smsSendOnDelay: Boolean = true,
    val smsSendOnArrival: Boolean = true,
    val tripStartSoundEnabled: Boolean = true,
    val stageVoiceAnnouncementsEnabled: Boolean = true,
    val effectsVolumePercent: Float = 0.85f,
    val autoCloseOnArrival: Boolean = true,
    val trafficDelayAlertsEnabled: Boolean = true,
    val trafficDelayThresholdMinutes: Int = 4,
    val isSimulatedDemo: Boolean = false
)

enum class TrackingMode {
    ONLINE_ETA,
    OFFLINE_DISTANCE
}

enum class AlertStage {
    PRE_ALERT,
    EXTRA_ALERT,
    PRIMARY_ALERT,
    FINAL_ALERT,
    ARRIVAL,
    SNOOZE_REMINDER
}

enum class AlertTriggerReason {
    ETA_THRESHOLD,
    OFFLINE_DISTANCE_FALLBACK,
    GEOFENCE_ENTRY,
    SNOOZE_EXPIRED
}

data class FiredAlertEvent(
    val stage: AlertStage,
    val reason: AlertTriggerReason,
    val destinationName: String,
    val estimatedMinutesRemaining: Int?,
    val remainingDistanceMeters: Double,
    val triggeredAtMillis: Long,
    val thresholdMinutes: Int? = null
)

data class TripSnapshot(
    val config: TripConfig,
    val startedAtMillis: Long,
    val lifecycleStatus: TripLifecycleStatus = TripLifecycleStatus.ACTIVE,
    val departureStationName: String? = null,
    val currentLocation: GeoPoint? = null,
    val currentPlaceName: String? = null,
    val initialDistanceMeters: Double? = null,
    val totalRouteDistanceMeters: Double? = null,
    val traveledDistanceMeters: Double = 0.0,
    val remainingDistanceMeters: Double? = null,
    val progressPercent: Int? = null,
    val estimatedMinutesRemaining: Int? = null,
    val trackingMode: TrackingMode = TrackingMode.ONLINE_ETA,
    val currentSpeedMps: Float? = null,
    val pollingIntervalMs: Long = 15_000L,
    val snoozedUntilMillis: Long? = null,
    val firedAlerts: List<FiredAlertEvent> = emptyList(),
    val lastUpdatedMillis: Long = startedAtMillis,
    val completedAtMillis: Long? = null,
    val statusNote: String? = null,
    val forceOfflineSimulation: Boolean = false,
    val periodicAnnouncementEnabled: Boolean = config.periodicAnnouncementEnabled,
    val periodicAnnouncementIntervalMinutes: Int = config.periodicAnnouncementIntervalMinutes,
    val lastPeriodicAnnouncementMillis: Long? = null,
    val isAlertAudioPlaying: Boolean = false,
    val autoSmsEnabled: Boolean = config.autoSmsEnabled,
    val enabledContactsCount: Int = 0,
    val smsSentCount: Int = 0,
    val pendingRetrySmsCount: Int = 0,
    val lastSmsSentAtMillis: Long? = null,
    val lastSmsStatusNote: String? = null,
    val lastSmsBlockedByOem: Boolean = false,
    val trafficStatus: TrafficCondition = TrafficCondition.NORMAL,
    val trafficDelayMinutes: Int = 0,
    val trafficStatusNote: String? = null
)

sealed interface TripState {
    data object Idle : TripState
    data class Active(val snapshot: TripSnapshot) : TripState
}

data class TripHistoryEntry(
    val id: Long = 0L,
    val departureName: String = "",
    val destinationName: String,
    val destinationLat: Double,
    val destinationLng: Double,
    val startedAtMillis: Long,
    val endedAtMillis: Long,
    val completedSuccessfully: Boolean,
    val trackingModeUsed: TrackingMode,
    val alertsTriggeredCount: Int,
    val totalDistanceMeters: Double = 0.0,
    val traveledDistanceMeters: Double = 0.0
)

enum class PlaceSearchSource {
    GOOGLE_MAPS,
    STREET_MAP,
    LOCAL_STATION,
    COORDINATES
}

data class PlaceSearchResult(
    val id: String,
    val name: String,
    val subtitle: String,
    val latitude: Double,
    val longitude: Double,
    val category: PlaceCategory = PlaceCategory.STATION,
    val isFromOnlineSearch: Boolean = false,
    val source: PlaceSearchSource = if (isFromOnlineSearch) PlaceSearchSource.STREET_MAP else PlaceSearchSource.LOCAL_STATION
)

data class WhereAmIResult(
    val placeName: String,
    val location: GeoPoint,
    val resolvedAtMillis: Long,
    val accuracyMeters: Float? = null,
    val isApproximateOnly: Boolean = false,
    val isStaleFallback: Boolean = false
)
