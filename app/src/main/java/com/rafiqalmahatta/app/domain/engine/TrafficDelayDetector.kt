package com.rafiqalmahatta.app.domain.engine

import com.rafiqalmahatta.app.domain.geo.GeoMath
import com.rafiqalmahatta.app.domain.model.AppLanguage
import com.rafiqalmahatta.app.domain.model.GeoPoint
import com.rafiqalmahatta.app.domain.model.TrafficCondition
import com.rafiqalmahatta.app.domain.routing.RouteEtaResult
import kotlin.math.roundToInt

data class TrafficDelayEvaluation(
    val condition: TrafficCondition,
    val estimatedDelayMinutes: Int,
    val shouldAnnounceAlert: Boolean,
    val isRecoveryAnnouncement: Boolean = false,
    val spokenMessage: String? = null
)

/**
 * Real-time traffic congestion, road delay, and standstill/incident detector.
 *
 * Combines three complementary signals so it works both WITH and WITHOUT a live traffic API key:
 * 1. Live Traffic API differential (`duration_in_traffic` vs free-flow `normalDurationSeconds`).
 * 2. Expected Arrival Clock Drift (detects when the predicted arrival time slips later by >= threshold).
 * 3. GPS Kinematic Standstill / Bottleneck detection (detects when a previously moving vehicle crawls
 *    or stops on the road for >= 3 minutes while still far from the destination, indicating a jam or accident).
 *
 * Enforces cooldown deduplication so TalkBack and TTS never spam the passenger.
 */
class TrafficDelayDetector(
    private val delayThresholdMinutes: Int = 4,
    private val standstillThresholdMs: Long = 180_000L,
    private val alertCooldownMs: Long = 8 * 60_000L
) {
    private var tripOriginPoint: GeoPoint? = null
    private var hasConfirmedTripMovement: Boolean = false
    private var peakCruisingSpeedMps: Float = 0f

    // Expected arrival baseline (rolling minimum during normal flow, updated on recovery)
    private var baselineExpectedArrivalMillis: Long? = null

    // Standstill / crawl tracking
    private var slowdownAnchorPoint: GeoPoint? = null
    private var slowdownStartedAtMillis: Long? = null
    private var recoveryStartedAtMillis: Long? = null

    // Current state & deduplication
    var currentCondition: TrafficCondition = TrafficCondition.NORMAL
        private set
    var currentDelayMinutes: Int = 0
        private set
    private var lastDelayAlertAtMillis: Long? = null
    private var lastAlertedCondition: TrafficCondition = TrafficCondition.NORMAL

    fun evaluate(
        currentLocation: GeoPoint,
        remainingDistanceMeters: Double,
        speedMps: Float?,
        etaResult: RouteEtaResult,
        nowMillis: Long,
        language: AppLanguage,
        enabled: Boolean = true
    ): TrafficDelayEvaluation {
        if (!enabled) {
            currentCondition = TrafficCondition.NORMAL
            currentDelayMinutes = 0
            return TrafficDelayEvaluation(TrafficCondition.NORMAL, 0, shouldAnnounceAlert = false)
        }

        if (tripOriginPoint == null) {
            tripOriginPoint = currentLocation
        }

        // Ignore traffic checks once practically at the destination (< 300m)
        if (remainingDistanceMeters < 300.0) {
            slowdownStartedAtMillis = null
            slowdownAnchorPoint = null
            return TrafficDelayEvaluation(
                condition = currentCondition,
                estimatedDelayMinutes = currentDelayMinutes,
                shouldAnnounceAlert = false
            )
        }

        val movedFromOrigin = tripOriginPoint?.let { GeoMath.distanceMeters(it, currentLocation) } ?: 0.0
        if ((speedMps != null && speedMps >= 4.0f) || movedFromOrigin >= 250.0) {
            hasConfirmedTripMovement = true
        }
        if (speedMps != null && speedMps > peakCruisingSpeedMps && speedMps < 55f) {
            peakCruisingSpeedMps = speedMps
        }

        // --- Signal 1: Live API traffic differential ---
        var apiDelayMinutes = 0
        var apiSevere = false
        if (etaResult is RouteEtaResult.OnlineEta && etaResult.normalDurationSeconds != null && etaResult.normalDurationSeconds > 60) {
            val extraSec = (etaResult.etaSeconds - etaResult.normalDurationSeconds).coerceAtLeast(0)
            val ratio = etaResult.etaSeconds.toDouble() / etaResult.normalDurationSeconds.toDouble()
            if (extraSec >= delayThresholdMinutes * 60 || (extraSec >= 180 && ratio >= 1.35)) {
                apiDelayMinutes = (extraSec / 60.0).roundToInt().coerceAtLeast(1)
                apiSevere = extraSec >= (delayThresholdMinutes * 2) * 60 || ratio >= 1.75
            }
        }

        // --- Signal 2: Expected Arrival Clock Drift ---
        var driftDelayMinutes = 0
        if (etaResult is RouteEtaResult.OnlineEta) {
            val expectedArrival = nowMillis + etaResult.etaSeconds * 1000L
            val baseline = baselineExpectedArrivalMillis
            if (baseline == null) {
                baselineExpectedArrivalMillis = expectedArrival
            } else {
                val slipMillis = expectedArrival - baseline
                if (slipMillis < 0L) {
                    // Faster than baseline -> tighten baseline gradually
                    baselineExpectedArrivalMillis = expectedArrival
                } else if (slipMillis >= delayThresholdMinutes * 60_000L) {
                    driftDelayMinutes = (slipMillis / 60_000.0).roundToInt().coerceAtLeast(1)
                }
            }
        }

        // --- Signal 3: GPS Kinematic Standstill / Prolonged Slowdown ---
        var isStandstill = false
        var isProlongedCrawl = false
        var standstillDelayMinutes = 0
        if (hasConfirmedTripMovement) {
            val isVerySlow = speedMps != null && speedMps < 1.8f
            val isCrawl = speedMps != null && speedMps < 3.5f && peakCruisingSpeedMps >= 7.5f
            val anchor = slowdownAnchorPoint
            val movedFromAnchor = if (anchor != null) GeoMath.distanceMeters(anchor, currentLocation) else Double.MAX_VALUE

            if (isVerySlow || isCrawl || (speedMps == null && movedFromAnchor < 80.0)) {
                if (slowdownStartedAtMillis == null) {
                    slowdownStartedAtMillis = nowMillis
                    slowdownAnchorPoint = currentLocation
                } else if (movedFromAnchor > 160.0 && !isVerySlow && !isCrawl) {
                    slowdownStartedAtMillis = nowMillis
                    slowdownAnchorPoint = currentLocation
                }
                val stalledForMs = nowMillis - (slowdownStartedAtMillis ?: nowMillis)
                if (stalledForMs >= standstillThresholdMs) {
                    standstillDelayMinutes = (stalledForMs / 60_000.0).roundToInt().coerceAtLeast(delayThresholdMinutes)
                    if (isVerySlow || movedFromAnchor < 80.0) {
                        isStandstill = true
                    } else {
                        isProlongedCrawl = true
                    }
                }
                recoveryStartedAtMillis = null
            } else {
                slowdownStartedAtMillis = null
                slowdownAnchorPoint = null
            }
        }

        // --- Combine signals ---
        val detectedDelay = maxOf(apiDelayMinutes, driftDelayMinutes, standstillDelayMinutes)
        val detectedCondition = when {
            apiSevere -> TrafficCondition.SEVERE_INCIDENT
            isStandstill -> TrafficCondition.ROAD_STANDSTILL
            apiDelayMinutes >= delayThresholdMinutes ||
                driftDelayMinutes >= delayThresholdMinutes ||
                isProlongedCrawl -> TrafficCondition.HEAVY_TRAFFIC
            else -> TrafficCondition.NORMAL
        }

        // --- Check recovery from previous delay ---
        if (detectedCondition == TrafficCondition.NORMAL && currentCondition != TrafficCondition.NORMAL) {
            val movingNormally = speedMps == null || speedMps >= 5.5f
            if (movingNormally) {
                if (recoveryStartedAtMillis == null) {
                    recoveryStartedAtMillis = nowMillis
                }
                if (nowMillis - (recoveryStartedAtMillis ?: nowMillis) >= 45_000L) {
                    currentCondition = TrafficCondition.NORMAL
                    currentDelayMinutes = 0
                    lastAlertedCondition = TrafficCondition.NORMAL
                    recoveryStartedAtMillis = null
                    if (etaResult is RouteEtaResult.OnlineEta) {
                        baselineExpectedArrivalMillis = nowMillis + etaResult.etaSeconds * 1000L
                    }
                    val recoveryMsg = formatTrafficRecoveryMessage(language)
                    return TrafficDelayEvaluation(
                        condition = TrafficCondition.NORMAL,
                        estimatedDelayMinutes = 0,
                        shouldAnnounceAlert = true,
                        isRecoveryAnnouncement = true,
                        spokenMessage = recoveryMsg
                    )
                }
            }
            return TrafficDelayEvaluation(
                condition = currentCondition,
                estimatedDelayMinutes = currentDelayMinutes,
                shouldAnnounceAlert = false
            )
        }

        recoveryStartedAtMillis = null
        currentCondition = detectedCondition
        currentDelayMinutes = detectedDelay

        if (detectedCondition == TrafficCondition.NORMAL) {
            return TrafficDelayEvaluation(TrafficCondition.NORMAL, 0, shouldAnnounceAlert = false)
        }

        val lastAlert = lastDelayAlertAtMillis
        val escalated = severityRank(detectedCondition) > severityRank(lastAlertedCondition)
        val cooldownPassed = lastAlert == null || (nowMillis - lastAlert) >= alertCooldownMs

        val shouldAnnounce = escalated || cooldownPassed
        return if (shouldAnnounce) {
            lastDelayAlertAtMillis = nowMillis
            lastAlertedCondition = detectedCondition
            val newEtaMins = (etaResult as? RouteEtaResult.OnlineEta)?.let {
                (it.etaSeconds / 60.0).roundToInt().coerceAtLeast(1)
            }
            TrafficDelayEvaluation(
                condition = detectedCondition,
                estimatedDelayMinutes = detectedDelay,
                shouldAnnounceAlert = true,
                isRecoveryAnnouncement = false,
                spokenMessage = formatTrafficDelayMessage(
                    condition = detectedCondition,
                    delayMinutes = detectedDelay,
                    newEtaMinutes = newEtaMins,
                    language = language
                )
            )
        } else {
            TrafficDelayEvaluation(
                condition = detectedCondition,
                estimatedDelayMinutes = detectedDelay,
                shouldAnnounceAlert = false
            )
        }
    }

    fun triggerSimulatedDelay(
        delayMinutes: Int,
        newEtaMinutes: Int?,
        language: AppLanguage,
        nowMillis: Long = System.currentTimeMillis()
    ): TrafficDelayEvaluation {
        currentCondition = TrafficCondition.ROAD_STANDSTILL
        currentDelayMinutes = delayMinutes.coerceAtLeast(1)
        lastDelayAlertAtMillis = nowMillis
        lastAlertedCondition = currentCondition
        return TrafficDelayEvaluation(
            condition = currentCondition,
            estimatedDelayMinutes = currentDelayMinutes,
            shouldAnnounceAlert = true,
            isRecoveryAnnouncement = false,
            spokenMessage = formatTrafficDelayMessage(
                condition = currentCondition,
                delayMinutes = currentDelayMinutes,
                newEtaMinutes = newEtaMinutes,
                language = language
            )
        )
    }

    private fun severityRank(condition: TrafficCondition): Int = when (condition) {
        TrafficCondition.NORMAL -> 0
        TrafficCondition.HEAVY_TRAFFIC -> 1
        TrafficCondition.ROAD_STANDSTILL -> 2
        TrafficCondition.SEVERE_INCIDENT -> 3
    }

    companion object {
        fun formatTrafficDelayMessage(
            condition: TrafficCondition,
            delayMinutes: Int,
            newEtaMinutes: Int?,
            language: AppLanguage
        ): String {
            val isArabic = AnnouncementFormatter.isArabic(language)
            val delayMinSafe = delayMinutes.coerceAtLeast(1)
            return if (isArabic) {
                val base = when (condition) {
                    TrafficCondition.ROAD_STANDSTILL ->
                        "تنبيه مروري: يوجد توقف أو ازدحام شديد على الطريق، قد يكون بسبب زحام أو حادث مروري. التأخير المقدر حوالي ${AnnouncementFormatter.formatMinutesArabic(delayMinSafe)}."
                    TrafficCondition.SEVERE_INCIDENT ->
                        "تنبيه عاجل على الطريق: يوجد زحام شديد أو حادث مروري يسبب تأخيراً بحوالي ${AnnouncementFormatter.formatMinutesArabic(delayMinSafe)}."
                    TrafficCondition.HEAVY_TRAFFIC ->
                        "تنبيه زحام مروري: الحركة بطيئة على الطريق ويوجد تأخير متوقع حوالي ${AnnouncementFormatter.formatMinutesArabic(delayMinSafe)}."
                    TrafficCondition.NORMAL -> ""
                }
                if (newEtaMinutes != null && base.isNotEmpty()) {
                    "$base الوقت المتوقع الجديد للوصول حوالي ${AnnouncementFormatter.formatMinutesArabic(newEtaMinutes)}."
                } else base
            } else {
                val base = when (condition) {
                    TrafficCondition.ROAD_STANDSTILL ->
                        "Road alert: Prolonged standstill detected, possibly due to heavy congestion or a road incident. Estimated delay about $delayMinSafe minutes."
                    TrafficCondition.SEVERE_INCIDENT ->
                        "Traffic alert: Severe congestion or road incident ahead, causing about $delayMinSafe minutes of delay."
                    TrafficCondition.HEAVY_TRAFFIC ->
                        "Traffic update: Heavy traffic slowdown detected, adding about $delayMinSafe minutes to your trip."
                    TrafficCondition.NORMAL -> ""
                }
                if (newEtaMinutes != null && base.isNotEmpty()) {
                    "$base Updated ETA is about $newEtaMinutes minutes."
                } else base
            }
        }

        fun formatTrafficRecoveryMessage(language: AppLanguage): String {
            return if (AnnouncementFormatter.isArabic(language)) {
                "تحديث مروري: تحسنت حركة المرور الآن وعاد السير إلى طبيعته."
            } else {
                "Traffic update: Road conditions have improved and traffic is moving normally again."
            }
        }
    }
}
