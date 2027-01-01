package com.rafiqalmahatta.app.domain.engine

import com.rafiqalmahatta.app.domain.model.AppLanguage
import com.rafiqalmahatta.app.domain.model.GeoPoint
import com.rafiqalmahatta.app.domain.model.TrafficCondition
import com.rafiqalmahatta.app.domain.routing.RouteEtaResult
import com.rafiqalmahatta.app.sms.AutoSmsFormatter
import com.rafiqalmahatta.app.sms.SmsUpdateReason
import com.rafiqalmahatta.app.update.AppUpdateParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrafficSmsAndUpdaterTest {

    @Test
    fun `AutoSmsFormatter sanitizes Arabic digits and validates phone numbers`() {
        assertEquals("+201012345678", AutoSmsFormatter.sanitizePhoneNumber(" +20 101-234-5678 "))
        assertEquals("01012345678", AutoSmsFormatter.sanitizePhoneNumber("٠١٠١٢٣٤٥٦٧٨"))
        assertTrue(AutoSmsFormatter.isValidPhoneNumber("٠١٠١٢٣٤٥٦٧٨"))
        assertFalse(AutoSmsFormatter.isValidPhoneNumber("123"))
    }

    @Test
    fun `AutoSmsFormatter formats Arabic trip SMS with destination, ETA, traffic delay, and maps link`() {
        val sms = AutoSmsFormatter.formatTripSms(
            reason = SmsUpdateReason.TRAFFIC_DELAY,
            destinationName = "محطة مترو السادات",
            currentPlaceName = "شارع قصر العيني، القاهرة",
            currentLocation = GeoPoint(30.0365, 31.2321),
            estimatedMinutesRemaining = 12,
            remainingDistanceMeters = 1850.0,
            trafficCondition = TrafficCondition.ROAD_STANDSTILL,
            trafficDelayMinutes = 6,
            language = AppLanguage.ARABIC,
            nowMillis = 1_700_000_000_000L
        )

        assertTrue(sms.contains("تنبيه تأخير على الطريق"))
        assertTrue(sms.contains("محطة مترو السادات"))
        assertTrue(sms.contains("شارع قصر العيني"))
        assertTrue(sms.contains("12 دقيقة"))
        assertTrue(sms.contains("6 دقائق"))
        assertTrue(sms.contains("https://maps.google.com/?q=30.03650,31.23210"))
    }

    @Test
    fun `TrafficDelayDetector detects live traffic API congestion and enforces cooldown`() {
        val detector = TrafficDelayDetector(delayThresholdMinutes = 4)
        val point = GeoPoint(30.01, 31.22)
        val baseTime = 1_000_000L

        // Normal flow (10 min normal vs 11 min live -> no alert)
        val normal = detector.evaluate(
            currentLocation = point,
            remainingDistanceMeters = 4_000.0,
            speedMps = 10f,
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 660, distanceMeters = 4_500.0, normalDurationSeconds = 600),
            nowMillis = baseTime,
            language = AppLanguage.ARABIC
        )
        assertEquals(TrafficCondition.NORMAL, normal.condition)
        assertFalse(normal.shouldAnnounceAlert)

        // Heavy traffic (+6 min over free flow -> announces once)
        val heavy1 = detector.evaluate(
            currentLocation = point,
            remainingDistanceMeters = 3_900.0,
            speedMps = 4f,
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 960, distanceMeters = 4_400.0, normalDurationSeconds = 600),
            nowMillis = baseTime + 30_000L,
            language = AppLanguage.ARABIC
        )
        assertEquals(TrafficCondition.HEAVY_TRAFFIC, heavy1.condition)
        assertTrue(heavy1.shouldAnnounceAlert)
        assertNotNull(heavy1.spokenMessage)
        assertTrue(heavy1.spokenMessage!!.contains("زحام"))

        // Immediate second tick within cooldown -> deduplicated (no spam)
        val heavy2 = detector.evaluate(
            currentLocation = point,
            remainingDistanceMeters = 3_850.0,
            speedMps = 4f,
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 960, distanceMeters = 4_350.0, normalDurationSeconds = 600),
            nowMillis = baseTime + 60_000L,
            language = AppLanguage.ARABIC
        )
        assertEquals(TrafficCondition.HEAVY_TRAFFIC, heavy2.condition)
        assertFalse(heavy2.shouldAnnounceAlert)
    }

    @Test
    fun `TrafficDelayDetector detects prolonged GPS standstill and announces recovery when moving again`() {
        val detector = TrafficDelayDetector(
            delayThresholdMinutes = 4,
            standstillThresholdMs = 180_000L
        )
        val start = GeoPoint(30.00, 31.20)
        val jamPoint = GeoPoint(30.01, 31.20)
        val t0 = 5_000_000L

        // Confirm movement first
        detector.evaluate(
            currentLocation = start,
            remainingDistanceMeters = 5_000.0,
            speedMps = 12f,
            etaResult = RouteEtaResult.Unavailable("offline"),
            nowMillis = t0,
            language = AppLanguage.ARABIC
        )

        // Vehicle stops at jamPoint
        val stallStart = detector.evaluate(
            currentLocation = jamPoint,
            remainingDistanceMeters = 3_800.0,
            speedMps = 0.5f,
            etaResult = RouteEtaResult.Unavailable("offline"),
            nowMillis = t0 + 60_000L,
            language = AppLanguage.ARABIC
        )
        assertFalse(stallStart.shouldAnnounceAlert)

        // Still stuck after 3.5 minutes -> triggers ROAD_STANDSTILL alert
        val stuck = detector.evaluate(
            currentLocation = jamPoint,
            remainingDistanceMeters = 3_790.0,
            speedMps = 0.4f,
            etaResult = RouteEtaResult.Unavailable("offline"),
            nowMillis = t0 + 60_000L + 210_000L,
            language = AppLanguage.ARABIC
        )
        assertEquals(TrafficCondition.ROAD_STANDSTILL, stuck.condition)
        assertTrue(stuck.shouldAnnounceAlert)
        assertTrue(stuck.spokenMessage!!.contains("توقف"))

        // Traffic clears and vehicle cruises at 10 m/s for 50 seconds -> recovery announced
        val moveStart = t0 + 60_000L + 240_000L
        detector.evaluate(
            currentLocation = GeoPoint(30.013, 31.20),
            remainingDistanceMeters = 3_400.0,
            speedMps = 10f,
            etaResult = RouteEtaResult.Unavailable("offline"),
            nowMillis = moveStart,
            language = AppLanguage.ARABIC
        )
        val recovered = detector.evaluate(
            currentLocation = GeoPoint(30.018, 31.20),
            remainingDistanceMeters = 2_900.0,
            speedMps = 10f,
            etaResult = RouteEtaResult.Unavailable("offline"),
            nowMillis = moveStart + 50_000L,
            language = AppLanguage.ARABIC
        )
        assertEquals(TrafficCondition.NORMAL, recovered.condition)
        assertTrue(recovered.shouldAnnounceAlert)
        assertTrue(recovered.isRecoveryAnnouncement)
    }

    @Test
    fun `AppUpdateParser normalizes Drive and GitHub URLs, compares semantic versions, and verifies APK header`() {
        val driveShare = "https://drive.google.com/file/d/1xg_vwVj6IpUkInBN9S-FNhX1QQtUs3GB/view?usp=sharing"
        assertEquals(
            "https://drive.usercontent.google.com/download?id=1xg_vwVj6IpUkInBN9S-FNhX1QQtUs3GB&export=download&confirm=t",
            AppUpdateParser.normalizeDownloadUrl(driveShare)
        )

        assertEquals(
            "https://api.github.com/repos/mohamed/rafiq-al-mahatta/releases/latest",
            AppUpdateParser.normalizeDownloadUrl("https://github.com/mohamed/rafiq-al-mahatta")
        )
        assertEquals(
            "https://api.github.com/repos/mohamed/rafiq-al-mahatta/releases/latest",
            AppUpdateParser.normalizeDownloadUrl("https://github.com/mohamed/rafiq-al-mahatta/releases/latest")
        )

        assertTrue(AppUpdateParser.isNewerSemanticVersion("2.4.0", "2.3.0"))
        assertTrue(AppUpdateParser.isNewerSemanticVersion("v2.4.1", "2.4.0"))
        assertFalse(AppUpdateParser.isNewerSemanticVersion("2.4.0", "2.4.0"))
        assertFalse(AppUpdateParser.isNewerSemanticVersion("2.3.9", "2.4.0"))

        assertTrue(AppUpdateParser.hasValidApkMagicHeader(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14)))
        assertFalse(AppUpdateParser.hasValidApkMagicHeader("<!DOCTYPE html>".toByteArray()))
    }

    @Test
    fun `SmsTriggerEngine triggers on distance traveled, instant arrival-clock shift, and guaranteed arrival`() {
        val engine = SmsTriggerEngine(
            distanceStepMeters = 2_000,
            etaChangeThresholdMinutes = 5,
            sendOnStatusChange = true
        )
        val t0 = 1_700_000_000_000L
        val startPoint = GeoPoint(30.0000, 31.2000)

        // 1. First GPS fix -> TRIP_STARTED
        val d1 = engine.evaluate(
            currentLocation = startPoint,
            remainingDistanceMeters = 10_000.0,
            estimatedMinutesRemaining = 30,
            newAlerts = emptyList(),
            trafficDelayTriggered = false,
            nowMillis = t0
        )
        assertNotNull(d1)
        assertEquals(SmsUpdateReason.TRIP_STARTED, d1!!.reason)
        engine.markSent(d1.reason, startPoint, 30, t0)

        // 2. Stationary with unchanged arrival time (5 min later, still 25 min remaining -> same arrival clock) -> no SMS!
        val d2 = engine.evaluate(
            currentLocation = startPoint,
            remainingDistanceMeters = 9_950.0,
            estimatedMinutesRemaining = 25,
            newAlerts = emptyList(),
            trafficDelayTriggered = false,
            nowMillis = t0 + 5 * 60_000L
        )
        assertEquals(null, d2)

        // 3. Arrival clock shifts by +10 minutes (e.g. 3:00 -> 3:10) -> instant ETA_CLOCK_CHANGED!
        val tShift = t0 + 6 * 60_000L
        val shiftPoint = GeoPoint(30.0020, 31.2000)
        val d3 = engine.evaluate(
            currentLocation = shiftPoint,
            remainingDistanceMeters = 9_700.0,
            estimatedMinutesRemaining = 34, // original arrival was t0+30m, now t0+40m (+10m shift)
            newAlerts = emptyList(),
            trafficDelayTriggered = false,
            nowMillis = tShift
        )
        assertNotNull(d3)
        assertEquals(SmsUpdateReason.ETA_CLOCK_CHANGED, d3!!.reason)
        assertEquals(10, d3.etaShiftMinutes)
        assertNotNull(d3.previousArrivalClockMillis)
        engine.markSent(d3.reason, shiftPoint, 34, tShift)

        // 4. Move ~2.2 km north (0.02 deg lat ~= 2224m) with same arrival clock -> DISTANCE_PROGRESS!
        val tDist = tShift + 3 * 60_000L
        val farPoint = GeoPoint(30.0220, 31.2000)
        val d4 = engine.evaluate(
            currentLocation = farPoint,
            remainingDistanceMeters = 7_500.0,
            estimatedMinutesRemaining = 31, // still t0+40m
            newAlerts = emptyList(),
            trafficDelayTriggered = false,
            nowMillis = tDist
        )
        assertNotNull(d4)
        assertEquals(SmsUpdateReason.DISTANCE_PROGRESS, d4!!.reason)
        assertTrue(d4.traveledSinceLastMeters >= 2_000.0)
        engine.markSent(d4.reason, farPoint, 31, tDist)

        // 5. Reach destination (<= 120m) -> ARRIVED (sent once, never duplicated)
        val tArr = tDist + 10 * 60_000L
        val destPoint = GeoPoint(30.0900, 31.2000)
        val d5 = engine.evaluate(
            currentLocation = destPoint,
            remainingDistanceMeters = 45.0,
            estimatedMinutesRemaining = 0,
            newAlerts = emptyList(),
            trafficDelayTriggered = false,
            nowMillis = tArr
        )
        assertNotNull(d5)
        assertEquals(SmsUpdateReason.ARRIVED, d5!!.reason)
        engine.markSent(d5.reason, destPoint, 0, tArr)

        val d6 = engine.evaluate(
            currentLocation = destPoint,
            remainingDistanceMeters = 30.0,
            estimatedMinutesRemaining = 0,
            newAlerts = emptyList(),
            trafficDelayTriggered = false,
            nowMillis = tArr + 30_000L
        )
        assertEquals(null, d6)
    }

    @Test
    fun `AutoSmsFormatter formats ETA clock shift and explicit arrival confirmation SMS in Arabic`() {
        val baseTime = 1_700_000_000_000L
        val oldArrival = baseTime + 30 * 60_000L
        val newArrival = baseTime + 40 * 60_000L

        val shiftSms = AutoSmsFormatter.formatTripSms(
            reason = SmsUpdateReason.ETA_CLOCK_CHANGED,
            destinationName = "محطة رمسيس",
            currentPlaceName = "كوبري أكتوبر",
            currentLocation = GeoPoint(30.0560, 31.2390),
            estimatedMinutesRemaining = 40,
            remainingDistanceMeters = 4_500.0,
            trafficCondition = TrafficCondition.NORMAL,
            trafficDelayMinutes = 0,
            previousArrivalClockMillis = oldArrival,
            etaShiftMinutes = 10,
            language = AppLanguage.ARABIC,
            nowMillis = baseTime
        )
        assertTrue(shiftSms.contains("تغيّر موعد الوصول"))
        assertTrue(shiftSms.contains("كان"))
        assertTrue(shiftSms.contains("أصبح"))
        assertTrue(shiftSms.contains("تأخير 10 دقائق"))

        val arrivedSms = AutoSmsFormatter.formatTripSms(
            reason = SmsUpdateReason.ARRIVED,
            destinationName = "محطة رمسيس",
            currentPlaceName = "ميدان رمسيس",
            currentLocation = GeoPoint(30.0630, 31.2468),
            estimatedMinutesRemaining = 0,
            remainingDistanceMeters = 25.0,
            trafficCondition = TrafficCondition.NORMAL,
            trafficDelayMinutes = 0,
            language = AppLanguage.ARABIC,
            nowMillis = newArrival
        )
        assertTrue(arrivedSms.contains("تم الوصول"))
        assertTrue(arrivedSms.contains("لقد وصلت الآن إلى المكان المحدد: محطة رمسيس"))
        assertTrue(arrivedSms.contains("https://maps.google.com/?q=30.06300,31.24680"))
    }
}
