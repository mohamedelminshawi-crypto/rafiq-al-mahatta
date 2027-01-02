package com.rafiqalmahatta.app.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingClient
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.Granularity
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.rafiqalmahatta.app.MainActivity
import com.rafiqalmahatta.app.R
import com.rafiqalmahatta.app.RafiqApplication
import com.rafiqalmahatta.app.domain.engine.AlertTriggerEngine
import com.rafiqalmahatta.app.domain.engine.AnnouncementFormatter
import com.rafiqalmahatta.app.domain.engine.TrafficDelayDetector
import com.rafiqalmahatta.app.domain.geo.GeoMath
import com.rafiqalmahatta.app.domain.model.AlertAudioChannel
import com.rafiqalmahatta.app.domain.model.AlertSoundOption
import com.rafiqalmahatta.app.domain.model.AlertStage
import com.rafiqalmahatta.app.domain.model.AppLanguage
import com.rafiqalmahatta.app.domain.model.DangerAlarmSound
import com.rafiqalmahatta.app.domain.model.FiredAlertEvent
import com.rafiqalmahatta.app.domain.model.GeoPoint
import com.rafiqalmahatta.app.domain.model.SavedPlace
import com.rafiqalmahatta.app.domain.model.TrackingMode
import com.rafiqalmahatta.app.domain.model.TrafficCondition
import com.rafiqalmahatta.app.domain.model.TripConfig
import com.rafiqalmahatta.app.domain.model.TripHistoryEntry
import com.rafiqalmahatta.app.domain.model.TripSnapshot
import com.rafiqalmahatta.app.domain.model.TripState
import com.rafiqalmahatta.app.domain.model.VibrationPatternType
import com.rafiqalmahatta.app.domain.routing.RouteEtaResult
import com.rafiqalmahatta.app.sms.AutoSmsFormatter
import com.rafiqalmahatta.app.sms.SmsSendResult
import com.rafiqalmahatta.app.sms.SmsUpdateReason
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground location service monitoring an active trip.
 *
 * Supports repeating wake-up alerts (configurable repeat count or continuous until dismissed),
 * extra alert milestones, live TTS engine selection, periodic current-place speech, adaptive GPS
 * polling, OS geofencing fallback, real-time traffic/incident delay alerts, automated SMS updates
 * to a trusted contact, and indoor simulated demo mode.
 */
class TripTrackingService : LifecycleService() {

    private val container by lazy { (application as RafiqApplication).container }
    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private lateinit var geofencingClient: GeofencingClient
    private lateinit var notificationManager: NotificationManager

    private var triggerEngine: AlertTriggerEngine? = null
    private var trafficDetector: TrafficDelayDetector? = null
    private var routeProgressTracker: com.rafiqalmahatta.app.domain.engine.RouteProgressTracker? = null
    private var smsTriggerEngine: com.rafiqalmahatta.app.domain.engine.SmsTriggerEngine? = null
    private var currentConfig: TripConfig? = null
    private var currentTripSessionKey: String = ""
    private var tripStartedAtMillis: Long = 0L
    private var currentPollingIntervalMs: Long = 10_000L
    private var simulationJob: Job? = null
    private var activeAlertJob: Job? = null
    private var forceOfflineSimulation: Boolean = false
    private var lastPlaceResolveMillis: Long = 0L
    private var cachedCurrentPlaceName: String? = null
    private var departureStationName: String? = null

    private var liveAutoSmsEnabled: Boolean = false
    private var isTripPaused: Boolean = false
    private var hasPlayedTripStartSequence: Boolean = false
    private var hasSpokenQuarter25: Boolean = false
    private var hasSpokenHalf50: Boolean = false
    private var hasCompletedArrivalSequence: Boolean = false
    private var hasRecordedHistoryForCurrentTrip: Boolean = false
    private var lastSimulatedStep: Int = 0
    private var lastQueueDrainAtMillis: Long = 0L

    private var lastAccurateLocationMillis: Long = 0L

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            if (isTripPaused) return
            val location = result.locations
                .filter { it.latitude != 0.0 || it.longitude != 0.0 }
                .minByOrNull { if (it.hasAccuracy() && it.accuracy > 0f) it.accuracy else 999f }
                ?: result.lastLocation
                ?: return

            val now = System.currentTimeMillis()
            val accuracy = if (location.hasAccuracy() && location.accuracy > 0f) location.accuracy else null
            // Reject wild cell-tower jumps (> 150m) if we received a reliable fix within the last 60s
            if (accuracy != null && accuracy > 150f && (now - lastAccurateLocationMillis) < 60_000L) {
                return
            }
            if (accuracy == null || accuracy <= 60f) {
                lastAccurateLocationMillis = now
            }

            val speed = if (location.hasSpeed()) location.speed else null
            lifecycleScope.launch {
                handleLocationUpdate(
                    point = GeoPoint(location.latitude, location.longitude),
                    speedMps = speed,
                    accuracyMeters = accuracy
                )
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        geofencingClient = LocationServices.getGeofencingClient(this)
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START_TRIP -> {
                val config = extractConfigFromIntent(intent)
                if (config != null) {
                    startTrackingTrip(config)
                } else {
                    stopSelf()
                }
            }
            ACTION_PAUSE_TRIP -> handlePauseTrip()
            ACTION_RESUME_TRIP -> handleResumeTrip()
            ACTION_SNOOZE -> handleSnooze()
            ACTION_SILENCE_ALERT -> handleSilenceCurrentAlert()
            ACTION_STOP_TRIP -> stopTrackingTrip(completedSuccessfully = false)
            ACTION_GEOFENCE_ENTERED -> lifecycleScope.launch { handleGeofenceEntry() }
            ACTION_TOGGLE_OFFLINE_SIM -> {
                forceOfflineSimulation = !forceOfflineSimulation
                container.offlineRouteEtaProvider.simulateOffline = forceOfflineSimulation
                container.activeTripRepository.updateSnapshot { snapshot ->
                    snapshot.copy(forceOfflineSimulation = forceOfflineSimulation)
                }
            }
            ACTION_SET_PERIODIC_ANNOUNCEMENT -> {
                val enabled = intent.getBooleanExtra(EXTRA_PERIODIC_ENABLED, false)
                val interval = intent.getIntExtra(EXTRA_PERIODIC_INTERVAL_MIN, -1).takeIf { it > 0 }
                handlePeriodicSettingUpdate(enabled, interval)
            }
            ACTION_SET_AUTO_SMS -> {
                val enabled = intent.getBooleanExtra(EXTRA_AUTO_SMS_ENABLED, false)
                handleAutoSmsToggle(enabled)
            }
            ACTION_UPDATE_SMS_CONTACT -> {
                val name = intent.getStringExtra(EXTRA_SMS_CONTACT_NAME).orEmpty()
                val phone = intent.getStringExtra(EXTRA_SMS_CONTACT_PHONE).orEmpty()
                val enable = intent.getBooleanExtra(EXTRA_AUTO_SMS_ENABLED, true)
                handleUpdateSmsContact(name, phone, enable)
            }
            ACTION_SEND_SMS_NOW -> {
                lifecycleScope.launch {
                    sendStatusSmsIfConfigured(SmsUpdateReason.MANUAL_NOW, forceManual = true)
                }
            }
            ACTION_SIMULATE_TRAFFIC_DELAY -> {
                lifecycleScope.launch {
                    handleSimulatedTrafficDelay()
                }
            }
        }
        return START_STICKY
    }

    private fun startTrackingTrip(config: TripConfig) {
        // Prevent starting a new trip while another trip is still active or paused
        if (currentConfig != null && !hasCompletedArrivalSequence) {
            lifecycleScope.launch {
                val prefs = container.alertPreferencesRepository.getCurrent()
                val msg = if (AnnouncementFormatter.isArabic(prefs.language)) {
                    "توجد رحلة نشطة حاليًا. يرجى إنهاء الرحلة الحالية قبل بدء رحلة جديدة."
                } else {
                    "A trip is already active. Please end the current trip before starting a new one."
                }
                container.activeTripRepository.emitAccessibilityAnnouncement(msg)
            }
            return
        }

        stopLocationUpdatesOnly()
        simulationJob?.cancel()
        cancelActiveAlertAudio()

        currentConfig = config
        tripStartedAtMillis = System.currentTimeMillis()
        forceOfflineSimulation = false
        isTripPaused = false
        hasPlayedTripStartSequence = false
        hasSpokenQuarter25 = false
        hasSpokenHalf50 = false
        hasCompletedArrivalSequence = false
        hasRecordedHistoryForCurrentTrip = false
        lastSimulatedStep = 0
        lastQueueDrainAtMillis = 0L
        lastPlaceResolveMillis = 0L
        cachedCurrentPlaceName = null
        departureStationName = null
        liveAutoSmsEnabled = config.autoSmsEnabled
        container.offlineRouteEtaProvider.simulateOffline = false

        val demoPeriodicMs = if (config.isSimulatedDemo) 14_000L else null
        triggerEngine = AlertTriggerEngine(
            config = config,
            periodicDemoIntervalOverrideMs = demoPeriodicMs
        )
        trafficDetector = TrafficDelayDetector(
            delayThresholdMinutes = config.trafficDelayThresholdMinutes.coerceIn(2, 20)
        )
        routeProgressTracker = com.rafiqalmahatta.app.domain.engine.RouteProgressTracker()

        val destKeyLat = String.format(java.util.Locale.US, "%.4f", config.destination.latitude)
        val destKeyLng = String.format(java.util.Locale.US, "%.4f", config.destination.longitude)
        currentTripSessionKey = if (config.isSimulatedDemo) {
            "demo_${config.destination.id}_${tripStartedAtMillis}"
        } else {
            "trip_${config.destination.id}_${destKeyLat}_${destKeyLng}"
        }
        smsTriggerEngine = com.rafiqalmahatta.app.domain.engine.SmsTriggerEngine(
            tripKey = currentTripSessionKey,
            destinationName = config.destination.name,
            distanceStepMeters = if (config.isSimulatedDemo && config.smsDistanceStepMeters > 0) {
                config.smsDistanceStepMeters.coerceAtMost(1_500)
            } else {
                config.smsDistanceStepMeters
            },
            etaChangeThresholdMinutes = config.smsEtaChangeThresholdMinutes,
            minDelayThresholdMinutes = config.trafficDelayThresholdMinutes.coerceIn(3, 20),
            sendOnStatusChange = config.smsOnStatusChange,
            sendOnTripStart = config.smsSendOnTripStart,
            sendOnQuarterDistance = config.smsSendOnQuarterDistance,
            sendOnHalfDistance = config.smsSendOnHalfDistance,
            sendOnDelay = config.smsSendOnDelay,
            sendOnArrival = config.smsSendOnArrival,
            minDistanceCooldownMs = if (config.isSimulatedDemo) 8_000L else 60_000L,
            minDelayCooldownMs = if (config.isSimulatedDemo) 8_000L else 5 * 60_000L,
            failedRetryCooldownMs = if (config.isSimulatedDemo) 10_000L else 60_000L,
            stateStore = if (config.isSimulatedDemo) null else container.tripSmsStateStore
        )

        val initialSnapshot = TripSnapshot(
            config = config,
            startedAtMillis = tripStartedAtMillis,
            lifecycleStatus = com.rafiqalmahatta.app.domain.model.TripLifecycleStatus.ACTIVE,
            trackingMode = TrackingMode.ONLINE_ETA,
            pollingIntervalMs = currentPollingIntervalMs,
            statusNote = if (config.isSimulatedDemo) "وضع المحاكاة التجريبي نشط" else null,
            periodicAnnouncementEnabled = config.periodicAnnouncementEnabled,
            periodicAnnouncementIntervalMinutes = config.periodicAnnouncementIntervalMinutes,
            autoSmsEnabled = liveAutoSmsEnabled,
            pendingRetrySmsCount = container.pendingSmsQueue.getAll().size
        )
        container.activeTripRepository.setActive(initialSnapshot)

        val notification = buildNotification(initialSnapshot)
        val fgsType = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                (config.isSimulatedDemo || !hasLocationPermission()) ->
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            else -> 0
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure { err ->
            Log.w(TAG, "Foreground start fallback for simulated mode", err)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                runCatching {
                    ServiceCompat.startForeground(
                        this,
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE
                    )
                }
            }
        }

        lifecycleScope.launch {
            container.savedPlaceRepository.markUsed(config.destination.id, tripStartedAtMillis)
            val enabledRecipients = resolveEnabledSmsRecipients(config)
            container.activeTripRepository.updateSnapshot {
                it.copy(enabledContactsCount = enabledRecipients.size)
            }
            // Fallback start audio if no GPS fix arrives within 3.5 seconds so user gets immediate feedback
            delay(3_500L)
            if (!hasPlayedTripStartSequence && currentConfig != null && !isTripPaused && !hasCompletedArrivalSequence) {
                hasPlayedTripStartSequence = true
                val activeSnap = (container.activeTripRepository.tripState.value as? TripState.Active)?.snapshot
                launchTripStartAudioSequence(
                    config = config,
                    currentPlaceName = activeSnap?.currentPlaceName ?: cachedCurrentPlaceName,
                    estimatedMinutesRemaining = activeSnap?.estimatedMinutesRemaining,
                    prefs = container.alertPreferencesRepository.getCurrent()
                )
            }
        }

        if (config.isSimulatedDemo) {
            startSimulatedApproach(config, startFromStep = 0)
        } else {
            requestLocationUpdates(currentPollingIntervalMs)
            registerDestinationGeofence(config)
        }
    }

    private fun handlePauseTrip() {
        val config = currentConfig ?: return
        if (isTripPaused || hasCompletedArrivalSequence) return
        isTripPaused = true
        stopLocationUpdatesOnly()
        simulationJob?.cancel()
        simulationJob = null
        cancelActiveAlertAudio()

        container.activeTripRepository.updateSnapshot { prev ->
            prev.copy(
                lifecycleStatus = com.rafiqalmahatta.app.domain.model.TripLifecycleStatus.PAUSED,
                statusNote = "الرحلة متوقفة مؤقتًا"
            )
        }
        val state = container.activeTripRepository.tripState.value
        if (state is TripState.Active) {
            notificationManager.notify(NOTIFICATION_ID, buildNotification(state.snapshot))
        }
        lifecycleScope.launch {
            val prefs = container.alertPreferencesRepository.getCurrent()
            val msg = if (AnnouncementFormatter.isArabic(prefs.language)) {
                "تم إيقاف متابعة الرحلة إلى ${config.destination.name} مؤقتًا."
            } else {
                "Trip tracking to ${config.destination.name} paused."
            }
            container.activeTripRepository.emitAccessibilityAnnouncement(msg)
        }
    }

    private fun handleResumeTrip() {
        val config = currentConfig ?: return
        if (!isTripPaused || hasCompletedArrivalSequence) return
        isTripPaused = false

        container.activeTripRepository.updateSnapshot { prev ->
            prev.copy(
                lifecycleStatus = com.rafiqalmahatta.app.domain.model.TripLifecycleStatus.ACTIVE,
                statusNote = if (config.isSimulatedDemo) "وضع المحاكاة التجريبي نشط" else null
            )
        }
        val state = container.activeTripRepository.tripState.value
        if (state is TripState.Active) {
            notificationManager.notify(NOTIFICATION_ID, buildNotification(state.snapshot))
        }
        if (config.isSimulatedDemo) {
            startSimulatedApproach(config, startFromStep = lastSimulatedStep)
        } else {
            requestLocationUpdates(currentPollingIntervalMs)
        }
        lifecycleScope.launch {
            val prefs = container.alertPreferencesRepository.getCurrent()
            val msg = if (AnnouncementFormatter.isArabic(prefs.language)) {
                "تم استئناف متابعة الرحلة إلى ${config.destination.name}."
            } else {
                "Resumed trip tracking to ${config.destination.name}."
            }
            container.activeTripRepository.emitAccessibilityAnnouncement(msg)
        }
    }

    private fun startSimulatedApproach(config: TripConfig, startFromStep: Int = 0) {
        simulationJob?.cancel()
        simulationJob = lifecycleScope.launch {
            val dest = config.destination.location
            val simulatedSpeedMps = 10.0f
            val targetStartMinutes = maxOf(config.leadTimeMinutes + 3, 8).coerceAtMost(25)
            val straightMeters = (targetStartMinutes * 60.0 * simulatedSpeedMps) / 1.22
            val latDelta = (straightMeters * 0.78) / 111_320.0
            val lngDelta = (straightMeters * 0.62) / (111_320.0 * kotlin.math.cos(Math.toRadians(dest.latitude)).coerceAtLeast(0.2))
            val start = GeoPoint(dest.latitude - latDelta, dest.longitude - lngDelta)
            val totalSteps = 32
            for (step in startFromStep.coerceIn(0, totalSteps)..totalSteps) {
                if (!isActive || isTripPaused || hasCompletedArrivalSequence) break
                lastSimulatedStep = step
                val fraction = step.toDouble() / totalSteps.toDouble()
                val simulatedPoint = GeoMath.interpolate(start, dest, fraction)
                handleLocationUpdate(
                    point = simulatedPoint,
                    speedMps = if (step == totalSteps) 0f else simulatedSpeedMps,
                    accuracyMeters = 10f
                )
                if (step < totalSteps && !hasCompletedArrivalSequence) {
                    delay(1_800L)
                }
            }
        }
    }

    private suspend fun handleLocationUpdate(
        point: GeoPoint,
        speedMps: Float?,
        accuracyMeters: Float? = null
    ) {
        if (isTripPaused || hasCompletedArrivalSequence) return
        val config = currentConfig ?: return
        val engine = triggerEngine ?: return
        val now = System.currentTimeMillis()
        val prefs = container.alertPreferencesRepository.getCurrent()

        val etaResult: RouteEtaResult = if (forceOfflineSimulation) {
            RouteEtaResult.Unavailable("Simulated tunnel / offline mode")
        } else if (config.isSimulatedDemo) {
            // In simulation mode, always compute smooth online ETA unless the user explicitly toggles tunnel mode
            val straightMeters = GeoMath.distanceMeters(point, config.destination.location)
            val roadDistance = straightMeters * 1.22
            val etaSeconds = GeoMath.estimateEtaSeconds(
                distanceMeters = straightMeters,
                currentSpeedMps = speedMps ?: 10.0f,
                roadFactor = 1.22
            )
            RouteEtaResult.OnlineEta(
                etaSeconds = etaSeconds,
                distanceMeters = roadDistance,
                summary = "Simulated ETA"
            )
        } else {
            container.routeEtaProvider.estimateEta(
                origin = point,
                destination = config.destination.location,
                currentSpeedMps = speedMps
            )
        }

        val routeProgress = routeProgressTracker?.update(
            currentLocation = point,
            etaResult = etaResult,
            nowMillis = now,
            accuracyMeters = accuracyMeters
        )

        val eval = engine.evaluate(
            currentLocation = point,
            etaResult = etaResult,
            nowMillis = now
        )

        val trafficEval = trafficDetector?.evaluate(
            currentLocation = point,
            remainingDistanceMeters = eval.remainingDistanceMeters,
            speedMps = speedMps,
            etaResult = etaResult,
            nowMillis = now,
            language = prefs.language,
            enabled = config.trafficDelayAlertsEnabled
        )

        val needFreshPlace = eval.shouldSpeakPeriodicLocation ||
            cachedCurrentPlaceName == null ||
            (now - lastPlaceResolveMillis) >= 25_000L

        if (needFreshPlace) {
            lastPlaceResolveMillis = now
            val resolved = kotlinx.coroutines.withTimeoutOrNull(if (config.isSimulatedDemo) 1_500L else 6_000L) {
                container.reverseGeocoderProvider.resolvePlaceName(
                    location = point,
                    language = prefs.language,
                    allowNetwork = !forceOfflineSimulation
                )
            }
            if (!resolved.isNullOrBlank()) {
                cachedCurrentPlaceName = resolved
            }
        }

        if (departureStationName == null) {
            departureStationName = cachedCurrentPlaceName?.takeIf { it.isNotBlank() }
        }

        // --- Trip-Start Calm Sound Effect -> Spoken Announcement Sequence (strictly once on first fix) ---
        if (!hasPlayedTripStartSequence) {
            hasPlayedTripStartSequence = true
            launchTripStartAudioSequence(
                config = config,
                currentPlaceName = cachedCurrentPlaceName,
                estimatedMinutesRemaining = eval.estimatedMinutesRemaining,
                prefs = prefs
            )
        }

        val arabic = AnnouncementFormatter.isArabic(prefs.language)
        if (eval.modeSwitched) {
            val switchMsg = if (eval.trackingMode == TrackingMode.OFFLINE_DISTANCE) {
                if (arabic) {
                    "انقطع الاتصال بالإنترنت. تم التحويل تلقائياً إلى وضع المسافة بدون إنترنت."
                } else {
                    "Network unavailable. Switched automatically to offline distance mode."
                }
            } else {
                if (arabic) {
                    "عاد الاتصال بالإنترنت. تم استئناف حساب الوقت المتوقع للوصول."
                } else {
                    "Network restored. Resumed live ETA tracking."
                }
            }
            container.activeTripRepository.emitAccessibilityAnnouncement(switchMsg)
        }

        val trafficCondition = trafficEval?.condition ?: TrafficCondition.NORMAL
        val trafficDelayMin = trafficEval?.estimatedDelayMinutes ?: 0
        val trafficNote = if (trafficCondition != TrafficCondition.NORMAL) {
            when (trafficCondition) {
                TrafficCondition.ROAD_STANDSTILL -> if (arabic) {
                    "توقف أو زحام شديد على الطريق (تأخير ~${AnnouncementFormatter.formatMinutesArabic(trafficDelayMin.coerceAtLeast(1))})"
                } else {
                    "Road standstill / possible incident (~+$trafficDelayMin min delay)"
                }
                TrafficCondition.SEVERE_INCIDENT -> if (arabic) {
                    "ازدحام شديد أو حادث مروري (تأخير ~${AnnouncementFormatter.formatMinutesArabic(trafficDelayMin.coerceAtLeast(1))})"
                } else {
                    "Severe congestion / incident (~+$trafficDelayMin min delay)"
                }
                else -> if (arabic) {
                    "زحام مروري بطيء (تأخير ~${AnnouncementFormatter.formatMinutesArabic(trafficDelayMin.coerceAtLeast(1))})"
                } else {
                    "Heavy traffic slowdown (~+$trafficDelayMin min delay)"
                }
            }
        } else null

        val enabledRecipients = resolveEnabledSmsRecipients(config)
        val pendingRetryCount = container.pendingSmsQueue.getAll().size

        container.activeTripRepository.updateSnapshot { previous ->
            val effectiveRemaining = routeProgress?.remainingRouteDistanceMeters ?: eval.remainingDistanceMeters
            previous.copy(
                departureStationName = departureStationName ?: previous.departureStationName,
                currentLocation = point,
                currentPlaceName = cachedCurrentPlaceName,
                initialDistanceMeters = previous.initialDistanceMeters ?: effectiveRemaining.takeIf { it > 0.0 },
                totalRouteDistanceMeters = routeProgress?.totalRouteDistanceMeters ?: previous.totalRouteDistanceMeters,
                traveledDistanceMeters = routeProgress?.traveledDistanceMeters ?: previous.traveledDistanceMeters,
                remainingDistanceMeters = effectiveRemaining,
                progressPercent = routeProgress?.progressPercent ?: previous.progressPercent,
                estimatedMinutesRemaining = eval.estimatedMinutesRemaining,
                trackingMode = eval.trackingMode,
                currentSpeedMps = speedMps,
                pollingIntervalMs = eval.recommendedPollingIntervalMs,
                snoozedUntilMillis = engine.activeSnoozedUntilMillis,
                firedAlerts = previous.firedAlerts + eval.newAlerts,
                lastUpdatedMillis = now,
                forceOfflineSimulation = forceOfflineSimulation,
                periodicAnnouncementEnabled = engine.isPeriodicAnnouncementEnabled,
                periodicAnnouncementIntervalMinutes = engine.currentPeriodicIntervalMinutes,
                lastPeriodicAnnouncementMillis = engine.lastPeriodicSpokenAtMillis,
                autoSmsEnabled = liveAutoSmsEnabled,
                enabledContactsCount = enabledRecipients.size,
                pendingRetrySmsCount = pendingRetryCount,
                trafficStatus = trafficCondition,
                trafficDelayMinutes = trafficDelayMin,
                trafficStatusNote = trafficNote
            )
        }

        val latestState = container.activeTripRepository.tripState.value
        if (latestState is TripState.Active) {
            notificationManager.notify(NOTIFICATION_ID, buildNotification(latestState.snapshot))
        }

        if (!config.isSimulatedDemo && eval.recommendedPollingIntervalMs != currentPollingIntervalMs) {
            currentPollingIntervalMs = eval.recommendedPollingIntervalMs
            requestLocationUpdates(currentPollingIntervalMs)
        }

        // --- Periodically drain pending failed SMS queue safely (idempotent) ---
        if (pendingRetryCount > 0 && (now - lastQueueDrainAtMillis) >= 45_000L) {
            lastQueueDrainAtMillis = now
            val drainResult = container.pendingSmsQueue.drainDue(now, container.autoSmsManager)
            if (drainResult.confirmedKeys.isNotEmpty()) {
                drainResult.confirmedKeys.forEach { key ->
                    smsTriggerEngine?.recordRecipientConfirmed(key, now)
                }
                container.activeTripRepository.updateSnapshot { prev ->
                    prev.copy(
                        smsSentCount = prev.smsSentCount + drainResult.confirmedKeys.size,
                        pendingRetrySmsCount = drainResult.remainingCount,
                        lastSmsSentAtMillis = now
                    )
                }
            }
        }

        // --- Verified Arrival Check & Automatic Trip Completion + Auto-Close ---
        val straightDistance = GeoMath.distanceMeters(point, config.destination.location)
        val verifiedArrival = smsTriggerEngine?.isVerifiedArrival(
            straightDistanceMeters = straightDistance,
            newAlerts = eval.newAlerts,
            speedMps = speedMps,
            accuracyMeters = accuracyMeters
        ) == true

        if (verifiedArrival) {
            handleVerifiedArrivalCompletion(
                config = config,
                point = point,
                routeProgress = routeProgress,
                nowMillis = now,
                prefs = prefs
            )
            return
        }

        // --- Automated Modern Standard Arabic SMS updates (Start, 25%, 50%, Material Delay) ---
        val isTripCurrentlyActive = currentConfig != null && latestState is TripState.Active && !isTripPaused && !hasCompletedArrivalSequence
        if (isTripCurrentlyActive && liveAutoSmsEnabled && enabledRecipients.isNotEmpty()) {
            val smsDecision = smsTriggerEngine?.evaluate(
                currentLocation = point,
                remainingDistanceMeters = routeProgress?.remainingRouteDistanceMeters ?: eval.remainingDistanceMeters,
                estimatedMinutesRemaining = eval.estimatedMinutesRemaining,
                newAlerts = eval.newAlerts,
                trafficDelayTriggered = (trafficEval != null && trafficEval.shouldAnnounceAlert && !trafficEval.isRecoveryAnnouncement),
                nowMillis = now,
                detectedDelayMinutes = trafficDelayMin,
                straightDistanceMeters = straightDistance,
                speedMps = speedMps,
                accuracyMeters = accuracyMeters,
                progressPercent = routeProgress?.progressPercent,
                isDistanceReliable = routeProgress?.isDistanceReliable == true,
                isTripActive = true,
                hasResolvedRealLocation = true
            )
            if (smsDecision != null) {
                sendStatusSmsIfConfigured(
                    reason = smsDecision.reason,
                    delayMinutesOverride = smsDecision.delayMinutes.takeIf { it > 0 },
                    previousArrivalClockMillis = smsDecision.previousArrivalClockMillis,
                    etaShiftMinutes = smsDecision.etaShiftMinutes
                )
            }
        }

        // --- Independent Stage Voice Announcements (25% Quarter & 50% Halfway) ---
        val progressPct = routeProgress?.progressPercent
        val reliableProgress = routeProgress?.isDistanceReliable == true && progressPct != null
        var spokeStageMilestone = false
        if (reliableProgress && progressPct != null && config.stageVoiceAnnouncementsEnabled && activeAlertJob?.isActive != true) {
            if (progressPct >= 50 && !hasSpokenHalf50) {
                hasSpokenQuarter25 = true
                hasSpokenHalf50 = true
                spokeStageMilestone = true
                val spoken = AnnouncementFormatter.formatHalfDistanceVoiceAnnouncement(
                    currentPlaceName = cachedCurrentPlaceName,
                    destinationName = config.destination.name,
                    estimatedMinutesRemaining = eval.estimatedMinutesRemaining,
                    language = prefs.language
                )
                lifecycleScope.launch {
                    dispatchStageVoiceAnnouncement(spoken, config, prefs)
                }
            } else if (progressPct >= 25 && !hasSpokenQuarter25) {
                hasSpokenQuarter25 = true
                spokeStageMilestone = true
                val spoken = AnnouncementFormatter.formatQuarterDistanceVoiceAnnouncement(
                    currentPlaceName = cachedCurrentPlaceName,
                    destinationName = config.destination.name,
                    estimatedMinutesRemaining = eval.estimatedMinutesRemaining,
                    language = prefs.language
                )
                lifecycleScope.launch {
                    dispatchStageVoiceAnnouncement(spoken, config, prefs)
                }
            }
        }

        if (eval.newAlerts.isNotEmpty()) {
            // Dispatch the highest-priority alert asynchronously so GPS/simulation loop stays responsive
            val primaryEvent = eval.newAlerts.last()
            launchRepeatingAlertFeedback(primaryEvent, config)
        } else if (!spokeStageMilestone && trafficEval != null && trafficEval.shouldAnnounceAlert && trafficEval.spokenMessage != null && activeAlertJob?.isActive != true) {
            if (config.stageVoiceAnnouncementsEnabled) {
                lifecycleScope.launch {
                    dispatchTrafficDelaySpeech(
                        message = trafficEval.spokenMessage,
                        isRecovery = trafficEval.isRecoveryAnnouncement,
                        config = config
                    )
                }
            }
        } else if (!spokeStageMilestone && eval.shouldSpeakPeriodicLocation && activeAlertJob?.isActive != true) {
            val spokenPlace = cachedCurrentPlaceName ?: if (arabic) "في الطريق" else "On route"
            lifecycleScope.launch {
                dispatchPeriodicLocationSpeech(
                    placeName = spokenPlace,
                    destinationName = config.destination.name,
                    etaMinutes = eval.estimatedMinutesRemaining,
                    distanceMeters = eval.remainingDistanceMeters,
                    config = config
                )
            }
        }
    }

    private fun launchTripStartAudioSequence(
        config: TripConfig,
        currentPlaceName: String?,
        estimatedMinutesRemaining: Int?,
        prefs: com.rafiqalmahatta.app.domain.model.AlertPreferences
    ) {
        val playSound = config.tripStartSoundEnabled && prefs.tripStartSoundEnabled
        val speakVoice = config.stageVoiceAnnouncementsEnabled && prefs.stageVoiceAnnouncementsEnabled
        if (!playSound && !speakVoice) return

        val spokenText = AnnouncementFormatter.formatTripStartVoiceAnnouncement(
            currentPlaceName = currentPlaceName,
            destinationName = config.destination.name,
            estimatedMinutesRemaining = estimatedMinutesRemaining,
            language = prefs.language
        )
        lifecycleScope.launch {
            runCatching {
                container.alertAudioManager.playTripStartChimeThenSpeak(
                    message = spokenText,
                    channel = config.audioChannel,
                    language = prefs.language,
                    playStartSoundEffect = playSound,
                    speakAnnouncement = speakVoice,
                    effectsVolumePercent = config.effectsVolumePercent,
                    speechRate = prefs.ttsSpeechRate,
                    pitch = prefs.ttsPitch,
                    ttsEnginePackage = prefs.ttsEnginePackage,
                    volumeMode = prefs.volumeMode,
                    customVolumePercent = prefs.customVolumePercent
                )
            }.onFailure { err ->
                Log.w(TAG, "Trip start audio sequence failed safely without affecting trip tracking", err)
            }
        }
    }

    private suspend fun dispatchStageVoiceAnnouncement(
        message: String,
        config: TripConfig,
        prefs: com.rafiqalmahatta.app.domain.model.AlertPreferences
    ) {
        container.activeTripRepository.emitAccessibilityAnnouncement(message)
        container.alertAudioManager.playProximityAlert(
            message = message,
            channel = config.audioChannel,
            soundOption = AlertSoundOption.CHIME_GENTLE,
            language = prefs.language,
            speechRate = prefs.ttsSpeechRate,
            pitch = prefs.ttsPitch,
            playChimeFirst = true,
            ttsEnginePackage = prefs.ttsEnginePackage,
            volumeMode = prefs.volumeMode,
            customVolumePercent = prefs.customVolumePercent
        )
    }

    private suspend fun handleVerifiedArrivalCompletion(
        config: TripConfig,
        point: GeoPoint,
        routeProgress: com.rafiqalmahatta.app.domain.engine.RouteProgressSnapshot?,
        nowMillis: Long,
        prefs: com.rafiqalmahatta.app.domain.model.AlertPreferences
    ) {
        if (hasCompletedArrivalSequence) return
        hasCompletedArrivalSequence = true

        // 1. Stop GPS polling, geofencing, simulation, and any looping wake-up alarms immediately
        simulationJob?.cancel()
        simulationJob = null
        stopLocationUpdatesOnly()
        removeDestinationGeofence()
        cancelActiveAlertAudio()

        // 2. Mark trip status as COMPLETED & record arrival timestamp before closing screen
        container.activeTripRepository.updateSnapshot { prev ->
            prev.copy(
                lifecycleStatus = com.rafiqalmahatta.app.domain.model.TripLifecycleStatus.COMPLETED,
                currentLocation = point,
                currentPlaceName = config.destination.name,
                remainingDistanceMeters = 0.0,
                progressPercent = 100,
                estimatedMinutesRemaining = 0,
                completedAtMillis = nowMillis,
                lastUpdatedMillis = nowMillis,
                statusNote = "اكتملت الرحلة بنجاح"
            )
        }

        // 3. Persist trip summary & distance into history BEFORE closing the trip screen
        val activeSnapshot = (container.activeTripRepository.tripState.value as? TripState.Active)?.snapshot
        if (activeSnapshot != null && !hasRecordedHistoryForCurrentTrip) {
            hasRecordedHistoryForCurrentTrip = true
            val totalDist = routeProgress?.totalRouteDistanceMeters
                ?: activeSnapshot.totalRouteDistanceMeters
                ?: activeSnapshot.initialDistanceMeters
                ?: 0.0
            val traveledDist = maxOf(
                routeProgress?.traveledDistanceMeters ?: activeSnapshot.traveledDistanceMeters,
                totalDist
            )
            container.tripHistoryRepository.record(
                TripHistoryEntry(
                    departureName = departureStationName ?: activeSnapshot.departureStationName.orEmpty(),
                    destinationName = config.destination.name,
                    destinationLat = config.destination.latitude,
                    destinationLng = config.destination.longitude,
                    startedAtMillis = activeSnapshot.startedAtMillis,
                    endedAtMillis = nowMillis,
                    completedSuccessfully = true,
                    trackingModeUsed = activeSnapshot.trackingMode,
                    alertsTriggeredCount = activeSnapshot.firedAlerts.size + 1,
                    totalDistanceMeters = totalDist,
                    traveledDistanceMeters = traveledDist
                )
            )
        }

        // 4. Send Arrival SMS to all enabled contacts (any failure is safely queued without blocking completion!)
        if (liveAutoSmsEnabled && config.smsSendOnArrival) {
            runCatching {
                sendStatusSmsIfConfigured(
                    reason = SmsUpdateReason.ARRIVED,
                    forceManual = false,
                    speakIndividualConfirmation = false
                )
            }.onFailure { err ->
                Log.w(TAG, "Arrival SMS dispatch threw safely; proceeding with completion", err)
            }
        }

        // 5. Play arrival vibration + spoken completion/auto-close announcement
        val arrivalVoiceText = AnnouncementFormatter.formatArrivalAutoCloseVoiceAnnouncement(prefs.language)
        container.activeTripRepository.emitAccessibilityAnnouncement(arrivalVoiceText)
        container.hapticManager.vibrateForAlert(AlertStage.ARRIVAL, config.vibrationPattern)

        if (config.stageVoiceAnnouncementsEnabled && prefs.stageVoiceAnnouncementsEnabled) {
            runCatching {
                container.alertAudioManager.playProximityAlert(
                    message = arrivalVoiceText,
                    channel = config.audioChannel,
                    soundOption = config.alertSound,
                    language = prefs.language,
                    speechRate = prefs.ttsSpeechRate,
                    pitch = prefs.ttsPitch,
                    playChimeFirst = true,
                    customSoundUri = config.customSoundUri ?: prefs.customSoundUri,
                    ttsEnginePackage = prefs.ttsEnginePackage,
                    volumeMode = prefs.volumeMode,
                    customVolumePercent = prefs.customVolumePercent
                )
            }
        }

        // 6. Cleanly shut down service & emit strictly one auto-close event to return to Home
        smsTriggerEngine?.clearPersistedState()
        smsTriggerEngine = null
        routeProgressTracker = null
        currentConfig = null
        triggerEngine = null
        trafficDetector = null
        isTripPaused = false
        container.activeTripRepository.setIdle()
        if (config.autoCloseOnArrival) {
            container.activeTripRepository.emitTripAutoClosed(config.destination.name)
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private suspend fun resolveEnabledSmsRecipients(config: TripConfig): List<com.rafiqalmahatta.app.domain.model.TripContact> {
        val allSaved = container.tripContactRepository.getAllOnce()
        if (allSaved.isNotEmpty()) {
            return allSaved.filter { it.isEnabled && it.phoneNumber.isNotBlank() }
        }
        val legacyPhone = config.smsContactPhone.trim()
        return if (legacyPhone.isNotBlank()) {
            listOf(
                com.rafiqalmahatta.app.domain.model.TripContact(
                    id = -1L,
                    name = config.smsContactName.trim(),
                    phoneNumber = legacyPhone,
                    isEnabled = true
                )
            )
        } else {
            emptyList()
        }
    }

    private suspend fun dispatchTrafficDelaySpeech(
        message: String,
        isRecovery: Boolean,
        config: TripConfig
    ) {
        val prefs = container.alertPreferencesRepository.getCurrent()
        container.activeTripRepository.emitAccessibilityAnnouncement(message)
        if (!isRecovery) {
            container.hapticManager.vibrateForAlert(AlertStage.PRE_ALERT, config.vibrationPattern)
        }
        container.alertAudioManager.playProximityAlert(
            message = message,
            channel = config.audioChannel,
            soundOption = if (isRecovery) AlertSoundOption.CHIME_GENTLE else AlertSoundOption.CHIME_URGENT,
            language = prefs.language,
            speechRate = prefs.ttsSpeechRate,
            pitch = prefs.ttsPitch,
            playChimeFirst = true,
            ttsEnginePackage = prefs.ttsEnginePackage,
            volumeMode = prefs.volumeMode,
            customVolumePercent = prefs.customVolumePercent
        )
    }

    private suspend fun handleSimulatedTrafficDelay() {
        val config = currentConfig ?: return
        val detector = trafficDetector ?: return
        val prefs = container.alertPreferencesRepository.getCurrent()
        val snapshot = (container.activeTripRepository.tripState.value as? TripState.Active)?.snapshot
        val prevEta = snapshot?.estimatedMinutesRemaining ?: 6
        val newEta = prevEta + 7
        val now = System.currentTimeMillis()
        val prevArrivalMillis = now + prevEta * 60_000L
        val eval = detector.triggerSimulatedDelay(
            delayMinutes = 7,
            newEtaMinutes = newEta,
            language = prefs.language
        )
        val arabic = AnnouncementFormatter.isArabic(prefs.language)
        val note = if (arabic) {
            "محاكاة زحام / حادث مروري (تأخير ~7 دقائق)"
        } else {
            "Simulated traffic jam / incident (+7 min delay)"
        }
        container.activeTripRepository.updateSnapshot { prev ->
            prev.copy(
                trafficStatus = eval.condition,
                trafficDelayMinutes = eval.estimatedDelayMinutes,
                trafficStatusNote = note,
                estimatedMinutesRemaining = newEta
            )
        }
        val recipients = resolveEnabledSmsRecipients(config)
        if (liveAutoSmsEnabled && recipients.isNotEmpty() && config.smsSendOnDelay) {
            sendStatusSmsIfConfigured(
                reason = SmsUpdateReason.TRAFFIC_DELAY,
                delayMinutesOverride = 7,
                previousArrivalClockMillis = prevArrivalMillis,
                etaShiftMinutes = 7
            )
        }
        if (config.stageVoiceAnnouncementsEnabled) {
            eval.spokenMessage?.let { msg ->
                dispatchTrafficDelaySpeech(msg, isRecovery = false, config = config)
            }
        }
    }

    private fun handleAutoSmsToggle(enabled: Boolean) {
        liveAutoSmsEnabled = enabled
        currentConfig = currentConfig?.copy(autoSmsEnabled = enabled)
        container.activeTripRepository.updateSnapshot { prev ->
            prev.copy(
                config = prev.config.copy(autoSmsEnabled = enabled),
                autoSmsEnabled = enabled,
                lastSmsStatusNote = if (enabled) null else prev.lastSmsStatusNote,
                lastSmsBlockedByOem = if (enabled) false else prev.lastSmsBlockedByOem
            )
        }
        lifecycleScope.launch {
            val prefs = container.alertPreferencesRepository.getCurrent()
            val arabic = AnnouncementFormatter.isArabic(prefs.language)
            val msg = if (enabled) {
                if (arabic) "تم تفعيل إرسال رسائل SMS التلقائية لهذه الرحلة." else "Auto-SMS updates enabled for this trip."
            } else {
                if (arabic) "تم إيقاف رسائل SMS التلقائية مؤقتاً لهذه الرحلة." else "Auto-SMS updates paused for this trip."
            }
            container.activeTripRepository.emitAccessibilityAnnouncement(msg)
        }
    }

    private fun handleUpdateSmsContact(name: String, phone: String, enableAutoSms: Boolean) {
        val cleanName = name.trim()
        val cleanPhone = phone.trim()
        val effectiveEnabled = enableAutoSms && cleanPhone.isNotBlank()
        liveAutoSmsEnabled = effectiveEnabled
        currentConfig = currentConfig?.copy(
            smsContactName = cleanName,
            smsContactPhone = cleanPhone,
            autoSmsEnabled = effectiveEnabled
        )
        container.activeTripRepository.updateSnapshot { prev ->
            prev.copy(
                config = prev.config.copy(
                    smsContactName = cleanName,
                    smsContactPhone = cleanPhone,
                    autoSmsEnabled = effectiveEnabled
                ),
                autoSmsEnabled = effectiveEnabled,
                lastSmsStatusNote = null,
                lastSmsBlockedByOem = false
            )
        }
        lifecycleScope.launch {
            val prefs = container.alertPreferencesRepository.getCurrent()
            val arabic = AnnouncementFormatter.isArabic(prefs.language)
            val who = cleanName.ifBlank { cleanPhone }
            val msg = if (cleanPhone.isNotBlank()) {
                if (arabic) "تم تحديث جهة اتصال SMS إلى $who." else "Updated SMS contact to $who."
            } else {
                if (arabic) "تم مسح رقم جهة اتصال SMS." else "Cleared SMS contact number."
            }
            container.activeTripRepository.emitAccessibilityAnnouncement(msg)
        }
    }

    private suspend fun sendStatusSmsIfConfigured(
        reason: SmsUpdateReason,
        forceManual: Boolean = false,
        delayMinutesOverride: Int? = null,
        previousArrivalClockMillis: Long? = null,
        etaShiftMinutes: Int = 0,
        speakIndividualConfirmation: Boolean = true
    ) {
        // Never send any automatic or trip SMS outside an active trip
        val config = currentConfig ?: return
        val activeState = container.activeTripRepository.tripState.value as? TripState.Active ?: return
        val snapshot = activeState.snapshot

        val prefs = container.alertPreferencesRepository.getCurrent()
        val arabic = AnnouncementFormatter.isArabic(prefs.language)
        val recipients = resolveEnabledSmsRecipients(config)

        if (recipients.isEmpty()) {
            if (forceManual) {
                val msg = if (arabic) {
                    "لا توجد جهات اتصال مفعّلة لاستقبال رسائل الرحلة."
                } else {
                    "No enabled contacts are configured for trip SMS."
                }
                container.activeTripRepository.emitAccessibilityAnnouncement(msg)
            }
            return
        }

        val now = System.currentTimeMillis()
        val effectiveDelayMinutes = delayMinutesOverride
            ?: snapshot.trafficDelayMinutes.takeIf { it > 0 }
            ?: etaShiftMinutes.takeIf { it > 0 }
            ?: 0

        val smsBody = AutoSmsFormatter.formatTripSms(
            reason = reason,
            destinationName = config.destination.name,
            currentPlaceName = snapshot.currentPlaceName ?: cachedCurrentPlaceName,
            currentLocation = snapshot.currentLocation,
            estimatedMinutesRemaining = snapshot.estimatedMinutesRemaining,
            remainingDistanceMeters = snapshot.remainingDistanceMeters,
            trafficCondition = snapshot.trafficStatus,
            trafficDelayMinutes = effectiveDelayMinutes,
            previousArrivalClockMillis = previousArrivalClockMillis,
            etaShiftMinutes = etaShiftMinutes,
            language = prefs.language,
            nowMillis = now
        )

        var confirmedCount = 0
        var queuedCount = 0
        var lastUsedSimSlot: Int? = null
        var lastErrorMsg: String? = null
        var blockedByOem = false
        val confirmedNames = mutableListOf<String>()

        for (contact in recipients) {
            val normalizedPhone = contact.phoneNumber.trim()
            if (normalizedPhone.isBlank()) continue
            val eventRecipientKey = if (forceManual) {
                "${currentTripSessionKey}:MANUAL:${now}:${normalizedPhone}"
            } else {
                "${currentTripSessionKey}:${reason.name}:${effectiveDelayMinutes}:${normalizedPhone}"
            }
            if (!forceManual && smsTriggerEngine?.hasSentToRecipient(eventRecipientKey) == true) {
                continue
            }

            val result = container.autoSmsManager.sendSmsConfirmed(normalizedPhone, smsBody)
            val label = contact.name.ifBlank { normalizedPhone }
            when (result) {
                is SmsSendResult.Sent -> {
                    confirmedCount++
                    lastUsedSimSlot = result.usedSimSlot ?: lastUsedSimSlot
                    confirmedNames += label
                    smsTriggerEngine?.recordRecipientConfirmed(eventRecipientKey, now)
                }
                SmsSendResult.MissingPermission -> {
                    lastErrorMsg = if (arabic) {
                        "تعذّر إرسال SMS: يرجى منح إذن إرسال الرسائل النصية."
                    } else {
                        "SMS not sent: please grant SEND_SMS permission."
                    }
                }
                is SmsSendResult.SecurityBlocked -> {
                    blockedByOem = true
                    lastErrorMsg = if (arabic) {
                        "قيّد الهاتف إرسال SMS التلقائي في الخلفية (تأكد من منح إذن الرسائل والهاتف)."
                    } else {
                        "Device/OEM restricted direct SMS (${result.details})."
                    }
                }
                SmsSendResult.InvalidPhoneNumber -> {
                    lastErrorMsg = if (arabic) "رقم الهاتف ($label) غير صالح." else "Phone number ($label) is invalid."
                }
                is SmsSendResult.Failed -> {
                    // Queue safely for idempotent retry when network/signal recovers
                    container.pendingSmsQueue.enqueue(
                        com.rafiqalmahatta.app.sms.QueuedSmsMessage(
                            idempotencyKey = eventRecipientKey,
                            recipientName = label,
                            recipientPhone = normalizedPhone,
                            body = smsBody,
                            reason = reason,
                            createdAtMillis = now,
                            nextRetryAfterMillis = now + 45_000L
                        )
                    )
                    queuedCount++
                    lastErrorMsg = if (arabic) {
                        "تعذّر تأكيد إرسال الرسالة إلى $label؛ تم حفظها لإعادة المحاولة تلقائيًا."
                    } else {
                        "Could not confirm SMS to $label; queued for automatic retry."
                    }
                }
            }
        }

        if (confirmedCount > 0) {
            smsTriggerEngine?.markSent(
                reason = reason,
                location = snapshot.currentLocation,
                estimatedMinutesRemaining = snapshot.estimatedMinutesRemaining,
                nowMillis = now,
                delayMinutesSent = effectiveDelayMinutes
            )
            val recipientsSummary = if (confirmedNames.size == 1) {
                confirmedNames.first()
            } else {
                if (arabic) "${confirmedNames.size} جهات اتصال" else "${confirmedNames.size} contacts"
            }
            val simLabelAr = lastUsedSimSlot?.let { slot ->
                if (slot == 1) " عبر الشريحة الأولى" else " عبر الشريحة $slot"
            }.orEmpty()
            val simLabelEn = lastUsedSimSlot?.let { " via SIM $it" }.orEmpty()

            val spokenConfirmation = when (reason) {
                SmsUpdateReason.TRIP_STARTED -> if (arabic) {
                    "تم إرسال رسالة بدء الرحلة إلى $recipientsSummary$simLabelAr."
                } else {
                    "Trip start message sent to $recipientsSummary$simLabelEn."
                }
                SmsUpdateReason.QUARTER_DISTANCE -> if (arabic) {
                    "تم إرسال رسالة قطع ربع المسافة إلى $recipientsSummary$simLabelAr."
                } else {
                    "Quarter-distance message sent to $recipientsSummary$simLabelEn."
                }
                SmsUpdateReason.HALF_DISTANCE -> if (arabic) {
                    "تم إرسال رسالة قطع نصف المسافة إلى $recipientsSummary$simLabelAr."
                } else {
                    "Half-distance message sent to $recipientsSummary$simLabelEn."
                }
                SmsUpdateReason.TRAFFIC_DELAY,
                SmsUpdateReason.ETA_CLOCK_CHANGED -> if (arabic) {
                    "تم إرسال رسالة التأخير إلى $recipientsSummary$simLabelAr."
                } else {
                    "Delay update message sent to $recipientsSummary$simLabelEn."
                }
                SmsUpdateReason.ARRIVED -> if (arabic) {
                    "تم إرسال رسالة الوصول إلى $recipientsSummary$simLabelAr."
                } else {
                    "Arrival confirmation message sent to $recipientsSummary$simLabelEn."
                }
                else -> if (arabic) {
                    "تم إرسال الرسالة إلى $recipientsSummary$simLabelAr."
                } else {
                    "Message sent to $recipientsSummary$simLabelEn."
                }
            }
            val note = "$spokenConfirmation (${AutoSmsFormatter.formatClockTime(now, arabic)})"
            container.activeTripRepository.updateSnapshot { prev ->
                prev.copy(
                    smsSentCount = prev.smsSentCount + confirmedCount,
                    pendingRetrySmsCount = container.pendingSmsQueue.getAll().size,
                    lastSmsSentAtMillis = now,
                    lastSmsStatusNote = note,
                    lastSmsBlockedByOem = false
                )
            }
            container.activeTripRepository.emitAccessibilityAnnouncement(spokenConfirmation)
            if (speakIndividualConfirmation && activeAlertJob?.isActive != true && !hasCompletedArrivalSequence) {
                lifecycleScope.launch {
                    container.alertAudioManager.playProximityAlert(
                        message = spokenConfirmation,
                        channel = config.audioChannel,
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
            }
        } else {
            smsTriggerEngine?.markFailed(now)
            val err = lastErrorMsg ?: if (arabic) {
                "لم يتم تأكيد إرسال الرسالة النصية."
            } else {
                "SMS delivery could not be confirmed."
            }
            container.activeTripRepository.updateSnapshot { prev ->
                prev.copy(
                    pendingRetrySmsCount = container.pendingSmsQueue.getAll().size,
                    lastSmsStatusNote = err,
                    lastSmsBlockedByOem = blockedByOem
                )
            }
            if (forceManual || queuedCount > 0) {
                container.activeTripRepository.emitAccessibilityAnnouncement(err)
            }
        }
    }

    private fun launchRepeatingAlertFeedback(event: FiredAlertEvent, config: TripConfig) {
        cancelActiveAlertAudio()
        activeAlertJob = lifecycleScope.launch {
            val prefs = container.alertPreferencesRepository.getCurrent()
            val spokenText = AnnouncementFormatter.formatAlertAnnouncement(event, prefs.language)
            container.activeTripRepository.emitAccessibilityAnnouncement(spokenText)

            container.activeTripRepository.updateSnapshot { it.copy(isAlertAudioPlaying = true) }
            try {
                // Use configured wake-up repeats for primary/final/arrival/extra alerts
                val repeats = when (event.stage) {
                    AlertStage.PRE_ALERT -> config.alertRepeatCount.coerceAtMost(2).coerceAtLeast(1)
                    else -> config.alertRepeatCount // 0 = continuous wake-up until Silence/Snooze/Stop
                }

                val useDangerSound = if (
                    config.dangerAlarmEnabled &&
                    (event.stage == AlertStage.FINAL_ALERT || event.stage == AlertStage.ARRIVAL)
                ) {
                    config.dangerAlarmSound
                } else {
                    null
                }

                container.alertAudioManager.playRepeatingProximityAlert(
                    message = spokenText,
                    channel = config.audioChannel,
                    soundOption = config.alertSound,
                    language = prefs.language,
                    speechRate = prefs.ttsSpeechRate,
                    pitch = prefs.ttsPitch,
                    customSoundUri = config.customSoundUri ?: prefs.customSoundUri,
                    ttsEnginePackage = prefs.ttsEnginePackage,
                    volumeMode = prefs.volumeMode,
                    customVolumePercent = prefs.customVolumePercent,
                    dangerAlarmSound = useDangerSound,
                    repeatCount = repeats,
                    onCycleStart = {
                        container.hapticManager.vibrateForAlert(event.stage, config.vibrationPattern)
                    }
                )
            } finally {
                container.activeTripRepository.updateSnapshot { it.copy(isAlertAudioPlaying = false) }
            }

            if (event.stage == AlertStage.ARRIVAL && prefs.autoStopAfterArrival) {
                delay(45_000L)
                if (currentConfig != null) {
                    stopTrackingTrip(completedSuccessfully = true)
                }
            }
        }
    }

    private suspend fun dispatchPeriodicLocationSpeech(
        placeName: String,
        destinationName: String,
        etaMinutes: Int?,
        distanceMeters: Double,
        config: TripConfig
    ) {
        val prefs = container.alertPreferencesRepository.getCurrent()
        val spoken = AnnouncementFormatter.formatPeriodicLocationAnnouncement(
            currentPlaceName = placeName,
            destinationName = destinationName,
            estimatedMinutesRemaining = etaMinutes,
            remainingDistanceMeters = distanceMeters,
            language = prefs.language
        )
        container.activeTripRepository.emitAccessibilityAnnouncement(spoken)
        container.alertAudioManager.playProximityAlert(
            message = spoken,
            channel = config.audioChannel,
            soundOption = AlertSoundOption.CHIME_GENTLE,
            language = prefs.language,
            speechRate = prefs.ttsSpeechRate,
            pitch = prefs.ttsPitch,
            playChimeFirst = true,
            ttsEnginePackage = prefs.ttsEnginePackage,
            volumeMode = prefs.volumeMode,
            customVolumePercent = prefs.customVolumePercent
        )
    }

    private fun handleSilenceCurrentAlert() {
        cancelActiveAlertAudio()
        lifecycleScope.launch {
            val prefs = container.alertPreferencesRepository.getCurrent()
            val msg = if (AnnouncementFormatter.isArabic(prefs.language)) {
                "تم إسكات التنبيه الحالي."
            } else {
                "Current alert silenced."
            }
            container.activeTripRepository.emitAccessibilityAnnouncement(msg)
        }
    }

    private fun cancelActiveAlertAudio() {
        activeAlertJob?.cancel()
        activeAlertJob = null
        container.alertAudioManager.stopSpeaking()
        container.hapticManager.cancel()
        container.activeTripRepository.updateSnapshot { it.copy(isAlertAudioPlaying = false) }
    }

    private fun handlePeriodicSettingUpdate(enabled: Boolean, intervalMinutes: Int?) {
        val engine = triggerEngine ?: return
        engine.updatePeriodicAnnouncement(enabled, intervalMinutes)
        container.activeTripRepository.updateSnapshot { previous ->
            previous.copy(
                periodicAnnouncementEnabled = engine.isPeriodicAnnouncementEnabled,
                periodicAnnouncementIntervalMinutes = engine.currentPeriodicIntervalMinutes
            )
        }
        lifecycleScope.launch {
            val prefs = container.alertPreferencesRepository.getCurrent()
            val arabic = AnnouncementFormatter.isArabic(prefs.language)
            val msg = if (enabled) {
                if (arabic) {
                    "تم تفعيل نطق الموقع الحالي كل ${AnnouncementFormatter.formatMinutesArabic(engine.currentPeriodicIntervalMinutes)}."
                } else {
                    "Periodic location announcements enabled every ${engine.currentPeriodicIntervalMinutes} minutes."
                }
            } else {
                if (arabic) {
                    "تم إيقاف نطق الموقع الدوري."
                } else {
                    "Periodic location announcements turned off."
                }
            }
            container.activeTripRepository.emitAccessibilityAnnouncement(msg)
        }
    }

    private suspend fun handleGeofenceEntry() {
        val config = currentConfig ?: return
        val engine = triggerEngine ?: return
        val alertEvent = engine.onGeofenceEntered(System.currentTimeMillis()) ?: return

        container.activeTripRepository.updateSnapshot { previous ->
            previous.copy(
                trackingMode = TrackingMode.OFFLINE_DISTANCE,
                firedAlerts = previous.firedAlerts + alertEvent,
                lastUpdatedMillis = alertEvent.triggeredAtMillis
            )
        }
        launchRepeatingAlertFeedback(alertEvent, config)
    }

    private fun handleSnooze() {
        val engine = triggerEngine ?: return
        val until = engine.snooze(System.currentTimeMillis(), AlertTriggerEngine.DEFAULT_SNOOZE_DURATION_MS)
        cancelActiveAlertAudio()

        container.activeTripRepository.updateSnapshot { previous ->
            previous.copy(snoozedUntilMillis = until)
        }

        lifecycleScope.launch {
            val prefs = container.alertPreferencesRepository.getCurrent()
            val msg = if (AnnouncementFormatter.isArabic(prefs.language)) {
                "تم تأجيل التنبيه لمدة دقيقتين."
            } else {
                "Alert snoozed for 2 minutes."
            }
            container.activeTripRepository.emitAccessibilityAnnouncement(msg)
        }

        val state = container.activeTripRepository.tripState.value
        if (state is TripState.Active) {
            notificationManager.notify(NOTIFICATION_ID, buildNotification(state.snapshot))
        }
    }

    private fun stopTrackingTrip(completedSuccessfully: Boolean) {
        simulationJob?.cancel()
        simulationJob = null
        cancelActiveAlertAudio()
        stopLocationUpdatesOnly()
        removeDestinationGeofence()

        val activeSnapshot = (container.activeTripRepository.tripState.value as? TripState.Active)?.snapshot
        if (activeSnapshot != null && !hasRecordedHistoryForCurrentTrip) {
            hasRecordedHistoryForCurrentTrip = true
            lifecycleScope.launch {
                val arrived = completedSuccessfully ||
                    activeSnapshot.firedAlerts.any { it.stage == AlertStage.ARRIVAL }
                val totalDist = activeSnapshot.totalRouteDistanceMeters
                    ?: activeSnapshot.initialDistanceMeters
                    ?: 0.0
                container.tripHistoryRepository.record(
                    TripHistoryEntry(
                        departureName = departureStationName ?: activeSnapshot.departureStationName.orEmpty(),
                        destinationName = activeSnapshot.config.destination.name,
                        destinationLat = activeSnapshot.config.destination.latitude,
                        destinationLng = activeSnapshot.config.destination.longitude,
                        startedAtMillis = activeSnapshot.startedAtMillis,
                        endedAtMillis = System.currentTimeMillis(),
                        completedSuccessfully = arrived,
                        trackingModeUsed = activeSnapshot.trackingMode,
                        alertsTriggeredCount = activeSnapshot.firedAlerts.size,
                        totalDistanceMeters = totalDist,
                        traveledDistanceMeters = activeSnapshot.traveledDistanceMeters
                    )
                )
                val prefs = container.alertPreferencesRepository.getCurrent()
                val stopMsg = if (AnnouncementFormatter.isArabic(prefs.language)) {
                    "تم إنهاء متابعة الرحلة."
                } else {
                    "Trip tracking stopped."
                }
                container.activeTripRepository.emitAccessibilityAnnouncement(stopMsg)
            }
        }

        container.activeTripRepository.setIdle()
        smsTriggerEngine?.clearPersistedState()
        smsTriggerEngine = null
        routeProgressTracker = null
        trafficDetector = null
        currentConfig = null
        triggerEngine = null
        isTripPaused = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun requestLocationUpdates(intervalMs: Long) {
        if (!hasLocationPermission()) {
            Log.w(TAG, "Missing location permission; cannot start FusedLocationProviderClient")
            return
        }
        stopLocationUpdatesOnly()

        val hasFine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
            .setMinUpdateIntervalMillis((intervalMs / 2L).coerceAtLeast(2_000L))
            .setGranularity(if (hasFine) Granularity.GRANULARITY_FINE else Granularity.GRANULARITY_COARSE)
            .setWaitForAccurateLocation(false)
            .build()

        try {
            fusedLocationClient.requestLocationUpdates(
                request,
                locationCallback,
                Looper.getMainLooper()
            )
        } catch (se: SecurityException) {
            Log.e(TAG, "Location permission denied at runtime", se)
        }
    }

    private fun stopLocationUpdatesOnly() {
        runCatching { fusedLocationClient.removeLocationUpdates(locationCallback) }
    }

    private fun registerDestinationGeofence(config: TripConfig) {
        if (!hasLocationPermission()) return
        val radius = config.offlineRadiusMeters.toFloat().coerceAtLeast(150f)
        val geofence = Geofence.Builder()
            .setRequestId(GEOFENCE_REQUEST_ID)
            .setCircularRegion(
                config.destination.latitude,
                config.destination.longitude,
                radius
            )
            .setExpirationDuration(Geofence.NEVER_EXPIRE)
            .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER)
            .build()

        val geofenceRequest = GeofencingRequest.Builder()
            .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER)
            .addGeofence(geofence)
            .build()

        try {
            geofencingClient.addGeofences(geofenceRequest, geofencePendingIntent())
        } catch (e: SecurityException) {
            Log.w(TAG, "Unable to register geofence fallback", e)
        }
    }

    private fun removeDestinationGeofence() {
        runCatching {
            geofencingClient.removeGeofences(listOf(GEOFENCE_REQUEST_ID))
        }
    }

    private fun geofencePendingIntent(): PendingIntent {
        val intent = Intent(this, GeofenceBroadcastReceiver::class.java)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        return PendingIntent.getBroadcast(this, 2001, intent, flags)
    }

    private fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    private fun ensureNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_tracking_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_tracking_desc)
            setSound(null, null)
            enableVibration(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun buildNotification(snapshot: TripSnapshot): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            1001,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(this, TripTrackingService::class.java).apply {
            action = ACTION_SNOOZE
        }
        val snoozePendingIntent = PendingIntent.getService(
            this,
            1002,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, TripTrackingService::class.java).apply {
            action = ACTION_STOP_TRIP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1003,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val destName = snapshot.config.destination.name
        val pausedPrefix = if (snapshot.lifecycleStatus == com.rafiqalmahatta.app.domain.model.TripLifecycleStatus.PAUSED) {
            "متوقفة مؤقتًا • "
        } else {
            ""
        }
        val title = pausedPrefix + getString(R.string.notification_trip_title, destName)

        val modeLabel = if (snapshot.trackingMode == TrackingMode.ONLINE_ETA) {
            "Online ETA • تتبع بالوقت"
        } else {
            "Offline Distance • وضع المسافة"
        }
        val statusBody = buildString {
            val eta = snapshot.estimatedMinutesRemaining
            val dist = snapshot.remainingDistanceMeters
            val pct = snapshot.progressPercent
            if (eta != null) {
                append("متبقي ~${AnnouncementFormatter.formatMinutesArabic(eta)}")
            }
            if (dist != null) {
                if (isNotEmpty()) append(" • ")
                append(AnnouncementFormatter.formatDistance(dist, AppLanguage.ARABIC))
            }
            if (pct != null) {
                if (isNotEmpty()) append(" • ")
                append("التقدم $pct%")
            }
            if (isEmpty()) {
                append("جارٍ تحديد الموقع...")
            }
            snapshot.currentPlaceName?.let { place ->
                append(" • $place")
            }
            append(" ($modeLabel)")
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_station)
            .setContentTitle(title)
            .setContentText(statusBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText(statusBody))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setContentIntent(contentPendingIntent)
            .addAction(0, getString(R.string.notification_action_snooze), snoozePendingIntent)
            .addAction(0, getString(R.string.notification_action_stop), stopPendingIntent)
            .build()
    }

    override fun onDestroy() {
        simulationJob?.cancel()
        cancelActiveAlertAudio()
        stopLocationUpdatesOnly()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "TripTrackingService"
        private const val CHANNEL_ID = "rafiq_active_trip_channel"
        private const val NOTIFICATION_ID = 7001
        private const val GEOFENCE_REQUEST_ID = "rafiq_destination_geofence"

        const val ACTION_START_TRIP = "com.rafiqalmahatta.app.action.START_TRIP"
        const val ACTION_PAUSE_TRIP = "com.rafiqalmahatta.app.action.PAUSE_TRIP"
        const val ACTION_RESUME_TRIP = "com.rafiqalmahatta.app.action.RESUME_TRIP"
        const val ACTION_SNOOZE = "com.rafiqalmahatta.app.action.SNOOZE"
        const val ACTION_SILENCE_ALERT = "com.rafiqalmahatta.app.action.SILENCE_ALERT"
        const val ACTION_STOP_TRIP = "com.rafiqalmahatta.app.action.STOP_TRIP"
        const val ACTION_GEOFENCE_ENTERED = "com.rafiqalmahatta.app.action.GEOFENCE_ENTERED"
        const val ACTION_TOGGLE_OFFLINE_SIM = "com.rafiqalmahatta.app.action.TOGGLE_OFFLINE_SIM"
        const val ACTION_SET_PERIODIC_ANNOUNCEMENT = "com.rafiqalmahatta.app.action.SET_PERIODIC_ANNOUNCEMENT"
        const val ACTION_SET_AUTO_SMS = "com.rafiqalmahatta.app.action.SET_AUTO_SMS"
        const val ACTION_UPDATE_SMS_CONTACT = "com.rafiqalmahatta.app.action.UPDATE_SMS_CONTACT"
        const val ACTION_SEND_SMS_NOW = "com.rafiqalmahatta.app.action.SEND_SMS_NOW"
        const val ACTION_SIMULATE_TRAFFIC_DELAY = "com.rafiqalmahatta.app.action.SIMULATE_TRAFFIC_DELAY"

        private const val EXTRA_PLACE_ID = "extra_place_id"
        private const val EXTRA_PLACE_NAME = "extra_place_name"
        private const val EXTRA_PLACE_ADDRESS = "extra_place_address"
        private const val EXTRA_PLACE_LAT = "extra_place_lat"
        private const val EXTRA_PLACE_LNG = "extra_place_lng"
        private const val EXTRA_LEAD_MIN = "extra_lead_min"
        private const val EXTRA_PRE_MIN = "extra_pre_min"
        private const val EXTRA_FINAL_MIN = "extra_final_min"
        private const val EXTRA_EXTRA_ALERT_MINUTES = "extra_extra_alert_minutes"
        private const val EXTRA_REPEAT_COUNT = "extra_repeat_count"
        private const val EXTRA_DANGER_ALARM_ENABLED = "extra_danger_alarm_enabled"
        private const val EXTRA_DANGER_ALARM_SOUND = "extra_danger_alarm_sound"
        private const val EXTRA_OFFLINE_RADIUS = "extra_offline_radius"
        private const val EXTRA_AUDIO_CHANNEL = "extra_audio_channel"
        private const val EXTRA_ALERT_SOUND = "extra_alert_sound"
        private const val EXTRA_CUSTOM_SOUND_URI = "extra_custom_sound_uri"
        private const val EXTRA_VIBRATION = "extra_vibration"
        private const val EXTRA_PERIODIC_ENABLED = "extra_periodic_enabled"
        private const val EXTRA_PERIODIC_INTERVAL_MIN = "extra_periodic_interval_min"
        private const val EXTRA_AUTO_SMS_ENABLED = "extra_auto_sms_enabled"
        private const val EXTRA_SMS_CONTACT_NAME = "extra_sms_contact_name"
        private const val EXTRA_SMS_CONTACT_PHONE = "extra_sms_contact_phone"
        private const val EXTRA_SMS_INTERVAL_MIN = "extra_sms_interval_min"
        private const val EXTRA_SMS_DISTANCE_STEP_METERS = "extra_sms_distance_step_meters"
        private const val EXTRA_SMS_ETA_CHANGE_MIN = "extra_sms_eta_change_min"
        private const val EXTRA_SMS_ON_STATUS_CHANGE = "extra_sms_on_status_change"
        private const val EXTRA_SMS_SEND_ON_START = "extra_sms_send_on_start"
        private const val EXTRA_SMS_SEND_ON_QUARTER = "extra_sms_send_on_quarter"
        private const val EXTRA_SMS_SEND_ON_HALF = "extra_sms_send_on_half"
        private const val EXTRA_SMS_SEND_ON_DELAY = "extra_sms_send_on_delay"
        private const val EXTRA_SMS_SEND_ON_ARRIVAL = "extra_sms_send_on_arrival"
        private const val EXTRA_TRIP_START_SOUND_ENABLED = "extra_trip_start_sound_enabled"
        private const val EXTRA_STAGE_VOICE_ENABLED = "extra_stage_voice_enabled"
        private const val EXTRA_EFFECTS_VOLUME = "extra_effects_volume"
        private const val EXTRA_AUTO_CLOSE_ON_ARRIVAL = "extra_auto_close_on_arrival"
        private const val EXTRA_TRAFFIC_ALERTS_ENABLED = "extra_traffic_alerts_enabled"
        private const val EXTRA_TRAFFIC_THRESHOLD_MIN = "extra_traffic_threshold_min"
        private const val EXTRA_SIMULATED_DEMO = "extra_simulated_demo"

        fun startTrip(context: Context, config: TripConfig) {
            val intent = Intent(context, TripTrackingService::class.java).apply {
                action = ACTION_START_TRIP
                putExtra(EXTRA_PLACE_ID, config.destination.id)
                putExtra(EXTRA_PLACE_NAME, config.destination.name)
                putExtra(EXTRA_PLACE_ADDRESS, config.destination.address)
                putExtra(EXTRA_PLACE_LAT, config.destination.latitude)
                putExtra(EXTRA_PLACE_LNG, config.destination.longitude)
                putExtra(EXTRA_LEAD_MIN, config.leadTimeMinutes)
                putExtra(EXTRA_PRE_MIN, config.preAlertMinutes ?: -1)
                putExtra(EXTRA_FINAL_MIN, config.finalAlertMinutes ?: -1)
                putExtra(EXTRA_EXTRA_ALERT_MINUTES, config.extraAlertMinutes.toIntArray())
                putExtra(EXTRA_REPEAT_COUNT, config.alertRepeatCount)
                putExtra(EXTRA_DANGER_ALARM_ENABLED, config.dangerAlarmEnabled)
                putExtra(EXTRA_DANGER_ALARM_SOUND, config.dangerAlarmSound.name)
                putExtra(EXTRA_OFFLINE_RADIUS, config.offlineRadiusMeters)
                putExtra(EXTRA_AUDIO_CHANNEL, config.audioChannel.name)
                putExtra(EXTRA_ALERT_SOUND, config.alertSound.name)
                putExtra(EXTRA_CUSTOM_SOUND_URI, config.customSoundUri)
                putExtra(EXTRA_VIBRATION, config.vibrationPattern.name)
                putExtra(EXTRA_PERIODIC_ENABLED, config.periodicAnnouncementEnabled)
                putExtra(EXTRA_PERIODIC_INTERVAL_MIN, config.periodicAnnouncementIntervalMinutes)
                putExtra(EXTRA_AUTO_SMS_ENABLED, config.autoSmsEnabled)
                putExtra(EXTRA_SMS_CONTACT_NAME, config.smsContactName)
                putExtra(EXTRA_SMS_CONTACT_PHONE, config.smsContactPhone)
                putExtra(EXTRA_SMS_INTERVAL_MIN, config.smsIntervalMinutes)
                putExtra(EXTRA_SMS_DISTANCE_STEP_METERS, config.smsDistanceStepMeters)
                putExtra(EXTRA_SMS_ETA_CHANGE_MIN, config.smsEtaChangeThresholdMinutes)
                putExtra(EXTRA_SMS_ON_STATUS_CHANGE, config.smsOnStatusChange)
                putExtra(EXTRA_SMS_SEND_ON_START, config.smsSendOnTripStart)
                putExtra(EXTRA_SMS_SEND_ON_QUARTER, config.smsSendOnQuarterDistance)
                putExtra(EXTRA_SMS_SEND_ON_HALF, config.smsSendOnHalfDistance)
                putExtra(EXTRA_SMS_SEND_ON_DELAY, config.smsSendOnDelay)
                putExtra(EXTRA_SMS_SEND_ON_ARRIVAL, config.smsSendOnArrival)
                putExtra(EXTRA_TRIP_START_SOUND_ENABLED, config.tripStartSoundEnabled)
                putExtra(EXTRA_STAGE_VOICE_ENABLED, config.stageVoiceAnnouncementsEnabled)
                putExtra(EXTRA_EFFECTS_VOLUME, config.effectsVolumePercent)
                putExtra(EXTRA_AUTO_CLOSE_ON_ARRIVAL, config.autoCloseOnArrival)
                putExtra(EXTRA_TRAFFIC_ALERTS_ENABLED, config.trafficDelayAlertsEnabled)
                putExtra(EXTRA_TRAFFIC_THRESHOLD_MIN, config.trafficDelayThresholdMinutes)
                putExtra(EXTRA_SIMULATED_DEMO, config.isSimulatedDemo)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun pauseTrip(context: Context) {
            val intent = Intent(context, TripTrackingService::class.java).apply {
                action = ACTION_PAUSE_TRIP
            }
            context.startService(intent)
        }

        fun resumeTrip(context: Context) {
            val intent = Intent(context, TripTrackingService::class.java).apply {
                action = ACTION_RESUME_TRIP
            }
            context.startService(intent)
        }

        fun snoozeTrip(context: Context) {
            val intent = Intent(context, TripTrackingService::class.java).apply {
                action = ACTION_SNOOZE
            }
            context.startService(intent)
        }

        fun silenceCurrentAlert(context: Context) {
            val intent = Intent(context, TripTrackingService::class.java).apply {
                action = ACTION_SILENCE_ALERT
            }
            context.startService(intent)
        }

        fun stopTrip(context: Context) {
            val intent = Intent(context, TripTrackingService::class.java).apply {
                action = ACTION_STOP_TRIP
            }
            context.startService(intent)
        }

        fun toggleOfflineSimulation(context: Context) {
            val intent = Intent(context, TripTrackingService::class.java).apply {
                action = ACTION_TOGGLE_OFFLINE_SIM
            }
            context.startService(intent)
        }

        fun setPeriodicAnnouncement(context: Context, enabled: Boolean, intervalMinutes: Int? = null) {
            val intent = Intent(context, TripTrackingService::class.java).apply {
                action = ACTION_SET_PERIODIC_ANNOUNCEMENT
                putExtra(EXTRA_PERIODIC_ENABLED, enabled)
                if (intervalMinutes != null) {
                    putExtra(EXTRA_PERIODIC_INTERVAL_MIN, intervalMinutes)
                }
            }
            context.startService(intent)
        }

        fun setAutoSmsEnabled(context: Context, enabled: Boolean) {
            val intent = Intent(context, TripTrackingService::class.java).apply {
                action = ACTION_SET_AUTO_SMS
                putExtra(EXTRA_AUTO_SMS_ENABLED, enabled)
            }
            context.startService(intent)
        }

        fun updateSmsContact(context: Context, name: String, phone: String, enableAutoSms: Boolean) {
            val intent = Intent(context, TripTrackingService::class.java).apply {
                action = ACTION_UPDATE_SMS_CONTACT
                putExtra(EXTRA_SMS_CONTACT_NAME, name)
                putExtra(EXTRA_SMS_CONTACT_PHONE, phone)
                putExtra(EXTRA_AUTO_SMS_ENABLED, enableAutoSms)
            }
            context.startService(intent)
        }

        fun sendSmsUpdateNow(context: Context) {
            val intent = Intent(context, TripTrackingService::class.java).apply {
                action = ACTION_SEND_SMS_NOW
            }
            context.startService(intent)
        }

        fun simulateTrafficDelay(context: Context) {
            val intent = Intent(context, TripTrackingService::class.java).apply {
                action = ACTION_SIMULATE_TRAFFIC_DELAY
            }
            context.startService(intent)
        }

        private fun extractConfigFromIntent(intent: Intent): TripConfig? {
            val name = intent.getStringExtra(EXTRA_PLACE_NAME) ?: return null
            val lat = intent.getDoubleExtra(EXTRA_PLACE_LAT, Double.NaN)
            val lng = intent.getDoubleExtra(EXTRA_PLACE_LNG, Double.NaN)
            if (lat.isNaN() || lng.isNaN()) return null

            val place = SavedPlace(
                id = intent.getLongExtra(EXTRA_PLACE_ID, 0L),
                name = name,
                address = intent.getStringExtra(EXTRA_PLACE_ADDRESS).orEmpty(),
                latitude = lat,
                longitude = lng
            )
            val preMin = intent.getIntExtra(EXTRA_PRE_MIN, -1).takeIf { it > 0 }
            val finalMin = intent.getIntExtra(EXTRA_FINAL_MIN, -1).takeIf { it > 0 }
            val extraAlerts = intent.getIntArrayExtra(EXTRA_EXTRA_ALERT_MINUTES)?.toList().orEmpty()
            val repeatCount = intent.getIntExtra(EXTRA_REPEAT_COUNT, 2).coerceIn(0, 10)
            val dangerEnabled = intent.getBooleanExtra(EXTRA_DANGER_ALARM_ENABLED, false)
            val dangerSound = runCatching {
                DangerAlarmSound.valueOf(intent.getStringExtra(EXTRA_DANGER_ALARM_SOUND).orEmpty())
            }.getOrDefault(DangerAlarmSound.DANGER_SIREN_KLAXON)
            val channel = runCatching {
                AlertAudioChannel.valueOf(intent.getStringExtra(EXTRA_AUDIO_CHANNEL).orEmpty())
            }.getOrDefault(AlertAudioChannel.ALARM)
            val sound = runCatching {
                AlertSoundOption.valueOf(intent.getStringExtra(EXTRA_ALERT_SOUND).orEmpty())
            }.getOrDefault(AlertSoundOption.CHIME_MUSICAL_INTRO)
            val vibration = runCatching {
                VibrationPatternType.valueOf(intent.getStringExtra(EXTRA_VIBRATION).orEmpty())
            }.getOrDefault(VibrationPatternType.DISTINCT_DOUBLE)

            return TripConfig(
                destination = place,
                leadTimeMinutes = intent.getIntExtra(EXTRA_LEAD_MIN, 5).coerceAtLeast(1),
                preAlertMinutes = preMin,
                finalAlertMinutes = finalMin,
                extraAlertMinutes = extraAlerts,
                alertRepeatCount = repeatCount,
                dangerAlarmEnabled = dangerEnabled,
                dangerAlarmSound = dangerSound,
                offlineRadiusMeters = intent.getIntExtra(EXTRA_OFFLINE_RADIUS, 1000).coerceAtLeast(150),
                audioChannel = channel,
                alertSound = sound,
                customSoundUri = intent.getStringExtra(EXTRA_CUSTOM_SOUND_URI),
                vibrationPattern = vibration,
                periodicAnnouncementEnabled = intent.getBooleanExtra(EXTRA_PERIODIC_ENABLED, false),
                periodicAnnouncementIntervalMinutes = intent.getIntExtra(EXTRA_PERIODIC_INTERVAL_MIN, 3).coerceIn(1, 30),
                autoSmsEnabled = intent.getBooleanExtra(EXTRA_AUTO_SMS_ENABLED, false),
                smsContactName = intent.getStringExtra(EXTRA_SMS_CONTACT_NAME).orEmpty(),
                smsContactPhone = intent.getStringExtra(EXTRA_SMS_CONTACT_PHONE).orEmpty(),
                smsIntervalMinutes = intent.getIntExtra(EXTRA_SMS_INTERVAL_MIN, 10).coerceIn(0, 60),
                smsDistanceStepMeters = intent.getIntExtra(EXTRA_SMS_DISTANCE_STEP_METERS, 0).coerceIn(0, 50_000),
                smsEtaChangeThresholdMinutes = intent.getIntExtra(EXTRA_SMS_ETA_CHANGE_MIN, 5).coerceIn(0, 60),
                smsOnStatusChange = intent.getBooleanExtra(EXTRA_SMS_ON_STATUS_CHANGE, true),
                smsSendOnTripStart = intent.getBooleanExtra(EXTRA_SMS_SEND_ON_START, true),
                smsSendOnQuarterDistance = intent.getBooleanExtra(EXTRA_SMS_SEND_ON_QUARTER, true),
                smsSendOnHalfDistance = intent.getBooleanExtra(EXTRA_SMS_SEND_ON_HALF, true),
                smsSendOnDelay = intent.getBooleanExtra(EXTRA_SMS_SEND_ON_DELAY, true),
                smsSendOnArrival = intent.getBooleanExtra(EXTRA_SMS_SEND_ON_ARRIVAL, true),
                tripStartSoundEnabled = intent.getBooleanExtra(EXTRA_TRIP_START_SOUND_ENABLED, true),
                stageVoiceAnnouncementsEnabled = intent.getBooleanExtra(EXTRA_STAGE_VOICE_ENABLED, true),
                effectsVolumePercent = intent.getFloatExtra(EXTRA_EFFECTS_VOLUME, 0.85f).coerceIn(0.10f, 1.0f),
                autoCloseOnArrival = intent.getBooleanExtra(EXTRA_AUTO_CLOSE_ON_ARRIVAL, true),
                trafficDelayAlertsEnabled = intent.getBooleanExtra(EXTRA_TRAFFIC_ALERTS_ENABLED, true),
                trafficDelayThresholdMinutes = intent.getIntExtra(EXTRA_TRAFFIC_THRESHOLD_MIN, 4).coerceIn(2, 20),
                isSimulatedDemo = intent.getBooleanExtra(EXTRA_SIMULATED_DEMO, false)
            )
        }
    }
}
