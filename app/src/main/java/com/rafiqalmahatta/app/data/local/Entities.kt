package com.rafiqalmahatta.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.rafiqalmahatta.app.domain.model.AlertAudioChannel
import com.rafiqalmahatta.app.domain.model.AlertPreferences
import com.rafiqalmahatta.app.domain.model.AlertSoundOption
import com.rafiqalmahatta.app.domain.model.AppLanguage
import com.rafiqalmahatta.app.domain.model.AppVolumeMode
import com.rafiqalmahatta.app.domain.model.DangerAlarmSound
import com.rafiqalmahatta.app.domain.model.PlaceCategory
import com.rafiqalmahatta.app.domain.model.SavedPlace
import com.rafiqalmahatta.app.domain.model.ThemeMode
import com.rafiqalmahatta.app.domain.model.TrackingMode
import com.rafiqalmahatta.app.domain.model.TripHistoryEntry
import com.rafiqalmahatta.app.domain.model.VibrationPatternType

@Entity(tableName = "saved_places")
data class SavedPlaceEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val name: String,
    val address: String,
    val latitude: Double,
    val longitude: Double,
    val category: String,
    val defaultLeadTimeMinutes: Int,
    val defaultOfflineRadiusMeters: Int,
    val isFavorite: Boolean,
    val lastUsedAtMillis: Long
) {
    fun toDomain(): SavedPlace = SavedPlace(
        id = id,
        name = name,
        address = address,
        latitude = latitude,
        longitude = longitude,
        category = runCatching { PlaceCategory.valueOf(category) }.getOrDefault(PlaceCategory.CUSTOM),
        defaultLeadTimeMinutes = defaultLeadTimeMinutes,
        defaultOfflineRadiusMeters = defaultOfflineRadiusMeters,
        isFavorite = isFavorite,
        lastUsedAtMillis = lastUsedAtMillis
    )

    companion object {
        fun fromDomain(place: SavedPlace): SavedPlaceEntity = SavedPlaceEntity(
            id = place.id,
            name = place.name,
            address = place.address,
            latitude = place.latitude,
            longitude = place.longitude,
            category = place.category.name,
            defaultLeadTimeMinutes = place.defaultLeadTimeMinutes,
            defaultOfflineRadiusMeters = place.defaultOfflineRadiusMeters,
            isFavorite = place.isFavorite,
            lastUsedAtMillis = place.lastUsedAtMillis
        )
    }
}

@Entity(tableName = "trip_history")
data class TripHistoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val destinationName: String,
    val destinationLat: Double,
    val destinationLng: Double,
    val startedAtMillis: Long,
    val endedAtMillis: Long,
    val completedSuccessfully: Boolean,
    val trackingModeUsed: String,
    val alertsTriggeredCount: Int
) {
    fun toDomain(): TripHistoryEntry = TripHistoryEntry(
        id = id,
        destinationName = destinationName,
        destinationLat = destinationLat,
        destinationLng = destinationLng,
        startedAtMillis = startedAtMillis,
        endedAtMillis = endedAtMillis,
        completedSuccessfully = completedSuccessfully,
        trackingModeUsed = runCatching { TrackingMode.valueOf(trackingModeUsed) }
            .getOrDefault(TrackingMode.ONLINE_ETA),
        alertsTriggeredCount = alertsTriggeredCount
    )

    companion object {
        fun fromDomain(entry: TripHistoryEntry): TripHistoryEntity = TripHistoryEntity(
            id = entry.id,
            destinationName = entry.destinationName,
            destinationLat = entry.destinationLat,
            destinationLng = entry.destinationLng,
            startedAtMillis = entry.startedAtMillis,
            endedAtMillis = entry.endedAtMillis,
            completedSuccessfully = entry.completedSuccessfully,
            trackingModeUsed = entry.trackingModeUsed.name,
            alertsTriggeredCount = entry.alertsTriggeredCount
        )
    }
}

@Entity(tableName = "alert_preferences")
data class AlertPreferencesEntity(
    @PrimaryKey
    val id: Int = SINGLETON_ID,
    val defaultLeadTimeMinutes: Int,
    val preAlertEnabled: Boolean,
    val preAlertMinutes: Int,
    val finalAlertEnabled: Boolean,
    val finalAlertMinutes: Int,
    val extraAlertMinutesCsv: String = "",
    val alertRepeatCount: Int = 2,
    val dangerAlarmEnabled: Boolean = false,
    val dangerAlarmSound: String = DangerAlarmSound.DANGER_SIREN_KLAXON.name,
    val volumeMode: String = AppVolumeMode.FOLLOW_SYSTEM.name,
    val customVolumePercent: Float = 0.90f,
    val offlineRadiusMeters: Int,
    val audioChannel: String,
    val alertSound: String,
    val customSoundUri: String? = null,
    val customSoundDisplayName: String? = null,
    val vibrationPattern: String,
    val ttsEnginePackage: String? = null,
    val ttsSpeechRate: Float,
    val ttsPitch: Float,
    val language: String,
    val themeMode: String = ThemeMode.DARK.name,
    val periodicAnnouncementEnabled: Boolean = false,
    val periodicAnnouncementIntervalMinutes: Int = 3,
    val keepScreenOnDuringTrip: Boolean = false,
    val autoStopAfterArrival: Boolean = false,
    val autoSmsEnabled: Boolean = false,
    val smsContactName: String = "",
    val smsContactPhone: String = "",
    val smsIntervalMinutes: Int = 10,
    val smsDistanceStepMeters: Int = 2000,
    val smsEtaChangeThresholdMinutes: Int = 5,
    val smsOnStatusChange: Boolean = true,
    val trafficDelayAlertsEnabled: Boolean = true,
    val trafficDelayThresholdMinutes: Int = 4,
    val updateManifestUrl: String = "",
    val fontScale: Float = 1.0f
) {
    fun toDomain(): AlertPreferences = AlertPreferences(
        defaultLeadTimeMinutes = defaultLeadTimeMinutes,
        preAlertEnabled = preAlertEnabled,
        preAlertMinutes = preAlertMinutes,
        finalAlertEnabled = finalAlertEnabled,
        finalAlertMinutes = finalAlertMinutes,
        extraAlertMinutes = extraAlertMinutesCsv
            .split(",")
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it in 1..60 }
            .distinct()
            .sortedDescending(),
        alertRepeatCount = alertRepeatCount.coerceIn(0, 10),
        dangerAlarmEnabled = dangerAlarmEnabled,
        dangerAlarmSound = runCatching { DangerAlarmSound.valueOf(dangerAlarmSound) }
            .getOrDefault(DangerAlarmSound.DANGER_SIREN_KLAXON),
        volumeMode = runCatching { AppVolumeMode.valueOf(volumeMode) }
            .getOrDefault(AppVolumeMode.FOLLOW_SYSTEM),
        customVolumePercent = customVolumePercent.coerceIn(0.10f, 1.0f),
        offlineRadiusMeters = offlineRadiusMeters,
        audioChannel = runCatching { AlertAudioChannel.valueOf(audioChannel) }
            .getOrDefault(AlertAudioChannel.ALARM),
        alertSound = runCatching { AlertSoundOption.valueOf(alertSound) }
            .getOrDefault(AlertSoundOption.CHIME_MUSICAL_INTRO),
        customSoundUri = customSoundUri,
        customSoundDisplayName = customSoundDisplayName,
        vibrationPattern = runCatching { VibrationPatternType.valueOf(vibrationPattern) }
            .getOrDefault(VibrationPatternType.DISTINCT_DOUBLE),
        ttsEnginePackage = ttsEnginePackage?.takeIf { it.isNotBlank() },
        ttsSpeechRate = ttsSpeechRate.coerceIn(0.5f, 2.0f),
        ttsPitch = ttsPitch.coerceIn(0.5f, 2.0f),
        language = runCatching { AppLanguage.valueOf(language) }.getOrDefault(AppLanguage.ARABIC),
        themeMode = runCatching { ThemeMode.valueOf(themeMode) }.getOrDefault(ThemeMode.DARK),
        periodicAnnouncementEnabled = periodicAnnouncementEnabled,
        periodicAnnouncementIntervalMinutes = periodicAnnouncementIntervalMinutes.coerceIn(1, 30),
        keepScreenOnDuringTrip = keepScreenOnDuringTrip,
        autoStopAfterArrival = autoStopAfterArrival,
        autoSmsEnabled = autoSmsEnabled,
        smsContactName = smsContactName,
        smsContactPhone = smsContactPhone,
        smsIntervalMinutes = smsIntervalMinutes.coerceIn(0, 60),
        smsDistanceStepMeters = smsDistanceStepMeters.coerceIn(0, 50_000),
        smsEtaChangeThresholdMinutes = smsEtaChangeThresholdMinutes.coerceIn(0, 60),
        smsOnStatusChange = smsOnStatusChange,
        trafficDelayAlertsEnabled = trafficDelayAlertsEnabled,
        trafficDelayThresholdMinutes = trafficDelayThresholdMinutes.coerceIn(2, 20),
        updateManifestUrl = updateManifestUrl,
        fontScale = fontScale.coerceIn(0.85f, 1.45f)
    )

    companion object {
        const val SINGLETON_ID = 1

        fun fromDomain(prefs: AlertPreferences): AlertPreferencesEntity = AlertPreferencesEntity(
            id = SINGLETON_ID,
            defaultLeadTimeMinutes = prefs.defaultLeadTimeMinutes,
            preAlertEnabled = prefs.preAlertEnabled,
            preAlertMinutes = prefs.preAlertMinutes,
            finalAlertEnabled = prefs.finalAlertEnabled,
            finalAlertMinutes = prefs.finalAlertMinutes,
            extraAlertMinutesCsv = prefs.extraAlertMinutes.distinct().sortedDescending().joinToString(","),
            alertRepeatCount = prefs.alertRepeatCount.coerceIn(0, 10),
            dangerAlarmEnabled = prefs.dangerAlarmEnabled,
            dangerAlarmSound = prefs.dangerAlarmSound.name,
            volumeMode = prefs.volumeMode.name,
            customVolumePercent = prefs.customVolumePercent.coerceIn(0.10f, 1.0f),
            offlineRadiusMeters = prefs.offlineRadiusMeters,
            audioChannel = prefs.audioChannel.name,
            alertSound = prefs.alertSound.name,
            customSoundUri = prefs.customSoundUri,
            customSoundDisplayName = prefs.customSoundDisplayName,
            vibrationPattern = prefs.vibrationPattern.name,
            ttsEnginePackage = prefs.ttsEnginePackage,
            ttsSpeechRate = prefs.ttsSpeechRate,
            ttsPitch = prefs.ttsPitch,
            language = prefs.language.name,
            themeMode = prefs.themeMode.name,
            periodicAnnouncementEnabled = prefs.periodicAnnouncementEnabled,
            periodicAnnouncementIntervalMinutes = prefs.periodicAnnouncementIntervalMinutes,
            keepScreenOnDuringTrip = prefs.keepScreenOnDuringTrip,
            autoStopAfterArrival = prefs.autoStopAfterArrival,
            autoSmsEnabled = prefs.autoSmsEnabled,
            smsContactName = prefs.smsContactName,
            smsContactPhone = prefs.smsContactPhone,
            smsIntervalMinutes = prefs.smsIntervalMinutes.coerceIn(0, 60),
            smsDistanceStepMeters = prefs.smsDistanceStepMeters.coerceIn(0, 50_000),
            smsEtaChangeThresholdMinutes = prefs.smsEtaChangeThresholdMinutes.coerceIn(0, 60),
            smsOnStatusChange = prefs.smsOnStatusChange,
            trafficDelayAlertsEnabled = prefs.trafficDelayAlertsEnabled,
            trafficDelayThresholdMinutes = prefs.trafficDelayThresholdMinutes.coerceIn(2, 20),
            updateManifestUrl = prefs.updateManifestUrl,
            fontScale = prefs.fontScale.coerceIn(0.85f, 1.45f)
        )
    }
}
