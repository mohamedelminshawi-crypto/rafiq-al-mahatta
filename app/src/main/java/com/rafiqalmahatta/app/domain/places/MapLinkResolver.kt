package com.rafiqalmahatta.app.domain.places

import com.rafiqalmahatta.app.domain.geo.GeoMath
import com.rafiqalmahatta.app.domain.model.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

data class ParsedMapLink(
    val point: GeoPoint? = null,
    val label: String? = null,
    val searchQueryFallback: String? = null,
    val isLinkOrGeo: Boolean = false,
    val originalUrl: String? = null
)

data class ResolvedHttpLink(
    val visitedUrls: List<String> = emptyList(),
    val finalUrl: String? = null,
    val bodySnippet: String? = null
)

/**
 * Parses and resolves map/location links shared or pasted into Rafiq Al-Mahatta:
 * - Google Maps full & shortened links (maps.app.goo.gl, goo.gl/maps, google.com/maps, maps.google.com, g.co/kgs)
 * - Android geo: URIs (geo:lat,lng, geo:0,0?q=lat,lng(Label), geo:0,0?q=Street+Name)
 * - OpenStreetMap (openstreetmap.org/?mlat=&mlon=, #map=zoom/lat/lng, osm.org/go/...)
 * - Apple Maps (maps.apple.com/?ll=...) & Waze (waze.com/ul?ll=...)
 * - Multi-line share payloads from Google Maps / WhatsApp ("محطة رمسيس\nhttps://maps.app.goo.gl/...")
 */
object MapLinkResolver {

    private val urlRegex = Regex("""https?://[^\s<>"'()]+""", RegexOption.IGNORE_CASE)
    private val bareMapDomainRegex = Regex(
        """(?i)\b((?:maps\.app\.goo\.gl|goo\.gl/maps|g\.co/(?:kgs|maps)|maps\.google\.[a-z.]+|www\.google\.[a-z.]+/maps|maps\.apple\.com|www\.openstreetmap\.org|openstreetmap\.org|osm\.org|waze\.com/ul)[^\s<>"'()]*)"""
    )
    private val geoUriRegex = Regex("""geo:[^\s]+""", RegexOption.IGNORE_CASE)

    private val pinDataRegex = Regex("""!3d(-?\d+\.\d+)!4d(-?\d+\.\d+)""")
    private val geoCoordsRegex = Regex("""(?i)geo:(-?\d+(?:\.\d+)?),(-?\d+(?:\.\d+)?)""")
    private val queryCoordsRegex = Regex(
        """(?i)(?:[?&#]|%3F|%26)(?:q|query|ll|sll|center|daddr|destination)=(?:loc(?::|%3A))?\+?(-?\d+\.\d+)(?:,|%2C|\s+)(-?\d+\.\d+)"""
    )
    private val osmMlatRegex = Regex("""(?i)[?&]mlat=(-?\d+\.\d+)""")
    private val osmMlonRegex = Regex("""(?i)[?&]mlon=(-?\d+\.\d+)""")
    private val osmHashRegex = Regex("""#map=\d+/(-?\d+\.\d+)/(-?\d+\.\d+)""")
    private val mapsPathCoordsRegex = Regex("""(?i)/(?:dir/[^/]*/|search/|place/)(-?\d+\.\d+),(-?\d+\.\d+)""")
    private val atCoordsRegex = Regex("""(?:@|%40)(-?\d+\.\d+)(?:,|%2C)(-?\d+\.\d+)""")

    private val geoParenLabelRegex = Regex("""(?i)[?&]q=[^&]*\(([^)]+)\)""")
    private val mapsPlaceSegmentRegex = Regex("""(?i)/maps/place/([^/@?#]+)""")
    private val queryTextParamRegex = Regex("""(?i)[?&](?:q|query)=([^&#]+)""")
    private val continueParamRegex = Regex("""(?i)[?&](?:continue|url|u)=([^&#]+)""")
    private val ogTitleRegex = Regex(
        """(?i)<meta[^>]+property=["']og:title["'][^>]+content=["']([^"']+)["']"""
    )
    private val ogTitleAltRegex = Regex(
        """(?i)<meta[^>]+content=["']([^"']+)["'][^>]+property=["']og:title["']"""
    )

    private val genericLabels = setOf(
        "dropped pin",
        "pinned location",
        "shared route",
        "google maps",
        "location",
        "my location",
        "دبوس مثبت",
        "دبوس مثبّت",
        "موقع محدد",
        "خرائط جوجل",
        "الموقع"
    )

    fun looksLikeLinkOrGeo(input: String): Boolean {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return false
        return urlRegex.containsMatchIn(trimmed) ||
            geoUriRegex.containsMatchIn(trimmed) ||
            bareMapDomainRegex.containsMatchIn(trimmed)
    }

    fun extractFirstLink(input: String): String? {
        val trimmed = input.trim()
        geoUriRegex.find(trimmed)?.value?.let { return cleanTrailingPunctuation(it) }
        urlRegex.find(trimmed)?.value?.let { return cleanTrailingPunctuation(it) }
        bareMapDomainRegex.find(trimmed)?.groupValues?.getOrNull(1)?.let { bare ->
            return "https://${cleanTrailingPunctuation(bare)}"
        }
        return null
    }

    fun extractCoordinates(input: String): GeoPoint? {
        if (input.isBlank()) return null

        // Check both raw text and URL-decoded variants (handles Google consent continue=... redirects)
        val candidates = buildList {
            add(input)
            continueParamRegex.findAll(input).forEach { match ->
                val decoded = safeUrlDecode(match.groupValues[1])
                if (decoded.isNotBlank()) add(decoded)
            }
            val fullDecoded = safeUrlDecode(input)
            if (fullDecoded != input) add(fullDecoded)
        }

        for (text in candidates) {
            // 1. Exact Google Maps pin (!3dLAT!4dLNG) beats viewport center (@lat,lng)
            pinDataRegex.find(text)?.toValidPoint()?.let { return it }

            // 2. Non-zero geo:lat,lng
            geoCoordsRegex.find(text)?.let { match ->
                val lat = match.groupValues[1].toDoubleOrNull()
                val lng = match.groupValues[2].toDoubleOrNull()
                if (lat != null && lng != null && !(lat == 0.0 && lng == 0.0)) {
                    val pt = GeoPoint(lat, lng)
                    if (pt.isValid()) return pt
                }
            }

            // 3. Query params: ?q=lat,lng, ?query=lat,lng, ?ll=lat,lng, ?center=lat,lng, ?daddr=lat,lng
            queryCoordsRegex.find(text)?.toValidPoint()?.let { return it }

            // 4. OpenStreetMap ?mlat=...&mlon=...
            val mlat = osmMlatRegex.find(text)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
            val mlon = osmMlonRegex.find(text)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
            if (mlat != null && mlon != null) {
                val pt = GeoPoint(mlat, mlon)
                if (pt.isValid()) return pt
            }

            // 5. OpenStreetMap hash #map=17/lat/lng
            osmHashRegex.find(text)?.toValidPoint()?.let { return it }

            // 6. Path coords /dir//lat,lng or /place/lat,lng or /search/lat,lng
            mapsPathCoordsRegex.find(text)?.toValidPoint()?.let { return it }

            // 7. Google Maps viewport @lat,lng
            atCoordsRegex.find(text)?.toValidPoint()?.let { return it }
        }

        return null
    }

    fun extractLabelFromUrl(url: String): String? {
        val candidates = buildList {
            add(url)
            continueParamRegex.findAll(url).forEach { match ->
                val decoded = safeUrlDecode(match.groupValues[1])
                if (decoded.isNotBlank()) add(decoded)
            }
        }

        for (candidate in candidates) {
            geoParenLabelRegex.find(candidate)?.groupValues?.getOrNull(1)?.let { raw ->
                val cleaned = cleanPlaceLabel(safeUrlDecode(raw))
                if (cleaned != null) return cleaned
            }

            mapsPlaceSegmentRegex.find(candidate)?.groupValues?.getOrNull(1)?.let { segment ->
                val decoded = safeUrlDecode(segment.replace('+', ' '))
                val cleaned = cleanPlaceLabel(decoded)
                if (cleaned != null) return cleaned
            }

            queryTextParamRegex.find(candidate)?.groupValues?.getOrNull(1)?.let { rawQuery ->
                val decoded = safeUrlDecode(rawQuery.replace('+', ' '))
                    .removePrefix("loc:")
                    .trim()
                // Ignore pure coordinate queries unless they carry a label in parentheses
                if (GeoMath.parseCoordinates(decoded) == null) {
                    val cleaned = cleanPlaceLabel(decoded)
                    if (cleaned != null) return cleaned
                }
            }
        }
        return null
    }

    fun extractSurroundingLabel(rawInput: String): String? {
        val withoutUrls = rawInput
            .replace(urlRegex, " ")
            .replace(geoUriRegex, " ")
            .replace(bareMapDomainRegex, " ")
        val lines = withoutUrls
            .lines()
            .map { line ->
                line.trim()
                    .removePrefix("Location:")
                    .removePrefix("location:")
                    .removePrefix("الموقع:")
                    .removePrefix("العنوان:")
                    .trim(' ', '-', ':', '•', '—', '|')
            }
            .filter { it.isNotBlank() }

        for (line in lines) {
            val cleaned = cleanPlaceLabel(line)
            if (cleaned != null) return cleaned
        }
        return null
    }

    fun parseDirect(rawInput: String, subjectHint: String? = null): ParsedMapLink {
        val trimmed = rawInput.trim()
        val isLink = looksLikeLinkOrGeo(trimmed)
        val firstLink = extractFirstLink(trimmed)
        val directPoint = GeoMath.parseCoordinates(trimmed) ?: extractCoordinates(trimmed)

        val subjectLabel = subjectHint?.let { cleanPlaceLabel(it) }
        val surroundingLabel = extractSurroundingLabel(trimmed)
        val urlLabel = firstLink?.let { extractLabelFromUrl(it) } ?: extractLabelFromUrl(trimmed)

        val bestLabel = subjectLabel ?: surroundingLabel ?: urlLabel
        val queryFallback = if (directPoint == null && isLink) {
            urlLabel ?: surroundingLabel ?: subjectLabel
        } else {
            null
        }

        return ParsedMapLink(
            point = directPoint,
            label = bestLabel,
            searchQueryFallback = queryFallback,
            isLinkOrGeo = isLink,
            originalUrl = firstLink
        )
    }

    /**
     * Resolves both direct links and shortened map URLs (such as https://maps.app.goo.gl/...).
     * Follows redirects safely on Dispatchers.IO when network is available.
     */
    suspend fun resolve(
        rawInput: String,
        subjectHint: String? = null,
        allowNetwork: Boolean = true,
        httpResolver: suspend (String) -> ResolvedHttpLink? = ::defaultHttpResolve
    ): ParsedMapLink {
        val direct = parseDirect(rawInput, subjectHint)
        if (direct.point != null) return direct

        val httpUrl = direct.originalUrl?.takeIf {
            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        } ?: return direct

        if (!allowNetwork) return direct

        val resolved = runCatching { httpResolver(httpUrl) }.getOrNull() ?: return direct
        val allUrls = (resolved.visitedUrls + listOfNotNull(resolved.finalUrl)).distinct()

        // Try extracting coordinates from resolved URLs first (prefer final URL over intermediate redirects)
        var resolvedPoint: GeoPoint? = null
        for (candidateUrl in allUrls.asReversed()) {
            resolvedPoint = extractCoordinates(candidateUrl)
            if (resolvedPoint != null) break
        }

        // Fallback: inspect bounded HTML snippet (e.g. Google Maps SSR page / og:image center)
        if (resolvedPoint == null && !resolved.bodySnippet.isNullOrBlank()) {
            resolvedPoint = extractCoordinates(resolved.bodySnippet)
        }

        var urlLabel: String? = null
        for (candidateUrl in allUrls.asReversed()) {
            urlLabel = extractLabelFromUrl(candidateUrl)
            if (urlLabel != null) break
        }

        val ogTitle = resolved.bodySnippet?.let { extractOgTitle(it) }
        val bestLabel = direct.label ?: urlLabel ?: ogTitle
        val queryFallback = if (resolvedPoint == null) {
            urlLabel ?: ogTitle ?: direct.searchQueryFallback
        } else {
            null
        }

        return ParsedMapLink(
            point = resolvedPoint,
            label = bestLabel,
            searchQueryFallback = queryFallback,
            isLinkOrGeo = true,
            originalUrl = resolved.finalUrl ?: httpUrl
        )
    }

    internal fun extractOgTitle(html: String): String? {
        val raw = ogTitleRegex.find(html)?.groupValues?.getOrNull(1)
            ?: ogTitleAltRegex.find(html)?.groupValues?.getOrNull(1)
            ?: return null
        val cleanedTitle = raw
            .replace("&amp;", "&")
            .replace("&#39;", "'")
            .replace("&quot;", "\"")
            .substringBefore(" · ")
            .substringBefore(" - Google Maps")
            .substringBefore(" - خرائط Google")
            .trim()
        return cleanPlaceLabel(cleanedTitle)
    }

    private suspend fun defaultHttpResolve(startUrl: String): ResolvedHttpLink? =
        withContext(Dispatchers.IO) {
            try {
                val visited = mutableListOf<String>()
                var currentUrl = startUrl
                var bodySnippet: String? = null

                for (hop in 0 until 6) {
                    visited += currentUrl
                    val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = false
                        connectTimeout = 5_000
                        readTimeout = 5_000
                        requestMethod = "GET"
                        setRequestProperty(
                            "User-Agent",
                            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"
                        )
                        setRequestProperty("Accept-Language", "ar-EG,ar;q=0.9,en;q=0.8")
                    }

                    val code = try {
                        conn.responseCode
                    } catch (_: Exception) {
                        conn.disconnect()
                        break
                    }

                    if (code in 300..399) {
                        val location = conn.getHeaderField("Location")
                        conn.disconnect()
                        if (location.isNullOrBlank()) break
                        val nextUrl = URL(URL(currentUrl), location).toString()
                        if (nextUrl == currentUrl) break
                        currentUrl = nextUrl
                        // Stop early if the redirected URL already carries exact pin coordinates
                        if (extractCoordinates(currentUrl) != null) {
                            visited += currentUrl
                            break
                        }
                    } else {
                        if (code == HttpURLConnection.HTTP_OK && extractCoordinates(currentUrl) == null) {
                            bodySnippet = runCatching {
                                conn.inputStream.bufferedReader().use { reader ->
                                    val buffer = CharArray(48_000)
                                    val read = reader.read(buffer)
                                    if (read > 0) String(buffer, 0, read) else null
                                }
                            }.getOrNull()
                        }
                        conn.disconnect()
                        break
                    }
                }

                ResolvedHttpLink(
                    visitedUrls = visited,
                    finalUrl = currentUrl,
                    bodySnippet = bodySnippet
                )
            } catch (_: Exception) {
                null
            }
        }

    private fun MatchResult.toValidPoint(): GeoPoint? {
        val lat = groupValues.getOrNull(1)?.toDoubleOrNull() ?: return null
        val lng = groupValues.getOrNull(2)?.toDoubleOrNull() ?: return null
        val pt = GeoPoint(lat, lng)
        return if (pt.isValid()) pt else null
    }

    private fun cleanTrailingPunctuation(raw: String): String {
        var result = raw.trimEnd('.', ',', '،', ';', ':', ']', '>', '!', '?')
        while (result.endsWith(')') && result.count { it == ')' } > result.count { it == '(' }) {
            result = result.dropLast(1)
        }
        return result
    }

    private fun safeUrlDecode(raw: String): String {
        return runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
    }

    private fun cleanPlaceLabel(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.length < 2) return null
        val normalized = ArabicTextNormalizer.normalize(trimmed)
        if (normalized in genericLabels) return null
        if (GeoMath.parseCoordinates(trimmed) != null) return null
        // Skip DMS coordinate titles like 30°02'39.8"N 31°14'08.5"E
        if (trimmed.contains('°') && (trimmed.contains('N') || trimmed.contains('S'))) return null
        return trimmed.take(120)
    }
}
