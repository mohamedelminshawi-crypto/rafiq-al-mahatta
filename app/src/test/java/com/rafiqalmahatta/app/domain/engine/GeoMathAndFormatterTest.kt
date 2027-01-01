package com.rafiqalmahatta.app.domain.engine

import com.rafiqalmahatta.app.domain.geo.GeoMath
import com.rafiqalmahatta.app.domain.model.AlertStage
import com.rafiqalmahatta.app.domain.model.AlertTriggerReason
import com.rafiqalmahatta.app.domain.model.AppLanguage
import com.rafiqalmahatta.app.domain.model.FiredAlertEvent
import com.rafiqalmahatta.app.domain.model.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoMathAndFormatterTest {

    @Test
    fun haversineDistance_betweenSadatAndShohadaaIsAccurate() {
        val sadat = GeoPoint(30.0444, 31.2357)
        val shohadaa = GeoPoint(30.0619, 31.2461)
        val distance = GeoMath.distanceMeters(sadat, shohadaa)
        // True great-circle distance is ~2,185 meters
        assertTrue("Expected ~2185m, got $distance", distance in 2100.0..2300.0)
    }

    @Test
    fun parseCoordinates_acceptsValidCommaAndSpaceFormats() {
        val p1 = GeoMath.parseCoordinates("30.0444, 31.2357")
        assertNotNull(p1)
        assertEquals(30.0444, p1!!.latitude, 0.0001)
        assertEquals(31.2357, p1.longitude, 0.0001)

        val p2 = GeoMath.parseCoordinates("29.9602 31.2577")
        assertNotNull(p2)

        assertNull(GeoMath.parseCoordinates("not coordinates"))
        assertNull(GeoMath.parseCoordinates("95.0, 31.0")) // invalid latitude
    }

    @Test
    fun announcementFormatter_producesNaturalArabicAndEnglishMessages() {
        val etaEvent = FiredAlertEvent(
            stage = AlertStage.PRIMARY_ALERT,
            reason = AlertTriggerReason.ETA_THRESHOLD,
            destinationName = "محطة الشهداء",
            estimatedMinutesRemaining = 5,
            remainingDistanceMeters = 1800.0,
            triggeredAtMillis = 1000L
        )
        val arabicMsg = AnnouncementFormatter.formatAlertAnnouncement(etaEvent, AppLanguage.ARABIC)
        assertTrue(arabicMsg.contains("متبقي حوالي 5 دقائق على الوصول إلى محطة الشهداء"))

        val englishMsg = AnnouncementFormatter.formatAlertAnnouncement(etaEvent, AppLanguage.ENGLISH)
        assertTrue(englishMsg.contains("About 5 minutes remaining to محطة الشهداء"))

        val offlineEvent = etaEvent.copy(
            reason = AlertTriggerReason.OFFLINE_DISTANCE_FALLBACK,
            estimatedMinutesRemaining = null,
            remainingDistanceMeters = 500.0
        )
        val offlineArabic = AnnouncementFormatter.formatAlertAnnouncement(offlineEvent, AppLanguage.ARABIC)
        assertTrue(offlineArabic.contains("500 متر"))
        assertTrue(offlineArabic.contains("بدون إنترنت"))
    }
}
