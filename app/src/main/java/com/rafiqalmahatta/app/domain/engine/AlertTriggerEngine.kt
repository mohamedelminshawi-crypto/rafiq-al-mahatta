package com.rafiqalmahatta.app.domain.engine

import com.rafiqalmahatta.app.domain.geo.GeoMath
import com.rafiqalmahatta.app.domain.model.AlertStage
import com.rafiqalmahatta.app.domain.model.AlertTriggerReason
import com.rafiqalmahatta.app.domain.model.FiredAlertEvent
import com.rafiqalmahatta.app.domain.model.GeoPoint
import com.rafiqalmahatta.app.domain.model.TrackingMode
import com.rafiqalmahatta.app.domain.model.TripConfig
import com.rafiqalmahatta.app.domain.routing.RouteEtaResult
import kotlin.math.ceil

/**
 * Result of evaluating a single location update inside [AlertTriggerEngine].
 */
data class EvaluationResult(
    val trackingMode: TrackingMode,
    val remainingDistanceMeters: Double,
    val estimatedMinutesRemaining: Int?,
    val recommendedPollingIntervalMs: Long,
    val newAlerts: List<FiredAlertEvent>,
    val modeSwitched: Boolean,
    val isSnoozed: Boolean,
    val shouldSpeakPeriodicLocation: Boolean = false
)

/**
 * Core deterministic proximity alert engine.
 *
 * Supports:
 * - Standard thresholds (`PRE_ALERT`, `PRIMARY_ALERT`, `FINAL_ALERT`, `ARRIVAL`)
 * - Arbitrary user-added extra wake-up alert thresholds (`config.extraAlertMinutes`, e.g., 15, 8, 3, 1 min)
 * - Automatic offline fallback (`TrackingMode.OFFLINE_DISTANCE`) using Haversine distance
 * - Deduplication per threshold stage AND per extra-minute milestone
 * - Snooze windows (`+2 min`) + Geofencing backup + Periodic location speech + Adaptive polling.
 */
class AlertTriggerEngine(
    private val config: TripConfig,
    private val arrivalDistanceMeters: Double = DEFAULT_ARRIVAL_METERS,
    private val periodicDemoIntervalOverrideMs: Long? = null
) {
    private val firedStages = mutableSetOf<AlertStage>()
    private val firedExtraThresholds = mutableSetOf<Int>()
    private var currentMode: TrackingMode = TrackingMode.ONLINE_ETA
    private var snoozedUntilMillis: Long? = null
    private var snoozeReminderPending: Boolean = false
    private var lastDistanceMeters: Double = Double.MAX_VALUE
    private var lastEtaMinutes: Int? = null
    private var lastAlertFiredMillis: Long = 0L

    // Extra wake-up milestones distinct from the main pre/primary/final minutes
    private val extraMilestones: List<Int> = config.extraAlertMinutes
        .filter { it > 0 }
        .filterNot { it == config.leadTimeMinutes || it == config.preAlertMinutes || it == config.finalAlertMinutes }
        .distinct()
        .sortedDescending()

    @Volatile
    private var periodicEnabled: Boolean = config.periodicAnnouncementEnabled

    @Volatile
    private var periodicIntervalMinutes: Int = config.periodicAnnouncementIntervalMinutes.coerceIn(1, 30)

    private var lastPeriodicAnnouncementMillis: Long? = null

    val hasFiredStages: Set<AlertStage>
        get() = firedStages.toSet()

    val activeSnoozedUntilMillis: Long?
        get() = snoozedUntilMillis

    val isPeriodicAnnouncementEnabled: Boolean
        get() = periodicEnabled

    val currentPeriodicIntervalMinutes: Int
        get() = periodicIntervalMinutes

    val lastPeriodicSpokenAtMillis: Long?
        get() = lastPeriodicAnnouncementMillis

    fun updatePeriodicAnnouncement(enabled: Boolean, intervalMinutes: Int? = null) {
        periodicEnabled = enabled
        if (intervalMinutes != null) {
            periodicIntervalMinutes = intervalMinutes.coerceIn(1, 30)
        }
    }

    fun snooze(nowMillis: Long, durationMillis: Long = DEFAULT_SNOOZE_DURATION_MS): Long {
        val until = nowMillis + durationMillis
        snoozedUntilMillis = until
        snoozeReminderPending = true
        return until
    }

    fun evaluate(
        currentLocation: GeoPoint,
        etaResult: RouteEtaResult,
        nowMillis: Long
    ): EvaluationResult {
        val straightDistanceMeters = GeoMath.distanceMeters(currentLocation, config.destination.location)

        val (newMode, effectiveDistanceMeters, etaMinutes) = when (etaResult) {
            is RouteEtaResult.OnlineEta -> {
                val mins = ceil(etaResult.etaSeconds / 60.0).toInt().coerceAtLeast(0)
                Triple(TrackingMode.ONLINE_ETA, etaResult.distanceMeters, mins)
            }
            is RouteEtaResult.Unavailable -> {
                Triple(TrackingMode.OFFLINE_DISTANCE, straightDistanceMeters, null)
            }
        }

        val modeSwitched = newMode != currentMode
        currentMode = newMode
        lastDistanceMeters = effectiveDistanceMeters
        lastEtaMinutes = etaMinutes

        val alerts = mutableListOf<FiredAlertEvent>()
        val isSnoozed = snoozedUntilMillis != null && nowMillis < snoozedUntilMillis!!

        if (!isSnoozed) {
            if (snoozedUntilMillis != null && nowMillis >= snoozedUntilMillis!!) {
                snoozedUntilMillis = null
                if (snoozeReminderPending && AlertStage.ARRIVAL !in firedStages) {
                    snoozeReminderPending = false
                    alerts += FiredAlertEvent(
                        stage = AlertStage.SNOOZE_REMINDER,
                        reason = AlertTriggerReason.SNOOZE_EXPIRED,
                        destinationName = config.destination.name,
                        estimatedMinutesRemaining = etaMinutes,
                        remainingDistanceMeters = effectiveDistanceMeters,
                        triggeredAtMillis = nowMillis
                    )
                }
            }

            // 1. Evaluate core stages (Arrival > Final > Primary > Pre-Alert)
            val triggeredStage = determineHighestTriggeredStage(
                mode = newMode,
                distanceMeters = effectiveDistanceMeters,
                straightDistanceMeters = straightDistanceMeters,
                etaMinutes = etaMinutes
            )

            if (triggeredStage != null && triggeredStage !in firedStages) {
                markStageAndPrecedingAsFired(triggeredStage)
                // Also mark any extra milestones higher than the current ETA as consumed so they don't fire late
                if (etaMinutes != null) {
                    extraMilestones.filter { it >= etaMinutes }.forEach { firedExtraThresholds += it }
                }
                val reason = if (newMode == TrackingMode.ONLINE_ETA && etaMinutes != null) {
                    AlertTriggerReason.ETA_THRESHOLD
                } else {
                    AlertTriggerReason.OFFLINE_DISTANCE_FALLBACK
                }
                alerts += FiredAlertEvent(
                    stage = triggeredStage,
                    reason = reason,
                    destinationName = config.destination.name,
                    estimatedMinutesRemaining = etaMinutes,
                    remainingDistanceMeters = effectiveDistanceMeters,
                    triggeredAtMillis = nowMillis
                )
            } else if (newMode == TrackingMode.ONLINE_ETA && etaMinutes != null && AlertStage.ARRIVAL !in firedStages) {
                // 2. Check user-added extra wake-up milestones (e.g., 15, 8, 3, 1 min)
                val crossedExtras = extraMilestones.filter { threshold ->
                    etaMinutes <= threshold && threshold !in firedExtraThresholds
                }
                if (crossedExtras.isNotEmpty()) {
                    // Consume all crossed extras and emit the most urgent (smallest minute) milestone
                    crossedExtras.forEach { firedExtraThresholds += it }
                    val lowestCrossed = crossedExtras.min()
                    alerts += FiredAlertEvent(
                        stage = AlertStage.EXTRA_ALERT,
                        reason = AlertTriggerReason.ETA_THRESHOLD,
                        destinationName = config.destination.name,
                        estimatedMinutesRemaining = etaMinutes,
                        remainingDistanceMeters = effectiveDistanceMeters,
                        triggeredAtMillis = nowMillis,
                        thresholdMinutes = lowestCrossed
                    )
                }
            }
        }

        if (alerts.isNotEmpty()) {
            lastAlertFiredMillis = nowMillis
        }

        val shouldSpeakPeriodic = evaluatePeriodicDue(
            nowMillis = nowMillis,
            isSnoozed = isSnoozed,
            hasNewThresholdAlert = alerts.isNotEmpty()
        )
        if (shouldSpeakPeriodic) {
            lastPeriodicAnnouncementMillis = nowMillis
        }

        val pollingIntervalMs = computeAdaptivePollingIntervalMs(
            distanceMeters = effectiveDistanceMeters,
            etaMinutes = etaMinutes
        )

        return EvaluationResult(
            trackingMode = newMode,
            remainingDistanceMeters = effectiveDistanceMeters,
            estimatedMinutesRemaining = etaMinutes,
            recommendedPollingIntervalMs = pollingIntervalMs,
            newAlerts = alerts,
            modeSwitched = modeSwitched,
            isSnoozed = isSnoozed,
            shouldSpeakPeriodicLocation = shouldSpeakPeriodic
        )
    }

    private fun evaluatePeriodicDue(
        nowMillis: Long,
        isSnoozed: Boolean,
        hasNewThresholdAlert: Boolean
    ): Boolean {
        if (!periodicEnabled || isSnoozed || hasNewThresholdAlert) return false
        if (AlertStage.ARRIVAL in firedStages) return false
        if (lastAlertFiredMillis > 0L && (nowMillis - lastAlertFiredMillis) < MIN_GAP_AFTER_ALERT_MS) {
            return false
        }

        val intervalMs = periodicDemoIntervalOverrideMs
            ?: (periodicIntervalMinutes * 60_000L)
        val lastSpoken = lastPeriodicAnnouncementMillis
        return lastSpoken == null || (nowMillis - lastSpoken) >= intervalMs
    }

    fun onGeofenceEntered(nowMillis: Long): FiredAlertEvent? {
        if (snoozedUntilMillis != null && nowMillis < snoozedUntilMillis!!) {
            return null
        }
        if (AlertStage.PRIMARY_ALERT in firedStages || AlertStage.FINAL_ALERT in firedStages || AlertStage.ARRIVAL in firedStages) {
            return null
        }
        markStageAndPrecedingAsFired(AlertStage.PRIMARY_ALERT)
        lastAlertFiredMillis = nowMillis
        val distance = if (lastDistanceMeters < Double.MAX_VALUE) {
            lastDistanceMeters
        } else {
            config.offlineRadiusMeters.toDouble()
        }
        return FiredAlertEvent(
            stage = AlertStage.PRIMARY_ALERT,
            reason = AlertTriggerReason.GEOFENCE_ENTRY,
            destinationName = config.destination.name,
            estimatedMinutesRemaining = lastEtaMinutes,
            remainingDistanceMeters = distance,
            triggeredAtMillis = nowMillis
        )
    }

    private fun determineHighestTriggeredStage(
        mode: TrackingMode,
        distanceMeters: Double,
        straightDistanceMeters: Double,
        etaMinutes: Int?
    ): AlertStage? {
        if (straightDistanceMeters <= arrivalDistanceMeters || distanceMeters <= arrivalDistanceMeters) {
            return AlertStage.ARRIVAL
        }

        return if (mode == TrackingMode.ONLINE_ETA && etaMinutes != null) {
            val finalMin = config.finalAlertMinutes
            val primaryMin = config.leadTimeMinutes
            val preMin = config.preAlertMinutes

            when {
                etaMinutes == 0 -> AlertStage.ARRIVAL
                finalMin != null && finalMin > 0 && etaMinutes <= finalMin -> AlertStage.FINAL_ALERT
                etaMinutes <= primaryMin -> AlertStage.PRIMARY_ALERT
                preMin != null && preMin > primaryMin && etaMinutes <= preMin -> AlertStage.PRE_ALERT
                else -> null
            }
        } else {
            val primaryRadius = config.offlineRadiusMeters.toDouble().coerceAtLeast(200.0)
            val finalRadius = (primaryRadius * 0.35).coerceAtLeast(arrivalDistanceMeters + 50.0)
            val preRadius = primaryRadius * 1.8

            when {
                config.finalAlertMinutes != null && distanceMeters <= finalRadius -> AlertStage.FINAL_ALERT
                distanceMeters <= primaryRadius -> AlertStage.PRIMARY_ALERT
                config.preAlertMinutes != null && distanceMeters <= preRadius -> AlertStage.PRE_ALERT
                else -> null
            }
        }
    }

    private fun markStageAndPrecedingAsFired(stage: AlertStage) {
        when (stage) {
            AlertStage.PRE_ALERT -> {
                firedStages += AlertStage.PRE_ALERT
            }
            AlertStage.PRIMARY_ALERT -> {
                firedStages += AlertStage.PRE_ALERT
                firedStages += AlertStage.PRIMARY_ALERT
            }
            AlertStage.FINAL_ALERT -> {
                firedStages += AlertStage.PRE_ALERT
                firedStages += AlertStage.PRIMARY_ALERT
                firedStages += AlertStage.FINAL_ALERT
            }
            AlertStage.ARRIVAL -> {
                firedStages += AlertStage.PRE_ALERT
                firedStages += AlertStage.PRIMARY_ALERT
                firedStages += AlertStage.FINAL_ALERT
                firedStages += AlertStage.ARRIVAL
            }
            AlertStage.EXTRA_ALERT, AlertStage.SNOOZE_REMINDER -> Unit
        }
    }

    companion object {
        const val DEFAULT_ARRIVAL_METERS = 120.0
        const val DEFAULT_SNOOZE_DURATION_MS = 2 * 60 * 1000L
        const val MIN_GAP_AFTER_ALERT_MS = 20_000L

        fun computeAdaptivePollingIntervalMs(
            distanceMeters: Double,
            etaMinutes: Int?
        ): Long {
            val byEta = when {
                etaMinutes == null -> Long.MAX_VALUE
                etaMinutes <= 4 -> 3_000L
                etaMinutes <= 10 -> 7_000L
                etaMinutes <= 20 -> 15_000L
                else -> 30_000L
            }
            val byDistance = when {
                distanceMeters <= 1_000.0 -> 3_000L
                distanceMeters <= 3_000.0 -> 7_000L
                distanceMeters <= 10_000.0 -> 15_000L
                else -> 30_000L
            }
            return minOf(byEta, byDistance)
        }
    }
}
