package com.rafiqalmahatta.app.domain.engine

import com.rafiqalmahatta.app.domain.geo.GeoMath
import com.rafiqalmahatta.app.domain.model.AlertStage
import com.rafiqalmahatta.app.domain.model.FiredAlertEvent
import com.rafiqalmahatta.app.domain.model.GeoPoint
import com.rafiqalmahatta.app.sms.SmsUpdateReason
import kotlin.math.abs
import kotlin.math.roundToInt

data class SmsTriggerDecision(
    val reason: SmsUpdateReason,
    val previousArrivalClockMillis: Long? = null,
    val etaShiftMinutes: Int = 0,
    val traveledSinceLastMeters: Double = 0.0
)

/**
 * Pure-Kotlin state machine governing automatic SMS trip updates based on:
 * 1. Arrival confirmation (`ARRIVED`) — guaranteed once upon reaching the destination.
 * 2. Trip Start (`TRIP_STARTED`) — sent on first valid GPS fix with initial arrival clock time.
 * 3. Instant Arrival Clock Shift (`ETA_CLOCK_CHANGED`) — e.g. if previously told "3:00 PM"
 *    and updated ETA shifts to "3:10 PM" (or earlier), sends an immediate SMS showing old vs new clock time.
 * 4. Distance Progress (`DISTANCE_PROGRESS`) — sends an update whenever the passenger actually moves
 *    by at least `distanceStepMeters` (instead of wasting SMS on a fixed timer while stationary).
 * 5. Key Status Changes (`APPROACHING_DESTINATION`, `TRAFFIC_DELAY`).
 */
class SmsTriggerEngine(
    private val distanceStepMeters: Int = 2000,
    private val etaChangeThresholdMinutes: Int = 5,
    private val sendOnStatusChange: Boolean = true,
    private val minDistanceCooldownMs: Long = 60_000L,
    private val minEtaShiftCooldownMs: Long = 90_000L,
    private val minTrafficDelayCooldownMs: Long = 8 * 60_000L
) {
    private var hasSentStartSms: Boolean = false
    private var hasSentApproachingSms: Boolean = false
    private var hasSentArrivedSms: Boolean = false

    private var lastSentLocation: GeoPoint? = null
    private var lastSentExpectedArrivalMillis: Long? = null
    private var lastDistanceSmsAtMillis: Long = 0L
    private var lastEtaShiftSmsAtMillis: Long = 0L
    private var lastTrafficDelaySmsAtMillis: Long = 0L

    fun evaluate(
        currentLocation: GeoPoint,
        remainingDistanceMeters: Double,
        estimatedMinutesRemaining: Int?,
        newAlerts: List<FiredAlertEvent>,
        trafficDelayTriggered: Boolean,
        nowMillis: Long
    ): SmsTriggerDecision? {
        val currentExpectedArrivalMillis = estimatedMinutesRemaining?.let {
            nowMillis + it * 60_000L
        }

        // 1. Arrival Confirmation (highest priority — always sent once upon reaching destination)
        val arrivedNow = newAlerts.any { it.stage == AlertStage.ARRIVAL } || remainingDistanceMeters <= 120.0
        if (arrivedNow && !hasSentArrivedSms) {
            return SmsTriggerDecision(reason = SmsUpdateReason.ARRIVED)
        }
        if (hasSentArrivedSms) {
            return null
        }

        // 2. Trip Started (first GPS fix)
        if (!hasSentStartSms) {
            return SmsTriggerDecision(reason = SmsUpdateReason.TRIP_STARTED)
        }

        // 3. Approaching Destination (Primary alert reached)
        if (sendOnStatusChange && !hasSentApproachingSms && newAlerts.any { it.stage == AlertStage.PRIMARY_ALERT }) {
            return SmsTriggerDecision(reason = SmsUpdateReason.APPROACHING_DESTINATION)
        }

        // 4. Instant Arrival Clock Time Change (e.g. 03:00 PM -> 03:10 PM)
        val prevArrival = lastSentExpectedArrivalMillis
        if (etaChangeThresholdMinutes > 0 &&
            prevArrival != null &&
            currentExpectedArrivalMillis != null
        ) {
            val shiftMinutes = ((currentExpectedArrivalMillis - prevArrival) / 60_000.0).roundToInt()
            val cooldownPassed = lastEtaShiftSmsAtMillis == 0L ||
                (nowMillis - lastEtaShiftSmsAtMillis) >= minEtaShiftCooldownMs
            if (abs(shiftMinutes) >= etaChangeThresholdMinutes && cooldownPassed) {
                return SmsTriggerDecision(
                    reason = SmsUpdateReason.ETA_CLOCK_CHANGED,
                    previousArrivalClockMillis = prevArrival,
                    etaShiftMinutes = shiftMinutes
                )
            }
        }

        // 5. Traffic / Road Incident Delay Alert
        if (sendOnStatusChange && trafficDelayTriggered) {
            val delayCooldownPassed = lastTrafficDelaySmsAtMillis == 0L ||
                (nowMillis - lastTrafficDelaySmsAtMillis) >= minTrafficDelayCooldownMs
            if (delayCooldownPassed) {
                return SmsTriggerDecision(reason = SmsUpdateReason.TRAFFIC_DELAY)
            }
        }

        // 6. Distance-Based Progress Update (only when passenger has actually moved >= distanceStepMeters)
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
     * Call ONLY after an SMS is actually sent (or attempted successfully) so baselines stay accurate
     * with what the recipient actually received on their phone.
     */
    fun markSent(
        reason: SmsUpdateReason,
        location: GeoPoint?,
        estimatedMinutesRemaining: Int?,
        nowMillis: Long
    ) {
        if (location != null) {
            lastSentLocation = location
        }
        if (estimatedMinutesRemaining != null) {
            lastSentExpectedArrivalMillis = nowMillis + estimatedMinutesRemaining * 60_000L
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
            SmsUpdateReason.ETA_CLOCK_CHANGED -> {
                lastEtaShiftSmsAtMillis = nowMillis
            }
            SmsUpdateReason.TRAFFIC_DELAY -> {
                lastTrafficDelaySmsAtMillis = nowMillis
            }
            SmsUpdateReason.DISTANCE_PROGRESS -> {
                lastDistanceSmsAtMillis = nowMillis
            }
            SmsUpdateReason.MANUAL_NOW -> {
                hasSentStartSms = true
                lastDistanceSmsAtMillis = nowMillis
            }
            SmsUpdateReason.TEST_MESSAGE -> Unit
        }
    }
}
