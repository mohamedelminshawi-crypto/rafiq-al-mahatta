package com.rafiqalmahatta.app.domain.geo

import com.rafiqalmahatta.app.domain.model.GeoPoint
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure geographic calculation utilities using the WGS84 Haversine formula.
 */
object GeoMath {
    private const val EARTH_RADIUS_METERS = 6_371_000.0
    private const val DEFAULT_URBAN_TRANSIT_SPEED_MPS = 9.5 // ~34 km/h typical metro/bus average
    private const val MIN_RELIABLE_SPEED_MPS = 1.2 // ~4.3 km/h walking speed floor

    /**
     * Computes great-circle distance in meters between two [GeoPoint]s.
     */
    fun distanceMeters(from: GeoPoint, to: GeoPoint): Double {
        val dLat = Math.toRadians(to.latitude - from.latitude)
        val dLon = Math.toRadians(to.longitude - from.longitude)
        val lat1 = Math.toRadians(from.latitude)
        val lat2 = Math.toRadians(to.latitude)

        val a = sin(dLat / 2).pow(2) +
            cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return EARTH_RADIUS_METERS * c
    }

    /**
     * Estimates travel duration in seconds from straight-line distance with a road-winding factor.
     */
    fun estimateEtaSeconds(
        distanceMeters: Double,
        currentSpeedMps: Float? = null,
        roadFactor: Double = 1.25
    ): Int {
        if (distanceMeters <= 0.0) return 0
        val effectiveSpeed = when {
            currentSpeedMps != null && currentSpeedMps >= MIN_RELIABLE_SPEED_MPS -> currentSpeedMps.toDouble()
            else -> DEFAULT_URBAN_TRANSIT_SPEED_MPS
        }
        val adjustedDistance = distanceMeters * roadFactor
        return (adjustedDistance / effectiveSpeed).roundToInt().coerceAtLeast(0)
    }

    /**
     * Interpolates a geographic point along the path from [start] to [end] for GPS simulation.
     */
    fun interpolate(start: GeoPoint, end: GeoPoint, fraction: Double): GeoPoint {
        val f = fraction.coerceIn(0.0, 1.0)
        return GeoPoint(
            latitude = start.latitude + (end.latitude - start.latitude) * f,
            longitude = start.longitude + (end.longitude - start.longitude) * f
        )
    }

    /**
     * Parses manual coordinate strings such as "30.0609, 31.2461" or "30.0609 31.2461".
     */
    fun parseCoordinates(input: String): GeoPoint? {
        val cleaned = input.trim()
        val parts = cleaned.split(",", " ", ";").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size != 2) return null
        val lat = parts[0].toDoubleOrNull() ?: return null
        val lng = parts[1].toDoubleOrNull() ?: return null
        val point = GeoPoint(lat, lng)
        return if (point.isValid()) point else null
    }

    /**
     * Computes initial compass bearing in degrees [0, 360) from [from] to [to].
     */
    fun bearingDegrees(from: GeoPoint, to: GeoPoint): Double {
        val lat1 = Math.toRadians(from.latitude)
        val lat2 = Math.toRadians(to.latitude)
        val dLon = Math.toRadians(to.longitude - from.longitude)
        val y = sin(dLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        val raw = Math.toDegrees(atan2(y, x))
        return (raw + 360.0) % 360.0
    }

    fun cardinalDirection(bearingDegrees: Double, isArabic: Boolean): String {
        val idx = (((bearingDegrees + 22.5) % 360.0) / 45.0).toInt().coerceIn(0, 7)
        return if (isArabic) {
            when (idx) {
                0 -> "الشمال"
                1 -> "الشمال الشرقي"
                2 -> "الشرق"
                3 -> "الجنوب الشرقي"
                4 -> "الجنوب"
                5 -> "الجنوب الغربي"
                6 -> "الغرب"
                else -> "الشمال الغربي"
            }
        } else {
            when (idx) {
                0 -> "North"
                1 -> "Northeast"
                2 -> "East"
                3 -> "Southeast"
                4 -> "South"
                5 -> "Southwest"
                6 -> "West"
                else -> "Northwest"
            }
        }
    }
}
