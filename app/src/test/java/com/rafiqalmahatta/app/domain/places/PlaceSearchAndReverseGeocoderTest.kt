package com.rafiqalmahatta.app.domain.places

import com.rafiqalmahatta.app.domain.engine.AnnouncementFormatter
import com.rafiqalmahatta.app.domain.model.AppLanguage
import com.rafiqalmahatta.app.domain.model.GeoPoint
import com.rafiqalmahatta.app.domain.model.PlaceSearchResult
import com.rafiqalmahatta.app.domain.model.PlaceSearchSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceSearchAndReverseGeocoderTest {

    @Test
    fun arabicNormalizer_matchesSpellingVariantsAndVoiceTranscripts() {
        assertEquals(
            ArabicTextNormalizer.normalize("محطة مترو العتبة"),
            ArabicTextNormalizer.normalize("محطه مترو العتبه")
        )
        assertEquals(
            ArabicTextNormalizer.normalize("أكتوبر"),
            ArabicTextNormalizer.normalize("اكتوبر")
        )
    }

    @Test
    fun mapsUrlExtractor_parsesGoogleMapsShareLinks() {
        val p1 = ArabicTextNormalizer.extractCoordsFromMapsUrl(
            "https://www.google.com/maps/place/Cairo/@30.0444,31.2357,17z"
        )
        assertNotNull(p1)
        assertEquals(30.0444, p1!!.latitude, 0.0001)
        assertEquals(31.2357, p1.longitude, 0.0001)

        val p2 = ArabicTextNormalizer.extractCoordsFromMapsUrl(
            "https://maps.google.com/?q=29.9602,31.2577"
        )
        assertNotNull(p2)
        assertEquals(29.9602, p2!!.latitude, 0.0001)
    }

    @Test
    fun localSearch_findsEgyptianStationsWithArabicVariantsAndCoordinates() = runTest {
        val provider = LocalPlaceSearchProvider()

        val attaba = provider.searchPlaces("العتبه")
        assertTrue("Expected Attaba station match", attaba.any { it.id == "cairo_attaba" })

        val october = provider.searchPlaces("اكتوبر")
        assertTrue("Expected 6th of October match", october.any { it.id == "cairo_october" })

        val coords = provider.searchPlaces("30.0444, 31.2357")
        assertTrue("Expected coordinate result", coords.any { it.id.startsWith("coord_") })
    }

    @Test
    fun hybridSearch_combinesGoogleGeocoderAndDeduplicatesCleanly() = runTest {
        val fakeGoogleResult = PlaceSearchResult(
            id = "ggeo_1",
            name = "شارع جامعة الدول العربية",
            subtitle = "المهندسين، الجيزة",
            latitude = 30.0566,
            longitude = 31.2001,
            isFromOnlineSearch = true,
            source = PlaceSearchSource.GOOGLE_MAPS
        )
        val hybrid = HybridPlaceSearchProvider(
            localProvider = LocalPlaceSearchProvider(),
            googleGeocoderSearch = { listOf(fakeGoogleResult) },
            isNetworkAvailable = { true },
            enableRemoteSearch = true
        )
        // Verify deduplication preserves distinct streets while merging exact duplicates
        val deduped = hybrid.deduplicateResults(
            listOf(
                fakeGoogleResult,
                fakeGoogleResult.copy(id = "dup_1"),
                fakeGoogleResult.copy(id = "nearby_diff", name = "ميدان لبنان", latitude = 30.0595, longitude = 31.1975)
            )
        )
        assertEquals(2, deduped.size)
        assertEquals(PlaceSearchSource.GOOGLE_MAPS, deduped[0].source)
    }

    @Test
    fun hybridSearch_worksOfflineAndReturnsLocalMatches() = runTest {
        val hybrid = HybridPlaceSearchProvider(
            localProvider = LocalPlaceSearchProvider(),
            isNetworkAvailable = { false },
            enableRemoteSearch = true
        )
        val results = hybrid.searchPlaces("الشهداء")
        assertTrue(results.any { it.id == "cairo_shohadaa" })
    }

    @Test
    fun hybridReverseGeocoder_prefersGoogleGeocoderAndFallsBackOffline() = runTest {
        val onlineGeocoder = HybridReverseGeocoderProvider(
            localSearchProvider = LocalPlaceSearchProvider(),
            googleReverseGeocoder = { _, _ -> "شارع التحرير، الدقي، الجيزة" },
            isNetworkAvailable = { true }
        )
        val resolvedOnline = onlineGeocoder.resolvePlaceName(
            location = GeoPoint(30.0384, 31.2121),
            language = AppLanguage.ARABIC,
            allowNetwork = true
        )
        assertEquals("شارع التحرير، الدقي، الجيزة", resolvedOnline)

        val offlineGeocoder = HybridReverseGeocoderProvider(
            localSearchProvider = LocalPlaceSearchProvider(),
            googleReverseGeocoder = { _, _ -> null },
            isNetworkAvailable = { false }
        )
        val nearSadatAr = offlineGeocoder.resolvePlaceName(
            location = GeoPoint(30.0448, 31.2360),
            language = AppLanguage.ARABIC,
            allowNetwork = false
        )
        assertTrue("Expected Sadat station in Arabic, got: $nearSadatAr", nearSadatAr.contains("السادات"))
    }

    @Test
    fun periodicLocationAnnouncementFormatter_producesClearArabicAndEnglishSpeech() {
        val ar = AnnouncementFormatter.formatPeriodicLocationAnnouncement(
            currentPlaceName = "بالقرب من محطة مترو العتبة",
            destinationName = "محطة مترو الشهداء",
            estimatedMinutesRemaining = 4,
            remainingDistanceMeters = 1500.0,
            language = AppLanguage.ARABIC
        )
        assertTrue(ar.contains("موقعك الحالي: بالقرب من محطة مترو العتبة"))
        assertTrue(ar.contains("4 دقائق"))
        assertTrue(ar.contains("1.5 كيلومتر"))

        val en = AnnouncementFormatter.formatPeriodicLocationAnnouncement(
            currentPlaceName = "Near Attaba Station",
            destinationName = "Al-Shohadaa Station",
            estimatedMinutesRemaining = 4,
            remainingDistanceMeters = 1500.0,
            language = AppLanguage.ENGLISH
        )
        assertTrue(en.contains("Current location: Near Attaba Station"))
        assertTrue(en.contains("4 minutes"))
    }

    @Test
    fun mapLinkResolver_prefersExactPinCoordsAndParsesAllMajorMapProviders() {
        // Prefer exact pin (!3d..!4d..) over viewport (@lat,lng)
        val googlePinUrl =
            "https://www.google.com/maps/place/Cairo+Tower/@30.0400,31.2200,15z/data=!4m6!3m5!1s0x0!8m2!3d30.0459!4d31.2243"
        val parsedPin = MapLinkResolver.parseDirect(googlePinUrl)
        assertNotNull(parsedPin.point)
        assertEquals(30.0459, parsedPin.point!!.latitude, 0.0001)
        assertEquals(31.2243, parsedPin.point!!.longitude, 0.0001)
        assertEquals("Cairo Tower", parsedPin.label)

        // geo: URI with label in parentheses
        val geoWithLabel = MapLinkResolver.parseDirect("geo:0,0?q=30.0444,31.2357(%D9%85%D9%8A%D8%AF%D8%A7%D9%86+%D8%A7%D9%84%D8%AA%D8%AD%D8%B1%D9%8A%D8%B1)")
        assertNotNull(geoWithLabel.point)
        assertEquals(30.0444, geoWithLabel.point!!.latitude, 0.0001)
        assertEquals("ميدان التحرير", geoWithLabel.label)

        // OpenStreetMap mlat/mlon and hash
        val osm1 = MapLinkResolver.extractCoordinates("https://www.openstreetmap.org/?mlat=30.0619&mlon=31.2461#map=17/30.0619/31.2461")
        assertNotNull(osm1)
        assertEquals(30.0619, osm1!!.latitude, 0.0001)

        // Apple Maps & Waze
        val apple = MapLinkResolver.extractCoordinates("https://maps.apple.com/?ll=29.9602,31.2577&q=Maadi")
        assertNotNull(apple)
        assertEquals(29.9602, apple!!.latitude, 0.0001)

        val waze = MapLinkResolver.extractCoordinates("https://waze.com/ul?ll=30.0524%2C31.2468&navigate=yes")
        assertNotNull(waze)
        assertEquals(30.0524, waze!!.latitude, 0.0001)
    }

    @Test
    fun hybridSearch_resolvesShortGoogleMapsShareLinkAndEnrichesAddress() = runTest {
        val hybrid = HybridPlaceSearchProvider(
            localProvider = LocalPlaceSearchProvider(),
            isNetworkAvailable = { true },
            enableRemoteSearch = true,
            reverseGeocodePoint = { "شارع 9، المعادي، القاهرة" },
            linkHttpResolver = { url ->
                ResolvedHttpLink(
                    visitedUrls = listOf(url),
                    finalUrl = "https://www.google.com/maps/place/Maadi/@29.9602,31.2577,17z/data=!3d29.9602!4d31.2577"
                )
            }
        )

        // Simulate multiline payload shared from Google Maps / WhatsApp
        val sharedPayload = "محطة مترو المعادي\nhttps://maps.app.goo.gl/TestShort123"
        val results = hybrid.searchPlaces(sharedPayload)
        assertEquals(1, results.size)
        assertEquals("محطة مترو المعادي", results[0].name)
        assertTrue(results[0].subtitle.contains("شارع 9، المعادي"))
        assertEquals(29.9602, results[0].latitude, 0.0001)
        assertEquals(31.2577, results[0].longitude, 0.0001)
        assertEquals(PlaceSearchSource.GOOGLE_MAPS, results[0].source)
    }

    @Test
    fun hybridSearch_resolvesGeoQueryLinkWithoutCoordsUsingLocalAndRemoteSearch() = runTest {
        val hybrid = HybridPlaceSearchProvider(
            localProvider = LocalPlaceSearchProvider(),
            isNetworkAvailable = { false },
            enableRemoteSearch = true
        )

        val results = hybrid.searchPlaces("geo:0,0?q=%D8%A7%D9%84%D8%B9%D8%AA%D8%A8%D8%A9")
        assertTrue("Expected Attaba station from geo query link", results.any { it.id == "cairo_attaba" })
    }

    @Test
    fun reverseGeocoder_formatsLandmarkStreetAndDistrictWithHighSpecificity() {
        val geocoder = HybridReverseGeocoderProvider(isNetworkAvailable = { false })
        val formatted = geocoder.formatNominatimAddressFields(
            landmark = "محطة مترو الدقي",
            road = "شارع التحرير",
            houseNumber = "14",
            district = "الدقي",
            city = "الجيزة"
        )
        assertNotNull(formatted)
        assertTrue("Expected landmark in $formatted", formatted!!.contains("محطة مترو الدقي"))
        assertTrue("Expected numbered street in $formatted", formatted.contains("14 شارع التحرير"))
        assertTrue("Expected district in $formatted", formatted.contains("الدقي"))
        assertTrue("Expected multi-part specificity", geocoder.isSpecificAddress(formatted))
        assertTrue("Broad city-only string should not be specific", !geocoder.isSpecificAddress("القاهرة"))
    }

    @Test
    fun reverseGeocoder_detectsPlusCodesAndFallsBackCleanly() = runTest {
        val geocoder = HybridReverseGeocoderProvider(
            localSearchProvider = LocalPlaceSearchProvider(),
            googleReverseGeocoder = { _, _ -> "26VP+Q7" },
            isNetworkAvailable = { true }
        )
        assertTrue(geocoder.isPlusCodeOnly("26VP+Q7"))
        assertTrue(geocoder.isPlusCodeOnly("362Q+8X5، القاهرة"))
        assertTrue(!geocoder.isPlusCodeOnly("شارع التحرير، الدقي"))

        val resolved = geocoder.resolvePlaceName(
            location = GeoPoint(30.0444, 31.2357),
            language = AppLanguage.ARABIC,
            allowNetwork = false
        )
        assertTrue("Should not return Plus Code, got: $resolved", !resolved.contains("+"))
        assertTrue("Expected Sadat station fallback, got: $resolved", resolved.contains("السادات"))
    }
}
