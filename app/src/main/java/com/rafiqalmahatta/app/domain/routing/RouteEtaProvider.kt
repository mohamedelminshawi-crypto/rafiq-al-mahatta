package com.rafiqalmahatta.app.domain.routing

import com.rafiqalmahatta.app.domain.geo.GeoMath
import com.rafiqalmahatta.app.domain.model.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Result from a [RouteEtaProvider] query.
 */
sealed interface RouteEtaResult {
    data class OnlineEta(
        val etaSeconds: Int,
        val distanceMeters: Double,
        val summary: String? = null,
        val normalDurationSeconds: Int? = null
    ) : RouteEtaResult

    data class Unavailable(
        val reason: String
    ) : RouteEtaResult
}

/**
 * Abstract routing/ETA provider interface so real Directions / Distance Matrix / OSRM APIs
 * can be plugged in without changing [com.rafiqalmahatta.app.domain.engine.AlertTriggerEngine]
 * or the tracking service.
 */
interface RouteEtaProvider {
    suspend fun estimateEta(
        origin: GeoPoint,
        destination: GeoPoint,
        currentSpeedMps: Float? = null
    ): RouteEtaResult
}

/**
 * Local speed-based ETA estimator used for offline development, emulator tests, and when no
 * external routing API key is configured.
 *
 * Also supports [simulateOffline] so testers can verify automatic fallback to offline distance
 * mode (e.g., entering a metro tunnel).
 */
class OfflineSpeedRouteEtaProvider(
    private val isNetworkAvailable: () -> Boolean = { true },
    @Volatile var simulateOffline: Boolean = false
) : RouteEtaProvider {

    override suspend fun estimateEta(
        origin: GeoPoint,
        destination: GeoPoint,
        currentSpeedMps: Float?
    ): RouteEtaResult {
        if (simulateOffline || !isNetworkAvailable()) {
            return RouteEtaResult.Unavailable("Network unavailable or tunnel mode simulated")
        }

        val straightMeters = GeoMath.distanceMeters(origin, destination)
        val roadDistance = straightMeters * 1.22
        val etaSeconds = GeoMath.estimateEtaSeconds(
            distanceMeters = straightMeters,
            currentSpeedMps = currentSpeedMps,
            roadFactor = 1.22
        )
        return RouteEtaResult.OnlineEta(
            etaSeconds = etaSeconds,
            distanceMeters = roadDistance,
            summary = "Speed-based estimate"
        )
    }
}

/**
 * Production slot for a real Directions / Distance Matrix API (e.g., Google Distance Matrix API).
 *
 * Plug in your API key via `ROUTING_API_KEY` in `local.properties`. When the key is blank or the
 * HTTP request fails (no internet, tunnel, timeout), this provider cleanly returns
 * [RouteEtaResult.Unavailable] so [com.rafiqalmahatta.app.domain.engine.AlertTriggerEngine]
 * switches seamlessly to offline distance / geofence fallback.
 */
class RemoteDirectionsRouteEtaProvider(
    private val apiKey: String,
    private val fallbackProvider: RouteEtaProvider? = null
) : RouteEtaProvider {

    override suspend fun estimateEta(
        origin: GeoPoint,
        destination: GeoPoint,
        currentSpeedMps: Float?
    ): RouteEtaResult {
        if (apiKey.isBlank()) {
            return fallbackProvider?.estimateEta(origin, destination, currentSpeedMps)
                ?: RouteEtaResult.Unavailable("No ROUTING_API_KEY configured")
        }

        return withContext(Dispatchers.IO) {
            try {
                val endpoint = buildString {
                    append("https://maps.googleapis.com/maps/api/distancematrix/json")
                    append("?origins=${origin.latitude},${origin.longitude}")
                    append("&destinations=${destination.latitude},${destination.longitude}")
                    append("&mode=driving&departure_time=now")
                    append("&key=$apiKey")
                }
                val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5_000
                    readTimeout = 5_000
                    requestMethod = "GET"
                }
                if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                    return@withContext RouteEtaResult.Unavailable("HTTP ${conn.responseCode}")
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                parseGoogleDistanceMatrixJson(body)
            } catch (e: Exception) {
                RouteEtaResult.Unavailable(e.message ?: "Routing network error")
            }
        }
    }

    private fun parseGoogleDistanceMatrixJson(json: String): RouteEtaResult {
        val root = JSONObject(json)
        val rows = root.optJSONArray("rows") ?: return RouteEtaResult.Unavailable("Empty rows")
        if (rows.length() == 0) return RouteEtaResult.Unavailable("No rows returned")
        val elements = rows.getJSONObject(0).optJSONArray("elements")
            ?: return RouteEtaResult.Unavailable("Empty elements")
        if (elements.length() == 0) return RouteEtaResult.Unavailable("No elements returned")

        val element = elements.getJSONObject(0)
        if (element.optString("status") != "OK") {
            return RouteEtaResult.Unavailable("Route status: ${element.optString("status")}")
        }
        val normalDurationObj = element.optJSONObject("duration")
        val durationObj = element.optJSONObject("duration_in_traffic")
            ?: normalDurationObj
            ?: return RouteEtaResult.Unavailable("Missing duration")
        val distanceObj = element.optJSONObject("distance")
            ?: return RouteEtaResult.Unavailable("Missing distance")

        return RouteEtaResult.OnlineEta(
            etaSeconds = durationObj.optInt("value", 0),
            distanceMeters = distanceObj.optDouble("value", 0.0),
            summary = durationObj.optString("text", ""),
            normalDurationSeconds = normalDurationObj?.optInt("value")?.takeIf { it > 0 }
        )
    }
}
