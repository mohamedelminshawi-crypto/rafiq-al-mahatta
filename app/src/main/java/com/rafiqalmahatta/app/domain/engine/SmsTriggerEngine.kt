package com.rafiqalmahatta.app.domain.engine

import com.rafiqalmahatta.app.domain.geo.GeoMath
import com.rafiqalmahatta.app.domain.model.AlertStage
import com.rafiqalmahatta.app.domain.model.FiredAlertEvent
import com.rafiqalmahatta.app.domain.model.GeoPoint
import com.rafiqalmahatta.app.sms.PersistedTripSmsState
import com.rafiqalmahatta.app.sms.SmsUpdateReason
import com.rafiqalmahatta.app.sms.TripSmsStateStore
import kotlin.math.abs
import kotlin.math.roundToInt

data class SmsTriggerDecision(
    val reason: SmsUpdateReason,
    val delayMinutes: Int = 0,
    val previousArrivalClockMillis: Long? = null,
    val etaShiftMinutes: Int = 0,
    val traveledSinceLastMeters: Double = 0.0
)

/**
 * Pure-Kotlin, restart-safe state machine governing automatic personal trip SMS updates:
 *
 * 1. **Active Trip Guard**: Never triggers outside an active trip (`isTripActive == true`).
 * 2. **Trip Started (`TRIP_STARTED`)**: Sent strictly ONCE per trip after acquiring a real
 *    valid GPS fix and resolved location. Persisted so restarting the app never resends it.
 * 3. **Delay Alert (`TRAFFIC_DELAY`)**: Sent ONLY when a genuine, material delay occurs
 *    (traffic delay >= threshold OR expected arrival clock slips later by >= threshold).
 *    Strictly distinguishes `delayMinutes` from `estimatedMinutesRemaining`.
 *    After sending a delay message, suppresses minor fluctuations and only sends a fresh update
 *    if cooldown has elapsed AND the arrival time shifts materially again.
 * 4. **Verified Arrival (`ARRIVED`)**: Sent strictly ONCE only after real arrival at the
 *    destination station is confirmed (never on mere approaching / pre-alert / primary-alert).
 * 5. **Optional Distance Progress (`DISTANCE_PROGRESS`)**: Supported when explicitly enabled
 *    (`distanceStepMeters > 0`), defaulting to off (0) so trips stay clean and spam-free.
 * 6. **Honest Failure Handling**: State is marked sent and persisted ONLY when [markSent] is
 *    called after confirmed transmission. Failed sends call [markFailed] for backoff without
 *    falsely marking the event as sent.
 */
class SmsTriggerEngine(
    private val tripKey: String = "active_trip",
    private val destinationName: String = "",
    private val distanceStepMeters: Int = 0,
    private val etaChangeThresholdMinutes: Int = 5,
    private val minDelayThresholdMinutes: Int = 5,
    private val sendOnStatusChange: Boolean = true,
    private val minDistanceCooldownMs: Long = 60_000L,
    private val minDelayCooldownMs: Long = 5 * 60_000L,
    private val failedRetryCooldownMs: Long = 60_000L,
    private val stateStore: TripSmsStateStore? = null
) {
    private var hasSentStartSms: Boolean = false
    private var hasSentApproachingSms: Boolean = false
    private var hasSentArrivedSms: Boolean = false

    private var delaySmsCount: Int = 0
    private var lastSentDelayMinutes: Int = 0
    private var initialExpectedArrivalMillis: Long? = null

    private var lastSentLocation: GeoPoint? = null
    private var lastSentExpectedArrivalMillis: Long? = null
    private var lastDistanceSmsAtMillis: Long = 0L
    private var lastDelaySmsAtMillis: Long = 0L
    private var lastFailedAttemptAtMillis: Long = 0L

    private var consecutiveArrivalFixes: Int = 0

    init {
        restoreFromStore()
    }

    private fun restoreFromStore() {
        val saved = stateStore?.load(tripKey) ?: return
        hasSentStartSms = saved.hasSentStartSms
        hasSentApproachingSms = saved.hasSentApproachingSms
        hasSentArrivedSms = saved.hasSentArrivedSms
        delaySmsCount = saved.delaySmsCount
        lastSentDelayMinutes = saved.lastSentDelayMinutes
        lastSentExpectedArrivalMillis = saved.lastSentExpectedArrivalMillis
        lastDelaySmsAtMillis = saved.lastDelaySmsAtMillis
        lastDistanceSmsAtMillis = saved.lastDistanceSmsAtMillis
        if (saved.lastSentLat != null && saved.lastSentLng != null) {
            lastSentLocation = GeoPoint(saved.lastSentLat, saved.lastSentLng)
        }
        // Reconstruct baseline expected arrival before previously reported delay
        if (saved.lastSentExpectedArrivalMillis != null) {
            initialExpectedArrivalMillis = saved.lastSentExpectedArrivalMillis -
                saved.lastSentDelayMinutes.coerceAtLeast(0) * 60_000L
        }
    }

    fun exportState(nowMillis: Long = System.currentTimeMillis()): PersistedTripSmsState =
        PersistedTripSmsState(
            tripKey = tripKey,
            destinationName = destinationName,
            hasSentStartSms = hasSentStartSms,
            hasSentApproachingSms = hasSentApproachingSms,
            hasSentArrivedSms = hasSentArrivedSms,
            delaySmsCount = delaySmsCount,
            lastSentDelayMinutes = lastSentDelayMinutes,
            lastSentExpectedArrivalMillis = lastSentExpectedArrivalMillis,
            lastDelaySmsAtMillis = lastDelaySmsAtMillis,
            lastDistanceSmsAtMillis = lastDistanceSmsAtMillis,
            lastSentLat = lastSentLocation?.latitude,
            lastSentLng = lastSentLocation?.longitude,
            updatedAtMillis = nowMillis
        )

    fun evaluate(
        currentLocation: GeoPoint,
        remainingDistanceMeters: Double,
        estimatedMinutesRemaining: Int?,
        newAlerts: List<FiredAlertEvent>,
        trafficDelayTriggered: Boolean,
        nowMillis: Long,
        detectedDelayMinutes: Int = 0,
        straightDistanceMeters: Double = remainingDistanceMeters,
        speedMps: Float? = null,
        isTripActive: Boolean = true,
        hasResolvedRealLocation: Boolean = true
    ): SmsTriggerDecision? {
        // Rule 8: Never send any automatic message outside an active trip
        if (!isTripActive || !currentLocation.isValid()) {
            return null
        }

        // Backoff after a recent transmission failure so we don't spam retries every GPS tick
        if (lastFailedAttemptAtMillis > 0L && (nowMillis - lastFailedAttemptAtMillis) < failedRetryCooldownMs) {
            return null
        }

        // Once arrival confirmation has been sent, no further trip messages are ever emitted
        if (hasSentArrivedSms) {
            return null
        }

        // Track consecutive verified-arrival fixes (never trigger arrival on mere proximity)
        val withinStrictArrivalZone = straightDistanceMeters <= VERIFIED_ARRIVAL_SUSTAINED_METERS &&
            (speedMps == null || speedMps <= MAX_ARRIVAL_SPEED_MPS)
        if (withinStrictArrivalZone) {
            consecutiveArrivalFixes++
        } else {
            consecutiveArrivalFixes = 0
        }

        val arrivalStageConfirmed = newAlerts.any { it.stage == AlertStage.ARRIVAL }
        val confirmedAtDestination = arrivalStageConfirmed ||
            straightDistanceMeters <= VERIFIED_ARRIVAL_IMMEDIATE_METERS ||
            consecutiveArrivalFixes >= REQUIRED_ARRIVAL_FIXES

        // 1. Verified Arrival Confirmation (highest priority — sent strictly once upon real arrival)
        if (confirmedAtDestination) {
            return SmsTriggerDecision(reason = SmsUpdateReason.ARRIVED)
        }

        // 2. Trip Started (strictly once on first real location fix)
        if (!hasSentStartSms) {
            if (!hasResolvedRealLocation) return null
            return SmsTriggerDecision(reason = SmsUpdateReason.TRIP_STARTED)
        }

        val currentExpectedArrivalMillis = estimatedMinutesRemaining?.let {
            nowMillis + it * 60_000L
        }
        val effectiveThreshold = maxOf(
            etaChangeThresholdMinutes.takeIf { it > 0 } ?: minDelayThresholdMinutes,
            minDelayThresholdMinutes
        ).coerceAtLeast(3)

        // 3. Real Delay Detection & Material Arrival-Time Shift (with strict deduplication)
        val prevSentArrival = lastSentExpectedArrivalMillis
        val shiftFromLastSentMin = if (prevSentArrival != null && currentExpectedArrivalMillis != null) {
            ((currentExpectedArrivalMillis - prevSentArrival) / 60_000.0).roundToInt()
        } else {
            0
        }
        val cumulativeSlipMin = if (initialExpectedArrivalMillis != null && currentExpectedArrivalMillis != null) {
            ((currentExpectedArrivalMillis - initialExpectedArrivalMillis!!) / 60_000.0).roundToInt().coerceAtLeast(0)
        } else {
            0
        }

        val delayCooldownPassed = lastDelaySmsAtMillis == 0L ||
            (nowMillis - lastDelaySmsAtMillis) >= minDelayCooldownMs

        if (sendOnStatusChange && delayCooldownPassed) {
            val isFirstDelay = delaySmsCount == 0
            if (isFirstDelay) {
                val hasGenuineTrafficDelay = trafficDelayTriggered && detectedDelayMinutes >= effectiveThreshold
                val hasMaterialEtaSlip = etaChangeThresholdMinutes > 0 && shiftFromLastSentMin >= effectiveThreshold
                if (hasGenuineTrafficDelay || hasMaterialEtaSlip) {
                    val trueDelayMinutes = maxOf(
                        detectedDelayMinutes,
                        cumulativeSlipMin,
                        shiftFromLastSentMin
                    ).coerceAtLeast(effectiveThreshold)
                    return SmsTriggerDecision(
                        reason = SmsUpdateReason.TRAFFIC_DELAY,
                        delayMinutes = trueDelayMinutes,
                        previousArrivalClockMillis = prevSentArrival,
                        etaShiftMinutes = shiftFromLastSentMin
                    )
                }
            } else {
                // Already notified about a delay -> ONLY resend if arrival shifted materially AGAIN
                val arrivalShiftedMateriallyAgain = etaChangeThresholdMinutes > 0 &&
                    prevSentArrival != null &&
                    currentExpectedArrivalMillis != null &&
                    abs(shiftFromLastSentMin) >= effectiveThreshold
                val delayGrewMaterially = trafficDelayTriggered &&
                    detectedDelayMinutes >= (lastSentDelayMinutes + effectiveThreshold)

                if (arrivalShiftedMateriallyAgain || delayGrewMaterially) {
                    val updatedDelayMinutes = maxOf(
                        detectedDelayMinutes,
                        cumulativeSlipMin,
                        (lastSentDelayMinutes + shiftFromLastSentMin).coerceAtLeast(1)
                    ).coerceAtLeast(1)
                    return SmsTriggerDecision(
                        reason = SmsUpdateReason.TRAFFIC_DELAY,
                        delayMinutes = updatedDelayMinutes,
                        previousArrivalClockMillis = prevSentArrival,
                        etaShiftMinutes = shiftFromLastSentMin
                    )
                }
            }
        }

        // 4. Optional Distance-Based Progress Update (only if user explicitly enabled distanceStepMeters > 0)
        val prevLoc = lastSentLocation
        if (distanceStepMeters > 0 && prevLoc != null) {
            val traveled = GeoMath.distanceMeters(prevLoc, currentLocation)
            val distCooldownPassed = lastDistanceSmsAtMillis == 0L ||
                (nowMillis - lastDistanceSmsAtMillis) >= minDistanceCooldownMs
            if (traveled >= distanceStepMeters && distCooldownPassed) {
                return SmsTriggerDecision(
                    reason = SmsUpdateReason.DISTANCE_PROGRESS,
                    traveledSinceLastMeters = traveled
                )
            }
        }

        return null
    }

    /**
     * Call ONLY after [com.rafiqalmahatta.app.sms.SmsSendResult.Sent] confirms transmission.
     * Persists immediately to [stateStore] so app/service restarts never resend duplicates.
     */
    fun markSent(
        reason: SmsUpdateReason,
        location: GeoPoint?,
        estimatedMinutesRemaining: Int?,
        nowMillis: Long,
        delayMinutesSent: Int = 0
    ) {
        lastFailedAttemptAtMillis = 0L
        if (location != null && location.isValid()) {
            lastSentLocation = location
        }
        val expectedArrival = estimatedMinutesRemaining?.let { nowMillis + it * 60_000L }
        if (expectedArrival != null) {
            if (initialExpectedArrivalMillis == null) {
                initialExpectedArrivalMillis = expectedArrival
            }
            lastSentExpectedArrivalMillis = expectedArrival
        }
        when (reason) {
            SmsUpdateReason.TRIP_STARTED -> {
                hasSentStartSms = true
                lastDistanceSmsAtMillis = nowMillis
            }
            SmsUpdateReason.APPROACHING_DESTINATION -> {
                hasSentApproachingSms = true
            }
            SmsUpdateReason.ARRIVED -> {
                hasSentArrivedSms = true
            }
            SmsUpdateReason.TRAFFIC_DELAY,
            SmsUpdateReason.ETA_CLOCK_CHANGED -> {
                delaySmsCount++
                lastDelaySmsAtMillis = nowMillis
                if (delayMinutesSent > 0) {
                    lastSentDelayMinutes = delayMinutesSent
                }
            }
            SmsUpdateReason.DISTANCE_PROGRESS -> {
                lastDistanceSmsAtMillis = nowMillis
            }
            SmsUpdateReason.MANUAL_NOW -> {
                lastDistanceSmsAtMillis = nowMillis
            }
            SmsUpdateReason.TEST_MESSAGE -> Unit
        }
        stateStore?.save(exportState(nowMillis))
    }

    /**
     * Call when SMS delivery fails or cannot be confirmed (e.g. offline/no-service/modem error).
     * Never marks the event as sent, while throttling immediate retry spam.
     */
    fun markFailed(nowMillis: Long) {
        lastFailedAttemptAtMillis = nowMillis
    }

    fun clearPersistedState() {
        stateStore?.clear(tripKey)
    }

    companion object {
        const val VERIFIED_ARRIVAL_IMMEDIATE_METERS = 65.0
        const val VERIFIED_ARRIVAL_SUSTAINED_METERS = 100.0
        const val MAX_ARRIVAL_SPEED_MPS = 5.5f
        const val REQUIRED_ARRIVAL_FIXES = 2
    }
}
