package com.rafiqalmahatta.app.domain.places

import com.rafiqalmahatta.app.domain.geo.GeoMath
import com.rafiqalmahatta.app.domain.model.AppLanguage
import com.rafiqalmahatta.app.domain.model.GeoPoint
import com.rafiqalmahatta.app.domain.model.PlaceCategory
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NearbyLandmarksAndGeoMathTest {

    @Test
    fun `bearingDegrees and cardinalDirection compute accurate Arabic and English directions`() {
        val origin = GeoPoint(30.0444, 31.2357)
        val north = GeoPoint(30.0544, 31.2357)
        val east = GeoPoint(30.0444, 31.2457)
        val south = GeoPoint(30.0344, 31.2357)
        val west = GeoPoint(30.0444, 31.2257)
        val northEast = GeoPoint(30.0544, 31.2457)

        assertEquals("الشمال", GeoMath.cardinalDirection(GeoMath.bearingDegrees(origin, north), isArabic = true))
        assertEquals("الشرق", GeoMath.cardinalDirection(GeoMath.bearingDegrees(origin, east), isArabic = true))
        assertEquals("الجنوب", GeoMath.cardinalDirection(GeoMath.bearingDegrees(origin, south), isArabic = true))
        assertEquals("الغرب", GeoMath.cardinalDirection(GeoMath.bearingDegrees(origin, west), isArabic = true))
        assertEquals("الشمال الشرقي", GeoMath.cardinalDirection(GeoMath.bearingDegrees(origin, northEast), isArabic = true))

        assertEquals("North", GeoMath.cardinalDirection(GeoMath.bearingDegrees(origin, north), isArabic = false))
        assertEquals("East", GeoMath.cardinalDirection(GeoMath.bearingDegrees(origin, east), isArabic = false))
        assertEquals("South", GeoMath.cardinalDirection(GeoMath.bearingDegrees(origin, south), isArabic = false))
        assertEquals("West", GeoMath.cardinalDirection(GeoMath.bearingDegrees(origin, west), isArabic = false))
    }

    @Test
    fun `classifyLandmark labels transit stations, mosques, churches, hospitals and malls cleanly`() {
        val provider = HybridNearbyLandmarksProvider(isNetworkAvailable = { false })

        val (stationLabel, stationPriority, stationCat) = provider.classifyLandmark(
            railway = "station", publicTransport = "", amenity = "", religion = "",
            shop = "", tourism = "", leisure = "", historic = "", isArabic = true
        )
        assertEquals("محطة مواصلات", stationLabel)
        assertEquals(10, stationPriority)
        assertEquals(PlaceCategory.STATION, stationCat)

        val (mosqueLabel, mosquePriority, _) = provider.classifyLandmark(
            railway = "", publicTransport = "", amenity = "place_of_worship", religion = "muslim",
            shop = "", tourism = "", leisure = "", historic = "", isArabic = true
        )
        assertEquals("مسجد", mosqueLabel)
        assertEquals(9, mosquePriority)

        val (churchLabel, _, _) = provider.classifyLandmark(
            railway = "", publicTransport = "", amenity = "place_of_worship", religion = "christian",
            shop = "", tourism = "", leisure = "", historic = "", isArabic = true
        )
        assertEquals("كنيسة", churchLabel)

        val (hospitalLabel, _, _) = provider.classifyLandmark(
            railway = "", publicTransport = "", amenity = "hospital", religion = "",
            shop = "", tourism = "", leisure = "", historic = "", isArabic = false
        )
        assertEquals("Hospital", hospitalLabel)
    }

    @Test
    fun `rankAndDeduplicate removes duplicate names and near-identical coordinates while preserving priority`() {
        val provider = HybridNearbyLandmarksProvider(isNetworkAvailable = { false })
        val items = listOf(
            NearbyLandmark("1", "محطة السادات", "محطة مواصلات", 30.0444, 31.2357, 120.0, "الشمال", priorityScore = 10),
            NearbyLandmark("2", "محطة السادات", "محطة مواصلات", 30.0445, 31.2357, 130.0, "الشمال", priorityScore = 8),
            NearbyLandmark("3", "كافيه جانبي", "مطعم / كافيه", 30.04441, 31.23571, 122.0, "الشمال", priorityScore = 5),
            NearbyLandmark("4", "المتحف المصري", "معلم تاريخي", 30.0478, 31.2336, 420.0, "الشمال الغربي", priorityScore = 9)
        )

        val ranked = provider.rankAndDeduplicate(items)
        assertEquals(2, ranked.size)
        assertEquals("محطة السادات", ranked[0].name)
        assertEquals("المتحف المصري", ranked[1].name)
    }

    @Test
    fun `findNearbyLandmarks returns curated nearby metro stations even when offline`() = runTest {
        val provider = HybridNearbyLandmarksProvider(isNetworkAvailable = { false })
        // Near Tahrir Square / Sadat Metro Station in Cairo
        val origin = GeoPoint(30.0440, 31.2355)
        val found = provider.findNearbyLandmarks(origin, AppLanguage.ARABIC, allowNetwork = false)

        assertTrue("Expected offline nearby stations near Tahrir", found.isNotEmpty())
        assertTrue(found.first().distanceMeters <= 1_500.0)
        assertTrue(found.first().directionLabel.isNotBlank())
    }

    @Test
    fun `formatSpokenSummary avoids repeating type word and speaks distances and directions naturally`() {
        val emptyMsg = HybridNearbyLandmarksProvider.formatSpokenSummary(emptyList(), AppLanguage.ARABIC)
        assertTrue(emptyMsg.contains("لم يتم العثور"))

        val landmarks = listOf(
            NearbyLandmark("1", "مسجد عمر مكرم", "مسجد", 30.043, 31.234, 150.0, "الغرب", 9),
            NearbyLandmark("2", "المتحف المصري", "معلم تاريخي", 30.048, 31.233, 410.0, "الشمال", 9)
        )
        val spokenAr = HybridNearbyLandmarksProvider.formatSpokenSummary(landmarks, AppLanguage.ARABIC)
        assertTrue(spokenAr.contains("أبرز المعالم القريبة"))
        assertFalse("Should not duplicate 'مسجد مسجد'", spokenAr.contains("مسجد مسجد"))
        assertTrue(spokenAr.contains("باتجاه الغرب"))
        assertTrue(spokenAr.contains("المتحف المصري"))

        val spokenEn = HybridNearbyLandmarksProvider.formatSpokenSummary(landmarks, AppLanguage.ENGLISH)
        assertTrue(spokenEn.contains("Top landmarks near you"))
    }
}
