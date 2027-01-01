package com.rafiqalmahatta.app.domain.places

import com.rafiqalmahatta.app.domain.engine.AnnouncementFormatter
import com.rafiqalmahatta.app.domain.geo.GeoMath
import com.rafiqalmahatta.app.domain.model.AppLanguage
import com.rafiqalmahatta.app.domain.model.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Resolves a human-readable current place name (street, district, or nearest station)
 * for "Where Am I" ("أين أنا") and periodic spoken location announcements.
 */
interface ReverseGeocoderProvider {
    suspend fun resolvePlaceName(
        location: GeoPoint,
        language: AppLanguage,
        allowNetwork: Boolean = true
    ): String
}

/**
 * Hybrid online + offline reverse geocoder:
 * 1. Android Google Geocoder (Google Maps street + district + city in Arabic/English — zero API key!)
 * 2. OpenStreetMap Nominatim reverse endpoint fallback
 * 3. Offline nearest-station fallback using Haversine distance
 */
class HybridReverseGeocoderProvider(
    private val localSearchProvider: LocalPlaceSearchProvider = LocalPlaceSearchProvider(),
    private val googleReverseGeocoder: suspend (GeoPoint, Boolean) -> String? = { _, _ -> null },
    private val isNetworkAvailable: () -> Boolean = { true }
) : ReverseGeocoderProvider {

    override suspend fun resolvePlaceName(
        location: GeoPoint,
        language: AppLanguage,
        allowNetwork: Boolean
    ): String {
        val arabic = AnnouncementFormatter.isArabic(language)

        if (allowNetwork && isNetworkAvailable()) {
            // 1. Try Google Maps Android Geocoder first for crisp Arabic street & area names
            val googleName = runCatching { googleReverseGeocoder(location, arabic) }
                .getOrNull()
                ?.trim()
                ?.takeIf { it.isNotBlank() && !isPlusCodeOnly(it) }

            if (googleName != null && isSpecificAddress(googleName)) {
                return googleName
            }

            // 2. If Google returned nothing or only a broad city/governorate, cross-check Nominatim at zoom=18 (building/street level)
            val remoteName = fetchNominatimReverse(location, arabic)
                ?.trim()
                ?.takeIf { it.isNotBlank() }

            if (remoteName != null && (googleName == null || isSpecificAddress(remoteName) || remoteName.length > googleName.length)) {
                return remoteName
            }

            if (googleName != null) {
                return googleName
            }
        }

        // 3. Offline nearest-station fallback
        return resolveNearestLocalPlace(location, language)
    }

    internal fun isSpecificAddress(address: String): Boolean {
        val parts = address.split('،', ',').map { it.trim() }.filter { it.isNotBlank() }
        return parts.size >= 2
    }

    internal fun isPlusCodeOnly(address: String): Boolean {
        val firstPart = address.substringBefore('،').substringBefore(',').trim()
        return PLUS_CODE_REGEX.matches(firstPart)
    }

    private suspend fun resolveNearestLocalPlace(
        location: GeoPoint,
        language: AppLanguage
    ): String {
        val arabic = AnnouncementFormatter.isArabic(language)
        val candidates = localSearchProvider.searchPlaces("")
        val nearest = candidates
            .map { place ->
                place to GeoMath.distanceMeters(location, GeoPoint(place.latitude, place.longitude))
            }
            .minByOrNull { it.second }

        if (nearest != null && nearest.second <= 15_000.0) {
            val (place, meters) = nearest
            val distText = AnnouncementFormatter.formatDistance(meters, language)
            return if (arabic) {
                if (meters <= 250.0) {
                    "عند ${place.name}"
                } else {
                    "بالقرب من ${place.name} على بُعد $distText"
                }
            } else {
                if (meters <= 250.0) {
                    "At ${place.name}"
                } else {
                    "Near ${place.name} ($distText away)"
                }
            }
        }

        return if (arabic) {
            "في الطريق نحو وجهتك"
        } else {
            "On the way to your destination"
        }
    }

    private suspend fun fetchNominatimReverse(location: GeoPoint, arabic: Boolean): String? =
        withContext(Dispatchers.IO) {
            try {
                val langParam = if (arabic) "ar,en" else "en,ar"
                // zoom=18 requests building + exact street + POI level reverse geocoding
                val urlStr = "https://nominatim.openstreetmap.org/reverse?format=json&zoom=18" +
                    "&addressdetails=1&namedetails=1&accept-language=$langParam" +
                    "&lat=${location.latitude}&lon=${location.longitude}"
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4_000
                    readTimeout = 4_000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "RafiqAlMahattaAndroid/1.5 (Accessibility Transit Alert)")
                    setRequestProperty("Accept", "application/json")
                }
                if (conn.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                parseReverseJson(body)
            } catch (_: Exception) {
                null
            }
        }

    internal fun parseReverseJson(json: String): String? {
        return try {
            val root = JSONObject(json)
            val address = root.optJSONObject("address")
            if (address != null) {
                val landmark = listOf(
                    address.optString("railway"),
                    address.optString("station"),
                    address.optString("subway"),
                    address.optString("bus_stop"),
                    address.optString("amenity"),
                    address.optString("tourism"),
                    address.optString("building"),
                    address.optString("shop"),
                    address.optString("leisure"),
                    root.optString("name")
                ).firstOrNull { it.isNotBlank() && !it.all { ch -> ch.isDigit() } }

                val road = listOf(
                    address.optString("road"),
                    address.optString("pedestrian"),
                    address.optString("footway")
                ).firstOrNull { it.isNotBlank() }

                val houseNumber = address.optString("house_number").takeIf { it.isNotBlank() }

                val district = listOf(
                    address.optString("neighbourhood"),
                    address.optString("quarter"),
                    address.optString("suburb"),
                    address.optString("city_district"),
                    address.optString("residential"),
                    address.optString("village")
                ).firstOrNull { it.isNotBlank() && it != landmark && it != road }

                val city = listOf(
                    address.optString("city"),
                    address.optString("town"),
                    address.optString("state")
                ).firstOrNull { it.isNotBlank() && it != district && it != landmark && it != road }

                formatNominatimAddressFields(
                    landmark = landmark,
                    road = road,
                    houseNumber = houseNumber,
                    district = district,
                    city = city
                )?.let { return it }
            }
            root.optString("name").takeIf { it.isNotBlank() }
                ?: root.optString("display_name")
                    .split(',')
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .take(3)
                    .joinToString("، ")
                    .takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    internal fun formatNominatimAddressFields(
        landmark: String?,
        road: String?,
        houseNumber: String?,
        district: String?,
        city: String?
    ): String? {
        val streetWithNumber = when {
            !road.isNullOrBlank() && !houseNumber.isNullOrBlank() -> "$houseNumber $road"
            else -> road?.takeIf { it.isNotBlank() }
        }
        val cleanLandmark = landmark?.takeIf { it.isNotBlank() && it != road }
        val cleanDistrict = district?.takeIf { it.isNotBlank() && it != cleanLandmark && it != road }
        val cleanCity = city?.takeIf { it.isNotBlank() && it != cleanDistrict && it != cleanLandmark && it != road }

        val parts = buildList {
            if (cleanLandmark != null) add(cleanLandmark)
            if (streetWithNumber != null) add(streetWithNumber)
            if (cleanDistrict != null) add(cleanDistrict)
            if (cleanCity != null && size < 3) add(cleanCity)
        }.distinct()

        return parts.takeIf { it.isNotEmpty() }?.joinToString("، ")
    }

    companion object {
        private val PLUS_CODE_REGEX = Regex("""^[A-Z0-9]{4,8}\+[A-Z0-9]{2,4}$""", RegexOption.IGNORE_CASE)
    }
}
