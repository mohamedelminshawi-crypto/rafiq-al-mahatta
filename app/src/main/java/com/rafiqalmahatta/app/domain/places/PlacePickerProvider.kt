package com.rafiqalmahatta.app.domain.places

import com.rafiqalmahatta.app.domain.geo.GeoMath
import com.rafiqalmahatta.app.domain.model.GeoPoint
import com.rafiqalmahatta.app.domain.model.PlaceCategory
import com.rafiqalmahatta.app.domain.model.PlaceSearchResult
import com.rafiqalmahatta.app.domain.model.PlaceSearchSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Abstract place search & map-picker provider.
 */
interface PlacePickerProvider {
    suspend fun searchPlaces(query: String): List<PlaceSearchResult>
}

/**
 * Normalizes Arabic & Latin text so voice recognition and everyday Arabic spelling variations
 * (أ/إ/آ -> ا، ة -> ه، ى -> ي، tashkeel removal) match reliably.
 */
object ArabicTextNormalizer {
    private val diacriticsRegex = Regex("[\u064B-\u065F\u0670\u0640]")

    fun normalize(input: String): String {
        return input
            .trim()
            .lowercase()
            .replace(diacriticsRegex, "")
            .replace('أ', 'ا')
            .replace('إ', 'ا')
            .replace('آ', 'ا')
            .replace('ة', 'ه')
            .replace('ى', 'ي')
            .replace('ؤ', 'و')
            .replace('ئ', 'ي')
            .replace(Regex("\\s+"), " ")
    }

    /**
     * Extracts coordinates from pasted/shared map links (Google Maps, geo:, OpenStreetMap, Apple Maps, Waze).
     */
    fun extractCoordsFromMapsUrl(input: String): GeoPoint? = MapLinkResolver.extractCoordinates(input)
}

/**
 * Local offline-first place search provider with curated Egyptian transit hubs + coordinate/Maps URL parsing.
 */
class LocalPlaceSearchProvider : PlacePickerProvider {

    private val curatedPlaces = listOf(
        PlaceSearchResult("cairo_helwan", "محطة مترو حلوان", "Helwan Metro Station — Line 1, Cairo", 29.8490, 31.3342, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("cairo_maadi", "محطة مترو المعادي", "Maadi Metro Station — Line 1, Cairo", 29.9602, 31.2577, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("cairo_dar_salam", "محطة مترو دار السلام", "Dar El-Salam Metro Station — Line 1", 29.9819, 31.2422, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("cairo_sayeda", "محطة مترو السيدة زينب", "Sayeda Zeinab Metro Station — Line 1", 30.0292, 31.2354, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("cairo_sadat", "محطة مترو السادات (التحرير)", "Sadat Metro Station — Tahrir Square, Line 1 & 2", 30.0444, 31.2357, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("cairo_shohadaa", "محطة مترو الشهداء (رمسيس)", "Al-Shohadaa Metro & Ramses Railway Station — Line 1 & 2", 30.0619, 31.2461, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("cairo_ghamra", "محطة مترو غمرة", "Ghamra Metro Station — Line 1", 30.0689, 31.2647, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("cairo_demerdash", "محطة مترو الدمرداش", "El-Demerdash Metro & Hospital — Line 1", 30.0772, 31.2778, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("cairo_hadayek_kobba", "محطة مترو حدائق القبة", "Hadayek El-Kobba Metro Station — Line 1", 30.0978, 31.3040, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("cairo_marg", "محطة مترو المرج الجديدة", "New El-Marg Metro Station — Line 1", 30.1635, 31.3384, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("cairo_shubra", "محطة مترو شبرا الخيمة", "Shubra El-Kheima Metro Station — Line 2", 30.1225, 31.2446, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("cairo_attaba", "محطة مترو العتبة", "Attaba Metro Station — Line 2 & 3, Cairo", 30.0524, 31.2468, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("cairo_opera", "محطة مترو الأوبرا", "Opera Metro Station — Zamalek, Line 2", 30.0420, 31.2252, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("cairo_dokki", "محطة مترو الدقي", "Dokki Metro Station — Giza, Line 2", 30.0384, 31.2121, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("cairo_bohooth", "محطة مترو البحوث", "El-Bohooth Metro Station — Giza, Line 2", 30.0358, 31.2002, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("cairo_university", "محطة جامعة القاهرة", "Cairo University Metro Station — Line 2 & 3", 30.0261, 31.2011, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("cairo_giza", "محطة الجيزة", "Giza Railway & Metro Station — Line 2", 30.0106, 31.2070, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("cairo_moneeb", "محطة مترو المنيب", "El-Moneeb Metro Station — Line 2, Giza", 29.9813, 31.2121, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("cairo_abbassia", "محطة مترو العباسية", "Abbassia Metro Station — Line 3", 30.0697, 31.2809, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("cairo_stadium", "محطة مترو الاستاد (مدينة نصر)", "Cairo Stadium Metro Station — Nasr City, Line 3", 30.0729, 31.3171, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("cairo_heliopolis", "محطة مترو هليوبوليس", "Heliopolis Square Metro Station — Line 3", 30.1082, 31.3382, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("cairo_adly_mansour", "محطة عدلي منصور التبادلية", "Adly Mansour Central Hub — Metro Line 3 & LRT", 30.1469, 31.4212, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("cairo_kit_kat", "محطة مترو الكيت كات", "Kit Kat Metro Station — Line 3", 30.0666, 31.2131, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("cairo_airport", "مطار القاهرة الدولي", "Cairo International Airport", 30.1219, 31.4056, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("cairo_new_cairo", "التجمع الخامس — شارع التسعين", "Fifth Settlement, New Cairo", 30.0176, 31.4342, PlaceCategory.CUSTOM, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("cairo_october", "مدينة 6 أكتوبر — ميدان الحصري", "6th of October City — Al-Hosary Square", 29.9723, 30.9437, PlaceCategory.CUSTOM, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("alex_misr", "محطة مصر بالإسكندرية", "Misr Railway Station, Alexandria", 31.1927, 29.9056, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("alex_sidi_gaber", "محطة سيدي جابر بالإسكندرية", "Sidi Gaber Railway Station, Alexandria", 31.2194, 29.9422, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("tanta_station", "محطة قطار طنطا", "Tanta Railway Station, Gharbia", 30.7825, 30.9994, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("mansoura_station", "محطة قطار المنصورة", "Mansoura Railway Station, Dakahlia", 31.0456, 31.3853, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("luxor_station", "محطة قطار الأقصر", "Luxor Railway Station", 25.6969, 32.6462, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION),
        PlaceSearchResult("aswan_station", "محطة قطار أسوان", "Aswan Railway Station", 24.0977, 32.9001, PlaceCategory.STATION, false, PlaceSearchSource.LOCAL_STATION)
    )

    override suspend fun searchPlaces(query: String): List<PlaceSearchResult> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return curatedPlaces

        val results = mutableListOf<PlaceSearchResult>()

        val parsedLink = MapLinkResolver.parseDirect(trimmed)
        val directPoint = parsedLink.point
        if (directPoint != null) {
            val coordsText = "${String.format("%.4f", directPoint.latitude)}, ${String.format("%.4f", directPoint.longitude)}"
            val displayName = parsedLink.label ?: "موقع محدد ($coordsText)"
            val subtitle = if (parsedLink.isLinkOrGeo) {
                "من رابط موقع ($coordsText) • From map link"
            } else {
                "إحداثيات مباشرة ($coordsText) • Coordinates"
            }
            results += PlaceSearchResult(
                id = "coord_${directPoint.latitude}_${directPoint.longitude}",
                name = displayName,
                subtitle = subtitle,
                latitude = directPoint.latitude,
                longitude = directPoint.longitude,
                category = PlaceCategory.CUSTOM,
                isFromOnlineSearch = false,
                source = if (parsedLink.isLinkOrGeo) PlaceSearchSource.GOOGLE_MAPS else PlaceSearchSource.COORDINATES
            )
        }

        val effectiveTextQuery = parsedLink.searchQueryFallback ?: trimmed
        val normalizedQuery = ArabicTextNormalizer.normalize(effectiveTextQuery)
        val queryTokens = normalizedQuery.split(" ").filter { it.isNotBlank() }

        results += curatedPlaces.filter { place ->
            val searchable = ArabicTextNormalizer.normalize("${place.name} ${place.subtitle}")
            searchable.contains(normalizedQuery) ||
                (queryTokens.size > 1 && queryTokens.all { token -> searchable.contains(token) })
        }

        return results
    }
}

/**
 * Multi-source high-recall place search combining:
 * 1. Map link & shortened URL resolution (Google Maps, maps.app.goo.gl, geo:, OpenStreetMap, Apple Maps, Waze)
 * 2. Android native Google Geocoder (Google Maps backend — FREE, zero API key!)
 * 3. Google Places Text Search API (automatically active if `ROUTING_API_KEY` is configured)
 * 4. Photon by Komoot (fuzzy street, neighborhood & POI autocomplete biased to Egypt — FREE!)
 * 5. OpenStreetMap Nominatim (structured street/district lookup — FREE!)
 * 6. Instant local Egyptian transit hubs + coordinate parsing.
 */
class HybridPlaceSearchProvider(
    private val localProvider: LocalPlaceSearchProvider = LocalPlaceSearchProvider(),
    private val googleGeocoderSearch: suspend (String) -> List<PlaceSearchResult> = { emptyList() },
    private val googlePlacesApiKey: String = "",
    private val isNetworkAvailable: () -> Boolean = { true },
    private val enableRemoteSearch: Boolean = true,
    private val reverseGeocodePoint: (suspend (GeoPoint) -> String?)? = null,
    private val linkHttpResolver: (suspend (String) -> ResolvedHttpLink?)? = null
) : PlacePickerProvider {

    override suspend fun searchPlaces(query: String): List<PlaceSearchResult> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return localProvider.searchPlaces(trimmed)

        val onlineAllowed = enableRemoteSearch && isNetworkAvailable()

        // 1. If the user pasted/shared a map link or geo: URI, resolve redirects & extract exact coordinates/label first
        if (MapLinkResolver.looksLikeLinkOrGeo(trimmed)) {
            val parsed = if (linkHttpResolver != null) {
                MapLinkResolver.resolve(
                    rawInput = trimmed,
                    allowNetwork = onlineAllowed,
                    httpResolver = linkHttpResolver
                )
            } else {
                MapLinkResolver.resolve(
                    rawInput = trimmed,
                    allowNetwork = onlineAllowed
                )
            }

            if (parsed.point != null) {
                val pt = parsed.point
                val coordsText = "${String.format("%.4f", pt.latitude)}, ${String.format("%.4f", pt.longitude)}"
                val reverseAddress = if (onlineAllowed && reverseGeocodePoint != null) {
                    runCatching { reverseGeocodePoint?.invoke(pt) }.getOrNull()?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
                val title = parsed.label ?: reverseAddress ?: "موقع من الرابط ($coordsText)"
                val subtitle = buildList {
                    if (reverseAddress != null && reverseAddress != title) add(reverseAddress)
                    add("من رابط خريطة ($coordsText)")
                }.joinToString(" • ")

                val linkResult = PlaceSearchResult(
                    id = "link_${pt.latitude}_${pt.longitude}",
                    name = title,
                    subtitle = subtitle,
                    latitude = pt.latitude,
                    longitude = pt.longitude,
                    category = PlaceCategory.CUSTOM,
                    isFromOnlineSearch = onlineAllowed,
                    source = PlaceSearchSource.GOOGLE_MAPS
                )
                return listOf(linkResult)
            }

            // Link resolved to a place name query without direct coordinates -> run normal search on the extracted name
            val fallbackQuery = parsed.searchQueryFallback
            if (!fallbackQuery.isNullOrBlank()) {
                return runTextSearch(fallbackQuery, onlineAllowed)
            }
            return emptyList()
        }

        val directPoint = GeoMath.parseCoordinates(trimmed)
        if (directPoint != null) {
            val localCoords = localProvider.searchPlaces(trimmed)
            if (onlineAllowed && reverseGeocodePoint != null) {
                val addr = runCatching { reverseGeocodePoint?.invoke(directPoint) }.getOrNull()
                if (!addr.isNullOrBlank() && localCoords.isNotEmpty()) {
                    return listOf(
                        localCoords.first().copy(
                            name = addr,
                            subtitle = "إحداثيات (${String.format("%.4f", directPoint.latitude)}, ${String.format("%.4f", directPoint.longitude)})"
                        )
                    ) + localCoords.drop(1)
                }
            }
            return localCoords
        }

        return runTextSearch(trimmed, onlineAllowed)
    }

    private suspend fun runTextSearch(query: String, onlineAllowed: Boolean): List<PlaceSearchResult> {
        val localResults = localProvider.searchPlaces(query)
        if (!onlineAllowed || query.length < 2) {
            return localResults
        }

        return coroutineScope {
            val googleNativeDeferred = async {
                runCatching { googleGeocoderSearch(query) }.getOrDefault(emptyList())
            }
            val googlePlacesDeferred = async {
                if (googlePlacesApiKey.isNotBlank()) {
                    queryGooglePlacesTextSearch(query, googlePlacesApiKey)
                } else {
                    emptyList()
                }
            }
            val photonDeferred = async { queryPhotonAutocomplete(query) }
            val nominatimDeferred = async { queryNominatim(query) }

            val googlePlaces = googlePlacesDeferred.await()
            val googleNative = googleNativeDeferred.await()
            val photon = photonDeferred.await()
            val nominatim = nominatimDeferred.await()

            // Prioritize Google Maps results first, then local transit hubs, then fuzzy Photon & Nominatim streets
            val combined = googlePlaces + googleNative + localResults + photon + nominatim
            deduplicateResults(combined).take(25)
        }
    }

    internal fun deduplicateResults(items: List<PlaceSearchResult>): List<PlaceSearchResult> {
        val kept = mutableListOf<PlaceSearchResult>()
        for (candidate in items) {
            val normName = ArabicTextNormalizer.normalize(candidate.name)
            val isDuplicate = kept.any { existing ->
                val sameName = ArabicTextNormalizer.normalize(existing.name) == normName
                val dist = GeoMath.distanceMeters(
                    GeoPoint(existing.latitude, existing.longitude),
                    GeoPoint(candidate.latitude, candidate.longitude)
                )
                (sameName && dist < 400.0) || dist < 45.0
            }
            if (!isDuplicate) {
                kept += candidate
            }
        }
        return kept
    }

    private suspend fun queryGooglePlacesTextSearch(
        query: String,
        apiKey: String
    ): List<PlaceSearchResult> = withContext(Dispatchers.IO) {
        try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "https://maps.googleapis.com/maps/api/place/textsearch/json" +
                "?query=$encoded&language=ar&region=eg&location=30.0444,31.2357&radius=50000&key=$apiKey"
            val body = httpGet(url) ?: return@withContext emptyList()
            parseGooglePlacesJson(body)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private suspend fun queryPhotonAutocomplete(query: String): List<PlaceSearchResult> =
        withContext(Dispatchers.IO) {
            try {
                val encoded = URLEncoder.encode(query, "UTF-8")
                // Biased toward Egypt/Cairo with fuzzy prefix matching for streets, districts, POIs
                val url = "https://photon.komoot.io/api/?q=$encoded&lat=30.0444&lon=31.2357&limit=12"
                val body = httpGet(url) ?: return@withContext emptyList()
                parsePhotonGeoJson(body)
            } catch (_: Exception) {
                emptyList()
            }
        }

    private suspend fun queryNominatim(query: String): List<PlaceSearchResult> =
        withContext(Dispatchers.IO) {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val egyptBody = httpGet(
                "https://nominatim.openstreetmap.org/search?format=json&addressdetails=1&limit=10&countrycodes=eg&accept-language=ar,en&q=$encoded"
            )
            val egypt = egyptBody?.let { parseNominatimJson(it) }.orEmpty()
            if (egypt.isNotEmpty()) return@withContext egypt

            val globalBody = httpGet(
                "https://nominatim.openstreetmap.org/search?format=json&addressdetails=1&limit=8&accept-language=ar,en&q=$encoded"
            )
            globalBody?.let { parseNominatimJson(it) }.orEmpty()
        }

    private fun httpGet(urlString: String): String? {
        return try {
            val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                connectTimeout = 4_000
                readTimeout = 4_500
                requestMethod = "GET"
                setRequestProperty("User-Agent", "RafiqAlMahattaAndroid/1.1 (Accessibility Transit Alert)")
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            null
        }
    }

    internal fun parseGooglePlacesJson(json: String): List<PlaceSearchResult> {
        return try {
            val root = JSONObject(json)
            val resultsArray = root.optJSONArray("results") ?: return emptyList()
            val out = mutableListOf<PlaceSearchResult>()
            for (i in 0 until resultsArray.length()) {
                val obj = resultsArray.getJSONObject(i)
                val name = obj.optString("name").trim()
                val address = obj.optString("formatted_address").trim()
                val loc = obj.optJSONObject("geometry")?.optJSONObject("location") ?: continue
                val lat = loc.optDouble("lat", Double.NaN)
                val lng = loc.optDouble("lng", Double.NaN)
                if (name.isEmpty() || lat.isNaN() || lng.isNaN()) continue
                out += PlaceSearchResult(
                    id = "gplace_${obj.optString("place_id", i.toString())}",
                    name = name,
                    subtitle = address,
                    latitude = lat,
                    longitude = lng,
                    category = PlaceCategory.CUSTOM,
                    isFromOnlineSearch = true,
                    source = PlaceSearchSource.GOOGLE_MAPS
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    internal fun parsePhotonGeoJson(json: String): List<PlaceSearchResult> {
        return try {
            val root = JSONObject(json)
            val features = root.optJSONArray("features") ?: return emptyList()
            val out = mutableListOf<PlaceSearchResult>()
            for (i in 0 until features.length()) {
                val feat = features.getJSONObject(i)
                val coords = feat.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
                if (coords.length() < 2) continue
                val lon = coords.optDouble(0, Double.NaN)
                val lat = coords.optDouble(1, Double.NaN)
                if (lat.isNaN() || lon.isNaN()) continue

                val props = feat.optJSONObject("properties") ?: continue
                val name = props.optString("name").trim()
                    .ifEmpty { props.optString("street").trim() }
                    .ifEmpty { props.optString("district").trim() }
                if (name.isEmpty()) continue

                val subtitleParts = listOf(
                    props.optString("street"),
                    props.optString("district"),
                    props.optString("city"),
                    props.optString("state"),
                    props.optString("country")
                ).map { it.trim() }.filter { it.isNotBlank() && it != name }.distinct()

                val osmValue = props.optString("osm_value").lowercase()
                val category = if (osmValue.contains("station") || osmValue.contains("subway") || osmValue.contains("bus")) {
                    PlaceCategory.STATION
                } else {
                    PlaceCategory.CUSTOM
                }

                out += PlaceSearchResult(
                    id = "photon_${props.optString("osm_id", i.toString())}_$i",
                    name = name,
                    subtitle = subtitleParts.joinToString("، "),
                    latitude = lat,
                    longitude = lon,
                    category = category,
                    isFromOnlineSearch = true,
                    source = PlaceSearchSource.STREET_MAP
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    internal fun parseNominatimJson(json: String): List<PlaceSearchResult> {
        return try {
            val array = JSONArray(json)
            val results = mutableListOf<PlaceSearchResult>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val lat = obj.optString("lat").toDoubleOrNull() ?: continue
                val lon = obj.optString("lon").toDoubleOrNull() ?: continue
                val displayName = obj.optString("display_name").trim()
                val shortName = obj.optString("name").trim().ifEmpty {
                    displayName.substringBefore(",").trim()
                }
                if (shortName.isEmpty()) continue
                val subtitle = displayName
                    .removePrefix(shortName)
                    .trimStart(',', '،', ' ')
                    .take(120)
                val placeType = obj.optString("type").lowercase()
                val category = if (placeType.contains("station") || placeType.contains("subway") || placeType.contains("bus") || placeType.contains("halt")) {
                    PlaceCategory.STATION
                } else {
                    PlaceCategory.CUSTOM
                }
                results += PlaceSearchResult(
                    id = "osm_${obj.optString("place_id", i.toString())}",
                    name = shortName,
                    subtitle = subtitle,
                    latitude = lat,
                    longitude = lon,
                    category = category,
                    isFromOnlineSearch = true,
                    source = PlaceSearchSource.STREET_MAP
                )
            }
            results
        } catch (_: Exception) {
            emptyList()
        }
    }
}
