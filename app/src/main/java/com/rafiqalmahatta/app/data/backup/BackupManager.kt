package com.rafiqalmahatta.app.data.backup

import com.rafiqalmahatta.app.domain.model.AlertAudioChannel
import com.rafiqalmahatta.app.domain.model.AlertPreferences
import com.rafiqalmahatta.app.domain.model.AlertSoundOption
import com.rafiqalmahatta.app.domain.model.AppLanguage
import com.rafiqalmahatta.app.domain.model.AppVolumeMode
import com.rafiqalmahatta.app.domain.model.DangerAlarmSound
import com.rafiqalmahatta.app.domain.model.PlaceCategory
import com.rafiqalmahatta.app.domain.model.SavedPlace
import com.rafiqalmahatta.app.domain.model.ThemeMode
import com.rafiqalmahatta.app.domain.model.VibrationPatternType
import org.json.JSONArray
import org.json.JSONObject

data class BackupPayload(
    val places: List<SavedPlace>,
    val preferences: AlertPreferences?
)

/**
 * Exports and imports Rafiq Al-Mahatta favorites/saved places and alert preferences as JSON
 * so users never lose their carefully customized stations and settings across reinstalls or phones.
 */
object BackupManager {

    private const val BACKUP_FORMAT_VERSION = 1

    fun serializeToJson(
        places: List<SavedPlace>,
        preferences: AlertPreferences
    ): String {
        val root = JSONObject()
        root.put("formatVersion", BACKUP_FORMAT_VERSION)
        root.put("app", "RafiqAlMahatta")
        root.put("exportedAtMillis", System.currentTimeMillis())

        val placesArray = JSONArray()
        for (p in places) {
            placesArray.put(
                JSONObject().apply {
                    put("name", p.name)
                    put("address", p.address)
                    put("latitude", p.latitude)
                    put("longitude", p.longitude)
                    put("category", p.category.name)
                    put("defaultLeadTimeMinutes", p.defaultLeadTimeMinutes)
                    put("defaultOfflineRadiusMeters", p.defaultOfflineRadiusMeters)
                    put("isFavorite", p.isFavorite)
                }
            )
        }
        root.put("places", placesArray)

        root.put(
            "preferences",
            JSONObject().apply {
                put("defaultLeadTimeMinutes", preferences.defaultLeadTimeMinutes)
                put("preAlertEnabled", preferences.preAlertEnabled)
                put("preAlertMinutes", preferences.preAlertMinutes)
                put("finalAlertEnabled", preferences.finalAlertEnabled)
                put("finalAlertMinutes", preferences.finalAlertMinutes)
                put("extraAlertMinutes", preferences.extraAlertMinutes.joinToString(","))
                put("alertRepeatCount", preferences.alertRepeatCount)
                put("dangerAlarmEnabled", preferences.dangerAlarmEnabled)
                put("dangerAlarmSound", preferences.dangerAlarmSound.name)
                put("volumeMode", preferences.volumeMode.name)
                put("customVolumePercent", preferences.customVolumePercent.toDouble())
                put("offlineRadiusMeters", preferences.offlineRadiusMeters)
                put("audioChannel", preferences.audioChannel.name)
                put("alertSound", preferences.alertSound.name)
                put("vibrationPattern", preferences.vibrationPattern.name)
                put("ttsEnginePackage", preferences.ttsEnginePackage ?: "")
                put("ttsSpeechRate", preferences.ttsSpeechRate.toDouble())
                put("ttsPitch", preferences.ttsPitch.toDouble())
                put("language", preferences.language.name)
                put("themeMode", preferences.themeMode.name)
                put("periodicAnnouncementEnabled", preferences.periodicAnnouncementEnabled)
                put("periodicAnnouncementIntervalMinutes", preferences.periodicAnnouncementIntervalMinutes)
                put("keepScreenOnDuringTrip", preferences.keepScreenOnDuringTrip)
                put("autoStopAfterArrival", preferences.autoStopAfterArrival)
                put("autoSmsEnabled", preferences.autoSmsEnabled)
                put("smsContactName", preferences.smsContactName)
                put("smsContactPhone", preferences.smsContactPhone)
                put("smsIntervalMinutes", preferences.smsIntervalMinutes)
                put("smsDistanceStepMeters", preferences.smsDistanceStepMeters)
                put("smsEtaChangeThresholdMinutes", preferences.smsEtaChangeThresholdMinutes)
                put("smsOnStatusChange", preferences.smsOnStatusChange)
                put("smsSendOnTripStart", preferences.smsSendOnTripStart)
                put("smsSendOnQuarterDistance", preferences.smsSendOnQuarterDistance)
                put("smsSendOnHalfDistance", preferences.smsSendOnHalfDistance)
                put("smsSendOnDelay", preferences.smsSendOnDelay)
                put("smsSendOnArrival", preferences.smsSendOnArrival)
                put("tripStartSoundEnabled", preferences.tripStartSoundEnabled)
                put("stageVoiceAnnouncementsEnabled", preferences.stageVoiceAnnouncementsEnabled)
                put("effectsVolumePercent", preferences.effectsVolumePercent.toDouble())
                put("trafficDelayAlertsEnabled", preferences.trafficDelayAlertsEnabled)
                put("trafficDelayThresholdMinutes", preferences.trafficDelayThresholdMinutes)
                put("updateManifestUrl", preferences.updateManifestUrl)
                put("autoCheckUpdatesOnLaunch", preferences.autoCheckUpdatesOnLaunch)
                put("autoDownloadUpdates", preferences.autoDownloadUpdates)
                put("updateNotificationsEnabled", preferences.updateNotificationsEnabled)
                put("fontScale", preferences.fontScale.toDouble())
            }
        )

        return root.toString(2)
    }

    fun parseFromJson(json: String, fallbackPrefs: AlertPreferences = AlertPreferences()): BackupPayload? {
        return runCatching {
            val root = JSONObject(json)
            val placesList = mutableListOf<SavedPlace>()
            val placesArray = root.optJSONArray("places")
            if (placesArray != null) {
                for (i in 0 until placesArray.length()) {
                    val obj = placesArray.optJSONObject(i) ?: continue
                    val name = obj.optString("name").trim()
                    val lat = obj.optDouble("latitude", Double.NaN)
                    val lng = obj.optDouble("longitude", Double.NaN)
                    if (name.isEmpty() || lat.isNaN() || lng.isNaN()) continue
                    if (lat !in -90.0..90.0 || lng !in -180.0..180.0) continue

                    placesList += SavedPlace(
                        name = name,
                        address = obj.optString("address").trim(),
                        latitude = lat,
                        longitude = lng,
                        category = runCatching { PlaceCategory.valueOf(obj.optString("category")) }
                            .getOrDefault(PlaceCategory.CUSTOM),
                        defaultLeadTimeMinutes = obj.optInt("defaultLeadTimeMinutes", 5).coerceIn(1, 60),
                        defaultOfflineRadiusMeters = obj.optInt("defaultOfflineRadiusMeters", 1000).coerceIn(200, 10_000),
                        isFavorite = obj.optBoolean("isFavorite", true),
                        lastUsedAtMillis = System.currentTimeMillis()
                    )
                }
            }

            val prefsObj = root.optJSONObject("preferences")
            val parsedPrefs = prefsObj?.let { p ->
                val extraCsv = p.optString("extraAlertMinutes", "")
                val extras = extraCsv.split(",")
                    .mapNotNull { it.trim().toIntOrNull() }
                    .filter { it in 1..60 }
                    .distinct()
                    .sortedDescending()

                fallbackPrefs.copy(
                    defaultLeadTimeMinutes = p.optInt("defaultLeadTimeMinutes", fallbackPrefs.defaultLeadTimeMinutes).coerceIn(1, 60),
                    preAlertEnabled = p.optBoolean("preAlertEnabled", fallbackPrefs.preAlertEnabled),
                    preAlertMinutes = p.optInt("preAlertMinutes", fallbackPrefs.preAlertMinutes).coerceIn(2, 60),
                    finalAlertEnabled = p.optBoolean("finalAlertEnabled", fallbackPrefs.finalAlertEnabled),
                    finalAlertMinutes = p.optInt("finalAlertMinutes", fallbackPrefs.finalAlertMinutes).coerceIn(1, 15),
                    extraAlertMinutes = extras,
                    alertRepeatCount = p.optInt("alertRepeatCount", fallbackPrefs.alertRepeatCount).coerceIn(0, 10),
                    dangerAlarmEnabled = p.optBoolean("dangerAlarmEnabled", fallbackPrefs.dangerAlarmEnabled),
                    dangerAlarmSound = runCatching { DangerAlarmSound.valueOf(p.optString("dangerAlarmSound")) }
                        .getOrDefault(fallbackPrefs.dangerAlarmSound),
                    volumeMode = runCatching { AppVolumeMode.valueOf(p.optString("volumeMode")) }
                        .getOrDefault(fallbackPrefs.volumeMode),
                    customVolumePercent = p.optDouble("customVolumePercent", fallbackPrefs.customVolumePercent.toDouble())
                        .toFloat().coerceIn(0.10f, 1.0f),
                    offlineRadiusMeters = p.optInt("offlineRadiusMeters", fallbackPrefs.offlineRadiusMeters).coerceIn(200, 10_000),
                    audioChannel = runCatching { AlertAudioChannel.valueOf(p.optString("audioChannel")) }
                        .getOrDefault(fallbackPrefs.audioChannel),
                    alertSound = runCatching { AlertSoundOption.valueOf(p.optString("alertSound")) }
                        .getOrDefault(fallbackPrefs.alertSound)
                        .let { if (it == AlertSoundOption.CUSTOM_DEVICE_AUDIO) AlertSoundOption.CHIME_MUSICAL_INTRO else it },
                    vibrationPattern = runCatching { VibrationPatternType.valueOf(p.optString("vibrationPattern")) }
                        .getOrDefault(fallbackPrefs.vibrationPattern),
                    ttsEnginePackage = p.optString("ttsEnginePackage").trim().ifBlank { null },
                    ttsSpeechRate = p.optDouble("ttsSpeechRate", fallbackPrefs.ttsSpeechRate.toDouble())
                        .toFloat().coerceIn(0.6f, 1.8f),
                    ttsPitch = p.optDouble("ttsPitch", fallbackPrefs.ttsPitch.toDouble())
                        .toFloat().coerceIn(0.7f, 1.4f),
                    language = runCatching { AppLanguage.valueOf(p.optString("language")) }
                        .getOrDefault(fallbackPrefs.language),
                    themeMode = runCatching { ThemeMode.valueOf(p.optString("themeMode")) }
                        .getOrDefault(fallbackPrefs.themeMode),
                    periodicAnnouncementEnabled = p.optBoolean("periodicAnnouncementEnabled", fallbackPrefs.periodicAnnouncementEnabled),
                    periodicAnnouncementIntervalMinutes = p.optInt("periodicAnnouncementIntervalMinutes", fallbackPrefs.periodicAnnouncementIntervalMinutes)
                        .coerceIn(1, 30),
                    keepScreenOnDuringTrip = p.optBoolean("keepScreenOnDuringTrip", fallbackPrefs.keepScreenOnDuringTrip),
                    autoStopAfterArrival = p.optBoolean("autoStopAfterArrival", fallbackPrefs.autoStopAfterArrival),
                    autoSmsEnabled = p.optBoolean("autoSmsEnabled", fallbackPrefs.autoSmsEnabled),
                    smsContactName = p.optString("smsContactName", fallbackPrefs.smsContactName).trim(),
                    smsContactPhone = p.optString("smsContactPhone", fallbackPrefs.smsContactPhone).trim(),
                    smsIntervalMinutes = p.optInt("smsIntervalMinutes", fallbackPrefs.smsIntervalMinutes).coerceIn(0, 60),
                    smsDistanceStepMeters = p.optInt("smsDistanceStepMeters", fallbackPrefs.smsDistanceStepMeters).coerceIn(0, 50_000),
                    smsEtaChangeThresholdMinutes = p.optInt("smsEtaChangeThresholdMinutes", fallbackPrefs.smsEtaChangeThresholdMinutes).coerceIn(0, 60),
                    smsOnStatusChange = p.optBoolean("smsOnStatusChange", fallbackPrefs.smsOnStatusChange),
                    smsSendOnTripStart = p.optBoolean("smsSendOnTripStart", fallbackPrefs.smsSendOnTripStart),
                    smsSendOnQuarterDistance = p.optBoolean("smsSendOnQuarterDistance", fallbackPrefs.smsSendOnQuarterDistance),
                    smsSendOnHalfDistance = p.optBoolean("smsSendOnHalfDistance", fallbackPrefs.smsSendOnHalfDistance),
                    smsSendOnDelay = p.optBoolean("smsSendOnDelay", fallbackPrefs.smsSendOnDelay),
                    smsSendOnArrival = p.optBoolean("smsSendOnArrival", fallbackPrefs.smsSendOnArrival),
                    tripStartSoundEnabled = p.optBoolean("tripStartSoundEnabled", fallbackPrefs.tripStartSoundEnabled),
                    stageVoiceAnnouncementsEnabled = p.optBoolean("stageVoiceAnnouncementsEnabled", fallbackPrefs.stageVoiceAnnouncementsEnabled),
                    effectsVolumePercent = p.optDouble("effectsVolumePercent", fallbackPrefs.effectsVolumePercent.toDouble())
                        .toFloat().coerceIn(0.10f, 1.0f),
                    trafficDelayAlertsEnabled = p.optBoolean("trafficDelayAlertsEnabled", fallbackPrefs.trafficDelayAlertsEnabled),
                    trafficDelayThresholdMinutes = p.optInt("trafficDelayThresholdMinutes", fallbackPrefs.trafficDelayThresholdMinutes)
                        .coerceIn(2, 20),
                    updateManifestUrl = p.optString("updateManifestUrl", fallbackPrefs.updateManifestUrl).trim(),
                    autoCheckUpdatesOnLaunch = p.optBoolean("autoCheckUpdatesOnLaunch", fallbackPrefs.autoCheckUpdatesOnLaunch),
                    autoDownloadUpdates = p.optBoolean("autoDownloadUpdates", fallbackPrefs.autoDownloadUpdates),
                    updateNotificationsEnabled = p.optBoolean("updateNotificationsEnabled", fallbackPrefs.updateNotificationsEnabled),
                    fontScale = p.optDouble("fontScale", fallbackPrefs.fontScale.toDouble())
                        .toFloat().coerceIn(0.85f, 1.45f)
                )
            }

            if (placesList.isEmpty() && parsedPrefs == null) return@runCatching null
            BackupPayload(places = placesList, preferences = parsedPrefs)
        }.getOrNull()
    }
}
