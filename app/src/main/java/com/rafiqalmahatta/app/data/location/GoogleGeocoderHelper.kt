package com.rafiqalmahatta.app.data.location

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import com.rafiqalmahatta.app.domain.model.GeoPoint
import com.rafiqalmahatta.app.domain.model.PlaceCategory
import com.rafiqalmahatta.app.domain.model.PlaceSearchResult
import com.rafiqalmahatta.app.domain.model.PlaceSearchSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Wraps Android's native [Geocoder] (backed by Google Maps / Google Play Services on Android
 * devices with zero API key needed) for accurate Arabic/English street, district, and landmark
 * forward search & reverse geocoding.
 */
class AndroidGoogleGeocoderHelper(context: Context) {

    private val appContext = context.applicationContext

    suspend fun searchAddresses(
        query: String,
        preferArabic: Boolean = true
    ): List<PlaceSearchResult> {
        if (!Geocoder.isPresent()) return emptyList()
        val trimmed = query.trim()
        if (trimmed.length < 2) return emptyList()

        val locale = if (preferArabic) Locale("ar", "EG") else Locale.US
        val geocoder = Geocoder(appContext, locale)

        // 1. Egypt-bounded Google Geocoder query for fast, accurate street/district results
        val egyptBounded = queryBoundedEgypt(geocoder, trimmed, maxResults = 10)

        // 2. If few results and user didn't explicitly append Egypt, enrich with ", مصر"
        val enriched = if (egyptBounded.size < 4 && !trimmed.contains("مصر") && !trimmed.lowercase().contains("egypt")) {
            val extra = queryBoundedEgypt(geocoder, "$trimmed, مصر", maxResults = 8)
            egyptBounded + extra
        } else {
            egyptBounded
        }

        // 3. Global fallback if still empty
        val rawAddresses = if (enriched.isEmpty()) {
            queryUnbounded(geocoder, trimmed, maxResults = 8)
        } else {
            enriched
        }

        return rawAddresses.mapIndexedNotNull { index, addr ->
            addressToSearchResult(addr, index)
        }
    }

    suspend fun reverseGeocode(
        point: GeoPoint,
        preferArabic: Boolean = true
    ): String? {
        if (!Geocoder.isPresent()) return null
        val locale = if (preferArabic) Locale("ar", "EG") else Locale.US
        val geocoder = Geocoder(appContext, locale)
        val addresses = fetchReverseAddresses(geocoder, point, maxResults = 5)
        if (addresses.isEmpty()) return null
        val best = addresses.maxByOrNull { scoreAddressSpecificity(it) } ?: addresses.first()
        return formatReadableAddress(best)
    }

    private suspend fun queryBoundedEgypt(
        geocoder: Geocoder,
        query: String,
        maxResults: Int
    ): List<Address> = withContext(Dispatchers.IO) {
        withTimeoutOrNull(4_000L) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    runCatching {
                        geocoder.getFromLocationName(
                            query,
                            maxResults,
                            EGYPT_LOWER_LEFT_LAT,
                            EGYPT_LOWER_LEFT_LNG,
                            EGYPT_UPPER_RIGHT_LAT,
                            EGYPT_UPPER_RIGHT_LNG,
                            object : Geocoder.GeocodeListener {
                                override fun onGeocode(addresses: MutableList<Address>) {
                                    if (cont.isActive) cont.resume(addresses)
                                }

                                override fun onError(errorMessage: String?) {
                                    if (cont.isActive) cont.resume(emptyList())
                                }
                            }
                        )
                    }.onFailure {
                        if (cont.isActive) cont.resume(emptyList())
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                runCatching {
                    geocoder.getFromLocationName(
                        query,
                        maxResults,
                        EGYPT_LOWER_LEFT_LAT,
                        EGYPT_LOWER_LEFT_LNG,
                        EGYPT_UPPER_RIGHT_LAT,
                        EGYPT_UPPER_RIGHT_LNG
                    ).orEmpty()
                }.getOrDefault(emptyList())
            }
        } ?: emptyList()
    }

    private suspend fun queryUnbounded(
        geocoder: Geocoder,
        query: String,
        maxResults: Int
    ): List<Address> = withContext(Dispatchers.IO) {
        withTimeoutOrNull(3_500L) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    runCatching {
                        geocoder.getFromLocationName(
                            query,
                            maxResults,
                            object : Geocoder.GeocodeListener {
                                override fun onGeocode(addresses: MutableList<Address>) {
                                    if (cont.isActive) cont.resume(addresses)
                                }

                                override fun onError(errorMessage: String?) {
                                    if (cont.isActive) cont.resume(emptyList())
                                }
                            }
                        )
                    }.onFailure {
                        if (cont.isActive) cont.resume(emptyList())
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                runCatching { geocoder.getFromLocationName(query, maxResults).orEmpty() }
                    .getOrDefault(emptyList())
            }
        } ?: emptyList()
    }

    private suspend fun fetchReverseAddresses(
        geocoder: Geocoder,
        point: GeoPoint,
        maxResults: Int
    ): List<Address> = withContext(Dispatchers.IO) {
        withTimeoutOrNull(4_000L) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    runCatching {
                        geocoder.getFromLocation(
                            point.latitude,
                            point.longitude,
                            maxResults,
                            object : Geocoder.GeocodeListener {
                                override fun onGeocode(addresses: MutableList<Address>) {
                                    if (cont.isActive) cont.resume(addresses)
                                }

                                override fun onError(errorMessage: String?) {
                                    if (cont.isActive) cont.resume(emptyList())
                                }
                            }
                        )
                    }.onFailure {
                        if (cont.isActive) cont.resume(emptyList())
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                runCatching {
                    geocoder.getFromLocation(point.latitude, point.longitude, maxResults).orEmpty()
                }.getOrDefault(emptyList())
            }
        } ?: emptyList()
    }

    private fun addressToSearchResult(addr: Address, index: Int): PlaceSearchResult? {
        if (!addr.hasLatitude() || !addr.hasLongitude()) return null
        val fullLine = (0..addr.maxAddressLineIndex)
            .mapNotNull { addr.getAddressLine(it)?.trim() }
            .filter { it.isNotBlank() }
            .joinToString("، ")

        val primaryTitle = listOfNotNull(
            addr.featureName?.takeIf { it.isNotBlank() && !it.all { ch -> ch.isDigit() } },
            addr.thoroughfare?.takeIf { it.isNotBlank() },
            addr.subLocality?.takeIf { it.isNotBlank() },
            addr.locality?.takeIf { it.isNotBlank() },
            fullLine.substringBefore("،").substringBefore(",").takeIf { it.isNotBlank() }
        ).firstOrNull() ?: return null

        val subtitleParts = listOfNotNull(
            addr.thoroughfare?.takeIf { it.isNotBlank() && it != primaryTitle },
            addr.subLocality?.takeIf { it.isNotBlank() && it != primaryTitle },
            addr.locality?.takeIf { it.isNotBlank() && it != primaryTitle },
            addr.adminArea?.takeIf { it.isNotBlank() && it != primaryTitle }
        ).distinct()

        val subtitle = subtitleParts.joinToString("، ").ifBlank {
            fullLine.removePrefix(primaryTitle).trimStart('،', ',', ' ')
        }

        val lower = "$primaryTitle $subtitle".lowercase()
        val category = if (lower.contains("محطة") || lower.contains("مترو") || lower.contains("station") || lower.contains("metro")) {
            PlaceCategory.STATION
        } else {
            PlaceCategory.CUSTOM
        }

        return PlaceSearchResult(
            id = "ggeo_${index}_${addr.latitude}_${addr.longitude}",
            name = primaryTitle,
            subtitle = subtitle,
            latitude = addr.latitude,
            longitude = addr.longitude,
            category = category,
            isFromOnlineSearch = true,
            source = PlaceSearchSource.GOOGLE_MAPS
        )
    }

    private fun scoreAddressSpecificity(addr: Address): Int {
        var score = 0
        val street = cleanComponent(addr.thoroughfare)
        val feature = cleanComponent(addr.featureName)
        val subLocality = cleanComponent(addr.subLocality)
        val locality = cleanComponent(addr.locality) ?: cleanComponent(addr.subAdminArea)

        if (street != null) score += 5
        if (feature != null && !feature.all { it.isDigit() } && feature != street) score += 3
        if (subLocality != null) score += 3
        if (locality != null) score += 1
        return score
    }

    private fun formatReadableAddress(addr: Address): String? {
        val street = cleanComponent(addr.thoroughfare)
        val houseNumber = addr.subThoroughfare?.trim()?.takeIf { it.isNotBlank() && !isPlusCode(it) }
        val streetLine = when {
            street != null && houseNumber != null -> "$houseNumber $street"
            else -> street
        }
        val feature = cleanComponent(addr.featureName)?.takeIf {
            !it.all { ch -> ch.isDigit() } && it != street && it != houseNumber
        }
        val area = cleanComponent(addr.subLocality)
            ?: cleanComponent(addr.subAdminArea)
        val city = cleanComponent(addr.locality)
            ?: cleanComponent(addr.adminArea)

        val parts = buildList {
            if (feature != null && streetLine != null) {
                add(feature)
                add(streetLine)
            } else {
                (streetLine ?: feature)?.let { add(it) }
            }
            if (area != null && area != feature && area != street) add(area)
            if (city != null && city != area && size < 3) add(city)
        }.distinct()

        if (parts.isNotEmpty()) {
            return parts.joinToString("، ")
        }

        // Fallback to addressLine(0) with Plus Codes stripped out
        val rawLine = addr.getAddressLine(0)?.trim().orEmpty()
        if (rawLine.isNotBlank()) {
            val cleanedParts = rawLine.split(',', '،')
                .map { it.trim() }
                .filter { it.isNotBlank() && !isPlusCode(it) && !it.all { ch -> ch.isDigit() } }
                .take(3)
            if (cleanedParts.isNotEmpty()) return cleanedParts.joinToString("، ")
        }
        return null
    }

    private fun cleanComponent(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return null
        if (isPlusCode(trimmed)) return null
        return trimmed
    }

    private fun isPlusCode(text: String): Boolean {
        val firstToken = text.trim().substringBefore(' ')
        return PLUS_CODE_REGEX.matches(firstToken) || PLUS_CODE_REGEX.matches(text.trim())
    }

    companion object {
        // Geographic bounding box covering Egypt
        private const val EGYPT_LOWER_LEFT_LAT = 22.0
        private const val EGYPT_LOWER_LEFT_LNG = 24.7
        private const val EGYPT_UPPER_RIGHT_LAT = 31.7
        private const val EGYPT_UPPER_RIGHT_LNG = 36.9
        private val PLUS_CODE_REGEX = Regex("""^[A-Z0-9]{4,8}\+[A-Z0-9]{2,4}$""", RegexOption.IGNORE_CASE)
    }
}
