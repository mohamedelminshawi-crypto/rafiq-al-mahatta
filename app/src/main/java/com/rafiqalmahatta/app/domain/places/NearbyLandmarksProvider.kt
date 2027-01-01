package com.rafiqalmahatta.app.domain.places

import com.rafiqalmahatta.app.domain.engine.AnnouncementFormatter
import com.rafiqalmahatta.app.domain.geo.GeoMath
import com.rafiqalmahatta.app.domain.model.AppLanguage
import com.rafiqalmahatta.app.domain.model.GeoPoint
import com.rafiqalmahatta.app.domain.model.PlaceCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.roundToInt

data class NearbyLandmark(
    val id: String,
    val name: String,
    val typeLabel: String,
    val latitude: Double,
    val longitude: Double,
    val distanceMeters: Double,
    val directionLabel: String,
    val priorityScore: Int = 5,
    val category: PlaceCategory = PlaceCategory.CUSTOM
)

data class NearbyLandmarksResult(
    val landmarks: List<NearbyLandmark>,
    val origin: GeoPoint,
    val accuracyMeters: Float? = null,
    val isApproximateOnly: Boolean = false,
    val resolvedAtMillis: Long = System.currentTimeMillis()
)

interface NearbyLandmarksProvider {
    suspend fun findNearbyLandmarks(
        origin: GeoPoint,
        language: AppLanguage,
        allowNetwork: Boolean = true
    ): List<NearbyLandmark>
}

/**
 * Finds prominent nearby landmarks around the user's exact GPS coordinates using:
 * 1. OpenStreetMap Overpass API (zero API key, Arabic names prioritized, rich Egyptian POI coverage:
 *    metro/train stations, mosques, churches, hospitals, pharmacies, banks, universities, schools, malls, parks).
 * 2. Automatic mirror failover across public Overpass instances.
 * 3. Instant local curated transit stations (works 100% offline!).
 */
class HybridNearbyLandmarksProvider(
    private val localSearchProvider: LocalPlaceSearchProvider = LocalPlaceSearchProvider(),
    private val isNetworkAvailable: () -> Boolean = { true }
) : NearbyLandmarksProvider {

    override suspend fun findNearbyLandmarks(
        origin: GeoPoint,
        language: AppLanguage,
        allowNetwork: Boolean
    ): List<NearbyLandmark> {
        val isArabic = AnnouncementFormatter.isArabic(language)
        val candidates = mutableListOf<NearbyLandmark>()

        // 1. Offline local transit hubs within 1.5 km
        val localStations = localSearchProvider.searchPlaces("")
        for (station in localStations) {
            val pt = GeoPoint(station.latitude, station.longitude)
            val dist = GeoMath.distanceMeters(origin, pt)
            if (dist <= 1_500.0) {
                val dir = GeoMath.cardinalDirection(GeoMath.bearingDegrees(origin, pt), isArabic)
                candidates += NearbyLandmark(
                    id = "local_${station.id}",
                    name = station.name,
                    typeLabel = if (isArabic) "محطة مواصلات" else "Transit Station",
                    latitude = station.latitude,
                    longitude = station.longitude,
                    distanceMeters = dist,
                    directionLabel = dir,
                    priorityScore = 10,
                    category = PlaceCategory.STATION
                )
            }
        }

        // 2. Live Overpass API POI lookup (start tight at 350m, widen to 750m if sparse)
        if (allowNetwork && isNetworkAvailable()) {
            val closePois = queryOverpass(origin, radiusMeters = 350, isArabic = isArabic)
            candidates += closePois
            if (closePois.size < 4) {
                candidates += queryOverpass(origin, radiusMeters = 750, isArabic = isArabic)
            }
        }

        return rankAndDeduplicate(candidates).take(8)
    }

    internal fun rankAndDeduplicate(items: List<NearbyLandmark>): List<NearbyLandmark> {
        val sorted = items.sortedWith(
            compareBy<NearbyLandmark> { (it.distanceMeters / 80.0).toInt() }
                .thenByDescending { it.priorityScore }
                .thenBy { it.distanceMeters }
        )
        val kept = mutableListOf<NearbyLandmark>()
        for (candidate in sorted) {
            val norm = ArabicTextNormalizer.normalize(candidate.name)
            val dup = kept.any { existing ->
                val sameName = ArabicTextNormalizer.normalize(existing.name) == norm
                val close = GeoMath.distanceMeters(
                    GeoPoint(existing.latitude, existing.longitude),
                    GeoPoint(candidate.latitude, candidate.longitude)
                ) < 25.0
                sameName || close
            }
            if (!dup) kept += candidate
        }
        return kept.sortedBy { it.distanceMeters }
    }

    private suspend fun queryOverpass(
        origin: GeoPoint,
        radiusMeters: Int,
        isArabic: Boolean
    ): List<NearbyLandmark> = withContext(Dispatchers.IO) {
        val lat = origin.latitude
        val lon = origin.longitude
        val query = """
            [out:json][timeout:6];
            (
              nwr(around:$radiusMeters,$lat,$lon)["railway"~"station|subway_entrance|tram_stop|halt"]["name"];
              nwr(around:$radiusMeters,$lat,$lon)["public_transport"~"station|stop_position"]["name"];
              nwr(around:$radiusMeters,$lat,$lon)["amenity"~"place_of_worship|hospital|clinic|pharmacy|bank|university|college|school|police|post_office|marketplace|fuel|cafe|restaurant|cinema|theatre"]["name"];
              nwr(around:$radiusMeters,$lat,$lon)["shop"~"mall|supermarket|department_store"]["name"];
              nwr(around:$radiusMeters,$lat,$lon)["tourism"~"museum|attraction|hotel"]["name"];
              nwr(around:$radiusMeters,$lat,$lon)["leisure"~"park|stadium|sports_centre"]["name"];
              nwr(around:$radiusMeters,$lat,$lon)["historic"]["name"];
            );
            out center 35;
        """.trimIndent()

        val encoded = URLEncoder.encode(query, "UTF-8")
        val endpoints = listOf(
            "https://overpass-api.de/api/interpreter?data=$encoded",
            "https://overpass.kumi.systems/api/interpreter?data=$encoded"
        )

        for (endpoint in endpoints) {
            val body = httpGet(endpoint) ?: continue
            val parsed = parseOverpassJson(body, origin, isArabic)
            if (parsed.isNotEmpty()) return@withContext parsed
        }
        emptyList()
    }

    private fun httpGet(urlStr: String): String? {
        return try {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5_000
                readTimeout = 6_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "RafiqAlMahattaAndroid/2.1 (Accessibility Transit Alert)")
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseOverpassJson(
        json: String,
        origin: GeoPoint,
        isArabic: Boolean
    ): List<NearbyLandmark> {
        return try {
            val root = JSONObject(json)
            val elements = root.optJSONArray("elements") ?: return emptyList()
            val out = mutableListOf<NearbyLandmark>()
            for (i in 0 until elements.length()) {
                val el = elements.optJSONObject(i) ?: continue
                val tags = el.optJSONObject("tags") ?: continue
                val lat = when {
                    el.has("lat") -> el.optDouble("lat", Double.NaN)
                    el.has("center") -> el.optJSONObject("center")?.optDouble("lat", Double.NaN) ?: Double.NaN
                    else -> Double.NaN
                }
                val lon = when {
                    el.has("lon") -> el.optDouble("lon", Double.NaN)
                    el.has("center") -> el.optJSONObject("center")?.optDouble("lon", Double.NaN) ?: Double.NaN
                    else -> Double.NaN
                }
                if (lat.isNaN() || lon.isNaN()) continue

                val name = if (isArabic) {
                    tags.optString("name:ar").trim()
                        .ifEmpty { tags.optString("name").trim() }
                        .ifEmpty { tags.optString("name:en").trim() }
                } else {
                    tags.optString("name:en").trim()
                        .ifEmpty { tags.optString("name").trim() }
                        .ifEmpty { tags.optString("name:ar").trim() }
                }
                if (name.length < 2) continue

                val (typeLabel, priority, category) = classifyLandmark(
                    railway = tags.optString("railway"),
                    publicTransport = tags.optString("public_transport"),
                    amenity = tags.optString("amenity"),
                    religion = tags.optString("religion"),
                    shop = tags.optString("shop"),
                    tourism = tags.optString("tourism"),
                    leisure = tags.optString("leisure"),
                    historic = tags.optString("historic"),
                    isArabic = isArabic
                )

                val pt = GeoPoint(lat, lon)
                val dist = GeoMath.distanceMeters(origin, pt)
                val dir = GeoMath.cardinalDirection(GeoMath.bearingDegrees(origin, pt), isArabic)

                out += NearbyLandmark(
                    id = "osm_${el.optLong("id", i.toLong())}_$i",
                    name = name,
                    typeLabel = typeLabel,
                    latitude = lat,
                    longitude = lon,
                    distanceMeters = dist,
                    directionLabel = dir,
                    priorityScore = priority,
                    category = category
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    internal fun classifyLandmark(
        railway: String,
        publicTransport: String,
        amenity: String,
        religion: String,
        shop: String,
        tourism: String,
        leisure: String,
        historic: String,
        isArabic: Boolean
    ): Triple<String, Int, PlaceCategory> {
        return when {
            railway.isNotBlank() || publicTransport.isNotBlank() ->
                Triple(if (isArabic) "محطة مواصلات" else "Transit Station", 10, PlaceCategory.STATION)
            amenity == "hospital" ->
                Triple(if (isArabic) "مستشفى" else "Hospital", 9, PlaceCategory.CUSTOM)
            amenity == "place_of_worship" -> {
                val label = when {
                    religion.equals("muslim", ignoreCase = true) -> if (isArabic) "مسجد" else "Mosque"
                    religion.equals("christian", ignoreCase = true) -> if (isArabic) "كنيسة" else "Church"
                    else -> if (isArabic) "دار عبادة" else "Place of Worship"
                }
                Triple(label, 9, PlaceCategory.CUSTOM)
            }
            amenity == "university" || amenity == "college" ->
                Triple(if (isArabic) "جامعة" else "University", 9, PlaceCategory.CUSTOM)
            shop == "mall" || shop == "department_store" ->
                Triple(if (isArabic) "مول تجاري" else "Shopping Mall", 8, PlaceCategory.CUSTOM)
            amenity == "school" ->
                Triple(if (isArabic) "مدرسة" else "School", 8, PlaceCategory.CUSTOM)
            amenity == "pharmacy" ->
                Triple(if (isArabic) "صيدلية" else "Pharmacy", 8, PlaceCategory.CUSTOM)
            amenity == "bank" ->
                Triple(if (isArabic) "بنك" else "Bank", 8, PlaceCategory.CUSTOM)
            amenity == "clinic" ->
                Triple(if (isArabic) "عيادة" else "Clinic", 7, PlaceCategory.CUSTOM)
            amenity == "police" ->
                Triple(if (isArabic) "قسم شرطة" else "Police Station", 8, PlaceCategory.CUSTOM)
            amenity == "post_office" ->
                Triple(if (isArabic) "مكتب بريد" else "Post Office", 7, PlaceCategory.CUSTOM)
            amenity == "marketplace" ->
                Triple(if (isArabic) "سوق" else "Market", 8, PlaceCategory.CUSTOM)
            amenity == "fuel" ->
                Triple(if (isArabic) "محطة وقود" else "Gas Station", 7, PlaceCategory.CUSTOM)
            shop == "supermarket" ->
                Triple(if (isArabic) "سوبر ماركت" else "Supermarket", 7, PlaceCategory.CUSTOM)
            tourism == "museum" || historic.isNotBlank() ->
                Triple(if (isArabic) "معلم تاريخي" else "Historic Landmark", 9, PlaceCategory.CUSTOM)
            tourism == "hotel" ->
                Triple(if (isArabic) "فندق" else "Hotel", 7, PlaceCategory.CUSTOM)
            leisure == "park" || leisure == "stadium" || leisure == "sports_centre" ->
                Triple(if (isArabic) "نادي / حديقة" else "Park / Club", 8, PlaceCategory.CUSTOM)
            amenity == "restaurant" || amenity == "cafe" ->
                Triple(if (isArabic) "مطعم / كافيه" else "Restaurant / Cafe", 5, PlaceCategory.CUSTOM)
            else ->
                Triple(if (isArabic) "معلم قريب" else "Nearby Landmark", 6, PlaceCategory.CUSTOM)
        }
    }

    companion object {
        fun formatSpokenSummary(
            landmarks: List<NearbyLandmark>,
            language: AppLanguage
        ): String {
            val isArabic = AnnouncementFormatter.isArabic(language)
            if (landmarks.isEmpty()) {
                return if (isArabic) {
                    "لم يتم العثور على معالم بارزة مسجلة قريبة جداً من موقعك الحالي."
                } else {
                    "No prominent landmarks were found right next to your current location."
                }
            }
            val top = landmarks.take(5)
            val lines = top.map { lm ->
                val distRounded = (lm.distanceMeters / 10.0).roundToInt() * 10
                val distText = if (distRounded < 20) {
                    if (isArabic) "بجوارك مباشرة" else "right next to you"
                } else {
                    AnnouncementFormatter.formatDistance(distRounded.toDouble(), language)
                }
                val includeType = !ArabicTextNormalizer.normalize(lm.name)
                    .contains(ArabicTextNormalizer.normalize(lm.typeLabel.substringBefore(" /")))
                val label = if (includeType) "${lm.typeLabel} ${lm.name}" else lm.name
                if (isArabic) {
                    if (distRounded < 20) "$label، $distText"
                    else "$label، على بُعد $distText باتجاه ${lm.directionLabel}"
                } else {
                    if (distRounded < 20) "$label, $distText"
                    else "$label, $distText to the ${lm.directionLabel}"
                }
            }
            return if (isArabic) {
                "أبرز المعالم القريبة منك الآن: ${lines.joinToString(". ")}."
            } else {
                "Top landmarks near you: ${lines.joinToString(". ")}."
            }
        }
    }
}
