package com.rafiqalmahatta.app.domain.engine

import com.rafiqalmahatta.app.domain.geo.GeoMath
import com.rafiqalmahatta.app.domain.model.GeoPoint
import com.rafiqalmahatta.app.domain.routing.RouteEtaResult
import kotlin.math.roundToInt

/**
 * Snapshot of actual route distance progress computed by [RouteProgressTracker].
 * When route data is unavailable or unreliable, [isDistanceReliable] is `false` and
 * [progressPercent] is `null` so the app never invents progress or triggers false 25%/50% alerts.
 */
data class RouteProgressSnapshot(
    val totalRouteDistanceMeters: Double?,
    val traveledDistanceMeters: Double,
    val remainingRouteDistanceMeters: Double?,
    val progressPercent: Int?,
    val isDistanceReliable: Boolean,
    val gpsJumpRejected: Boolean = false
)

/**
 * Accurate route-distance progress calculator with GPS spike/jump rejection.
 *
 * Rules:
 * - Relies on actual route distance ([RouteEtaResult.OnlineEta.distanceMeters]) rather than naive
 *   straight-line distance between stations.
 * - Filters physically impossible GPS jumps (implied speed > 65 m/s) and noisy/inaccurate fixes
 *   (accuracy > 120 m) before accumulating traveled distance.
 * - Never invents a route distance or progress percentage when route data is unavailable.
 */
class RouteProgressTracker(
    private val maxRealisticSpeedMps: Double = 65.0, // ~234 km/h (high-speed rail ceiling)
    private val minValidStepMeters: Double = 8.0,
    private val maxAcceptableAccuracyMeters: Float = 120f,
    private val minMeaningfulRouteMeters: Double = 400.0
) {
    private var initialRouteDistanceMeters: Double? = null
    private var accumulatedTraveledMeters: Double = 0.0
    private var lastAcceptedLocation: GeoPoint? = null
    private var lastAcceptedTimestampMillis: Long = 0L
    private var lastReliableRemainingRouteMeters: Double? = null

    val totalDistanceMeters: Double?
        get() = initialRouteDistanceMeters

    val traveledDistanceMeters: Double
        get() = accumulatedTraveledMeters

    fun restore(
        totalRouteMeters: Double?,
        traveledMeters: Double
    ) {
        if (totalRouteMeters != null && totalRouteMeters > 0.0) {
            initialRouteDistanceMeters = totalRouteMeters
        }
        if (traveledMeters >= 0.0) {
            accumulatedTraveledMeters = traveledMeters
        }
    }

    fun update(
        currentLocation: GeoPoint,
        etaResult: RouteEtaResult,
        nowMillis: Long,
        accuracyMeters: Float? = null
    ): RouteProgressSnapshot {
        if (!currentLocation.isValid()) {
            return RouteProgressSnapshot(
                totalRouteDistanceMeters = initialRouteDistanceMeters,
                traveledDistanceMeters = accumulatedTraveledMeters,
                remainingRouteDistanceMeters = lastReliableRemainingRouteMeters,
                progressPercent = computeProgressPercent(),
                isDistanceReliable = false
            )
        }

        val poorAccuracy = accuracyMeters != null && accuracyMeters > maxAcceptableAccuracyMeters
        var jumpRejected = false

        if (!poorAccuracy) {
            val prevLoc = lastAcceptedLocation
            if (prevLoc == null) {
                lastAcceptedLocation = currentLocation
                lastAcceptedTimestampMillis = nowMillis
            } else {
                val deltaMeters = GeoMath.distanceMeters(prevLoc, currentLocation)
                val deltaSec = ((nowMillis - lastAcceptedTimestampMillis) / 1000.0).coerceAtLeast(1.0)
                val impliedSpeed = deltaMeters / deltaSec

                if (impliedSpeed > maxRealisticSpeedMps && deltaMeters > 250.0) {
                    // Reject physically impossible GPS teleport/jump
                    jumpRejected = true
                } else {
                    if (deltaMeters >= minValidStepMeters) {
                        accumulatedTraveledMeters += deltaMeters
                    }
                    lastAcceptedLocation = currentLocation
                    lastAcceptedTimestampMillis = nowMillis
                }
            }
        }

        if (etaResult is RouteEtaResult.OnlineEta && etaResult.distanceMeters >= 0.0 && !poorAccuracy && !jumpRejected) {
            val routeRemaining = etaResult.distanceMeters
            lastReliableRemainingRouteMeters = routeRemaining

            val currentTotal = initialRouteDistanceMeters
            if (currentTotal == null) {
                if (routeRemaining >= minMeaningfulRouteMeters) {
                    initialRouteDistanceMeters = routeRemaining
                }
            } else {
                // If actual route distance expands slightly due to rerouting, update total cleanly
                val impliedTotal = accumulatedTraveledMeters + routeRemaining
                if (impliedTotal > currentTotal * 1.15 && routeRemaining > currentTotal) {
                    initialRouteDistanceMeters = impliedTotal
                }
            }
        }

        val total = initialRouteDistanceMeters
        val remaining = lastReliableRemainingRouteMeters
        val hasValidRoute = total != null && total >= minMeaningfulRouteMeters && remaining != null

        val effectiveTraveled = if (hasValidRoute && total != null && remaining != null) {
            // Blend route-delta progress with filtered GPS path progress, clamped safely to [0, total]
            val routeBasedTraveled = (total - remaining).coerceIn(0.0, total)
            if (accumulatedTraveledMeters > 0.0) {
                maxOf(routeBasedTraveled, accumulatedTraveledMeters.coerceAtMost(total))
            } else {
                routeBasedTraveled
            }
        } else {
            accumulatedTraveledMeters
        }

        val isReliable = hasValidRoute && !poorAccuracy && !jumpRejected
        val pct = if (hasValidRoute && total != null && total > 0.0) {
            ((effectiveTraveled / total) * 100.0).roundToInt().coerceIn(0, 100)
        } else {
            null
        }

        return RouteProgressSnapshot(
            totalRouteDistanceMeters = total,
            traveledDistanceMeters = effectiveTraveled,
            remainingRouteDistanceMeters = remaining,
            progressPercent = pct,
            isDistanceReliable = isReliable,
            gpsJumpRejected = jumpRejected
        )
    }

    private fun computeProgressPercent(): Int? {
        val total = initialRouteDistanceMeters ?: return null
        val rem = lastReliableRemainingRouteMeters ?: return null
        if (total < minMeaningfulRouteMeters) return null
        val traveled = (total - rem).coerceIn(0.0, total)
        return ((traveled / total) * 100.0).roundToInt().coerceIn(0, 100)
    }
}
