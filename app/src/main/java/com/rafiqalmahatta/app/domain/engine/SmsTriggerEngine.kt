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
    val traveledSinceLastMeters: Double = 0.0,
    val progressPercent: Int? = null
)

/**
 * Pure-Kotlin, restart-safe state machine governing automatic Modern Standard Arabic trip SMS updates:
 *
 * 1. **Active Trip Guard**: Never triggers outside an active (non-paused) trip.
 * 2. **Trip Started (`TRIP_STARTED`)**: Sent strictly ONCE per trip when enabled.
 * 3. **Quarter Distance (`QUARTER_DISTANCE`, 25%)**: Sent strictly ONCE when actual route distance
 *    is reliable and progress >= 25% (and < 50% if half hasn't been sent yet, or consumed cleanly).
 * 4. **Half Distance (`HALF_DISTANCE`, 50%)**: Sent strictly ONCE when actual route distance is
 *    reliable and progress >= 50%.
 * 5. **Delay Alert (`TRAFFIC_DELAY`)**: Sent ONLY on genuine material delay (>= threshold),
 *    strictly distinguishing `delayMinutes` from remaining ETA, and suppressing minor noise.
 * 6. **Verified Arrival (`ARRIVED`)**: Sent strictly ONCE only when actual arrival is verified
 *    with acceptable GPS accuracy (never on mere proximity or lost GPS signal).
 * 7. **Per-Recipient Event Idempotency**: Tracks confirmed recipient event keys in [TripSmsStateStore]
 *    so partial failures or restarts never resend to contacts who already received that event.
 */
class SmsTriggerEngine(
    private val tripKey: String = "active_trip",
    private val destinationName: String = "",
    private val distanceStepMeters: Int = 0,
    private val etaChangeThresholdMinutes: Int = 5,
    private val minDelayThresholdMinutes: Int = 5,
    private val sendOnStatusChange: Boolean = true,
    private val sendOnTripStart: Boolean = true,
    private val sendOnQuarterDistance: Boolean = true,
    private val sendOnHalfDistance: Boolean = true,
    private val sendOnDelay: Boolean = true,
    private val sendOnArrival: Boolean = true,
    private val minDistanceCooldownMs: Long = 60_000L,
    private val minDelayCooldownMs: Long = 5 * 60_000L,
    private val failedRetryCooldownMs: Long = 60_000L,
    private val stateStore: TripSmsStateStore? = null
) {
    private var hasSentStartSms: Boolean = false
    private var hasSentQuarterSms: Boolean = false
    private var hasSentHalfSms: Boolean = false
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
    private val sentRecipientEventKeys = mutableSetOf<String>()

    private var consecutiveArrivalFixes: Int = 0

    init {
        restoreFromStore()
    }

    private fun restoreFromStore() {
        val saved = stateStore?.load(tripKey) ?: return
        hasSentStartSms = saved.hasSentStartSms
        hasSentQuarterSms = saved.hasSentQuarterSms
        hasSentHalfSms = saved.hasSentHalfSms
        hasSentApproachingSms = saved.hasSentApproachingSms
        hasSentArrivedSms = saved.hasSentArrivedSms
        delaySmsCount = saved.delaySmsCount
        lastSentDelayMinutes = saved.lastSentDelayMinutes
        lastSentExpectedArrivalMillis = saved.lastSentExpectedArrivalMillis
        lastDelaySmsAtMillis = saved.lastDelaySmsAtMillis
        lastDistanceSmsAtMillis = saved.lastDistanceSmsAtMillis
        sentRecipientEventKeys.clear()
        sentRecipientEventKeys.addAll(saved.sentRecipientEventKeys)
        if (saved.lastSentLat != null && saved.lastSentLng != null) {
            lastSentLocation = GeoPoint(saved.lastSentLat, saved.lastSentLng)
        }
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
            hasSentQuarterSms = hasSentQuarterSms,
            hasSentHalfSms = hasSentHalfSms,
            hasSentApproachingSms = hasSentApproachingSms,
            hasSentArrivedSms = hasSentArrivedSms,
            delaySmsCount = delaySmsCount,
            lastSentDelayMinutes = lastSentDelayMinutes,
            lastSentExpectedArrivalMillis = lastSentExpectedArrivalMillis,
            lastDelaySmsAtMillis = lastDelaySmsAtMillis,
            lastDistanceSmsAtMillis = lastDistanceSmsAtMillis,
            lastSentLat = lastSentLocation?.latitude,
            lastSentLng = lastSentLocation?.longitude,
            sentRecipientEventKeys = sentRecipientEventKeys.toSet(),
            updatedAtMillis = nowMillis
        )

    fun hasConfirmedArrival(): Boolean = hasSentArrivedSms

    fun hasSentToRecipient(eventKey: String): Boolean = eventKey in sentRecipientEventKeys

    fun recordRecipientConfirmed(eventKey: String, nowMillis: Long) {
        sentRecipientEventKeys += eventKey
        stateStore?.save(exportState(nowMillis))
    }

    /**
     * Checks whether the current GPS fix represents a verified, accurate arrival at the destination.
     * Rejects inaccurate / lost GPS fixes (accuracy > 85m) and mere high-speed passes.
     */
    fun isVerifiedArrival(
        straightDistanceMeters: Double,
        newAlerts: List<FiredAlertEvent>,
        speedMps: Float?,
        accuracyMeters: Float?
    ): Boolean {
        val accuracyTooPoor = accuracyMeters != null && accuracyMeters > MAX_ARRIVAL_ACCURACY_METERS
        if (accuracyTooPoor) {
            consecutiveArrivalFixes = 0
            return false
        }
        val withinStrictArrivalZone = straightDistanceMeters <= VERIFIED_ARRIVAL_SUSTAINED_METERS &&
            (speedMps == null || speedMps <= MAX_ARRIVAL_SPEED_MPS)
        if (withinStrictArrivalZone) {
            consecutiveArrivalFixes++
        } else {
            consecutiveArrivalFixes = 0
        }

        val arrivalStageConfirmed = newAlerts.any { it.stage == AlertStage.ARRIVAL } &&
            straightDistanceMeters <= 125.0
        return arrivalStageConfirmed ||
            straightDistanceMeters <= VERIFIED_ARRIVAL_IMMEDIATE_METERS ||
            consecutiveArrivalFixes >= REQUIRED_ARRIVAL_FIXES
    }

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
        accuracyMeters: Float? = null,
        progressPercent: Int? = null,
        isDistanceReliable: Boolean = false,
        isTripActive: Boolean = true,
        hasResolvedRealLocation: Boolean = true
    ): SmsTriggerDecision? {
        if (!isTripActive || !currentLocation.isValid()) {
            return null
        }

        if (lastFailedAttemptAtMillis > 0L && (nowMillis - lastFailedAttemptAtMillis) < failedRetryCooldownMs) {
            return null
        }

        if (hasSentArrivedSms) {
            return null
        }

        val confirmedAtDestination = isVerifiedArrival(
            straightDistanceMeters = straightDistanceMeters,
            newAlerts = newAlerts,
            speedMps = speedMps,
            accuracyMeters = accuracyMeters
        )

        // 1. Verified Arrival Confirmation (highest priority — sent strictly once)
        if (confirmedAtDestination) {
            return if (sendOnArrival) {
                SmsTriggerDecision(reason = SmsUpdateReason.ARRIVED, progressPercent = 100)
            } else {
                null
            }
        }

        // 2. Trip Started (strictly once on first real location fix)
        if (!hasSentStartSms) {
            if (!hasResolvedRealLocation) return null
            if (!sendOnTripStart) {
                hasSentStartSms = true
                stateStore?.save(exportState(nowMillis))
            } else {
                return SmsTriggerDecision(reason = SmsUpdateReason.TRIP_STARTED, progressPercent = progressPercent)
            }
        }

        // 3. Reliable Route-Distance Milestones (50% Half-way, 25% Quarter-way — strictly once each!)
        if (isDistanceReliable && progressPercent != null) {
            if (progressPercent >= 50 && !hasSentHalfSms) {
                // Consume 25% if somehow jumped straight past 50% so 25% never fires retroactively
                if (!hasSentQuarterSms) {
                    hasSentQuarterSms = true
                }
                if (sendOnHalfDistance) {
                    return SmsTriggerDecision(
                        reason = SmsUpdateReason.HALF_DISTANCE,
                        progressPercent = progressPercent
                    )
                } else {
                    hasSentHalfSms = true
                    stateStore?.save(exportState(nowMillis))
                }
            } else if (progressPercent >= 25 && !hasSentQuarterSms) {
                if (sendOnQuarterDistance) {
                    return SmsTriggerDecision(
                        reason = SmsUpdateReason.QUARTER_DISTANCE,
                        progressPercent = progressPercent
                    )
                } else {
                    hasSentQuarterSms = true
                    stateStore?.save(exportState(nowMillis))
                }
            }
        }

        val currentExpectedArrivalMillis = estimatedMinutesRemaining?.let {
            nowMillis + it * 60_000L
        }
        val effectiveThreshold = maxOf(
            etaChangeThresholdMinutes.takeIf { it > 0 } ?: minDelayThresholdMinutes,
            minDelayThresholdMinutes
        ).coerceAtLeast(3)

        // 4. Real Delay Detection & Material Arrival-Time Shift (with strict deduplication)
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

        if (sendOnStatusChange && sendOnDelay && delayCooldownPassed) {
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
                        etaShiftMinutes = shiftFromLastSentMin,
                        progressPercent = progressPercent
                    )
                }
            } else {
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
                        etaShiftMinutes = shiftFromLastSentMin,
                        progressPercent = progressPercent
                    )
                }
            }
        }

        // 5. Optional Distance-Based Progress Update (when explicitly enabled > 0)
        val prevLoc = lastSentLocation
        if (distanceStepMeters > 0 && prevLoc != null) {
            val traveled = GeoMath.distanceMeters(prevLoc, currentLocation)
            val distCooldownPassed = lastDistanceSmsAtMillis == 0L ||
                (nowMillis - lastDistanceSmsAtMillis) >= minDistanceCooldownMs
            if (traveled >= distanceStepMeters && distCooldownPassed) {
                return SmsTriggerDecision(
                    reason = SmsUpdateReason.DISTANCE_PROGRESS,
                    traveledSinceLastMeters = traveled,
                    progressPercent = progressPercent
                )
            }
        }

        return null
    }

    /**
     * Call ONLY after delivery confirmation succeeds (or all failed recipients are safely queued).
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
            SmsUpdateReason.QUARTER_DISTANCE -> {
                hasSentQuarterSms = true
                lastDistanceSmsAtMillis = nowMillis
            }
            SmsUpdateReason.HALF_DISTANCE -> {
                hasSentQuarterSms = true
                hasSentHalfSms = true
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
        const val MAX_ARRIVAL_ACCURACY_METERS = 85f
        const val REQUIRED_ARRIVAL_FIXES = 2
    }
}
