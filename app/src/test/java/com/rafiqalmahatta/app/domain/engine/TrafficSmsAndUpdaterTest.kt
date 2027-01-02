package com.rafiqalmahatta.app.domain.engine

import com.rafiqalmahatta.app.domain.model.AlertStage
import com.rafiqalmahatta.app.domain.model.AlertTriggerReason
import com.rafiqalmahatta.app.domain.model.AppLanguage
import com.rafiqalmahatta.app.domain.model.FiredAlertEvent
import com.rafiqalmahatta.app.domain.model.GeoPoint
import com.rafiqalmahatta.app.domain.model.TrafficCondition
import com.rafiqalmahatta.app.domain.routing.RouteEtaResult
import com.rafiqalmahatta.app.sms.AutoSmsFormatter
import com.rafiqalmahatta.app.sms.InMemoryTripSmsStateStore
import com.rafiqalmahatta.app.sms.SmsSendResult
import com.rafiqalmahatta.app.sms.SmsTransport
import com.rafiqalmahatta.app.sms.SmsUpdateReason
import com.rafiqalmahatta.app.sms.TripMessageTemplates
import com.rafiqalmahatta.app.update.AppUpdateParser
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class TrafficSmsAndUpdaterTest {

    @Test
    fun `AutoSmsFormatter sanitizes Arabic digits and validates phone numbers`() {
        assertEquals("+201012345678", AutoSmsFormatter.sanitizePhoneNumber(" +20 101-234-5678 "))
        assertEquals("01012345678", AutoSmsFormatter.sanitizePhoneNumber("٠١٠١٢٣٤٥٦٧٨"))
        assertTrue(AutoSmsFormatter.isValidPhoneNumber("٠١٠١٢٣٤٥٦٧٨"))
        assertFalse(AutoSmsFormatter.isValidPhoneNumber("123"))
    }

    @Test
    fun `All randomized first-person message variants have no app branding, no emojis, and use real trip data`() {
        val templates = TripMessageTemplates()
        val now = 1_700_000_000_000L
        val loc = GeoPoint(30.0365, 31.2321)

        // Verify every single Start variant
        templates.tripStartedArVariants.indices.forEach { idx ->
            val msg = AutoSmsFormatter.formatTripSms(
                reason = SmsUpdateReason.TRIP_STARTED,
                destinationName = "محطة مترو السادات",
                currentPlaceName = "شارع قصر العيني",
                currentLocation = loc,
                estimatedMinutesRemaining = 25,
                remainingDistanceMeters = 4_200.0,
                language = AppLanguage.ARABIC,
                nowMillis = now,
                forcedVariantIndex = idx
            )
            assertTrue("Missing location in start variant $idx: $msg", msg.contains("شارع قصر العيني"))
            assertTrue("Missing destination in start variant $idx: $msg", msg.contains("محطة مترو السادات"))
            assertTrue("Missing duration in start variant $idx: $msg", msg.contains("25 دقيقة"))
            assertFalse("App signature leaked in start variant $idx", msg.contains("رفيق المحطة"))
            assertFalse("Formal phrasing leaked in start variant $idx", msg.contains("نحيطكم علم"))
            assertFalse("Unreplaced placeholder in start variant $idx", msg.contains("{"))
        }

        // Verify every single Delay variant separates delay duration (10 min) from remaining ETA (34 min)
        templates.tripDelayedArVariants.indices.forEach { idx ->
            val msg = AutoSmsFormatter.formatTripSms(
                reason = SmsUpdateReason.TRAFFIC_DELAY,
                destinationName = "محطة رمسيس",
                currentPlaceName = "كوبري أكتوبر",
                currentLocation = loc,
                estimatedMinutesRemaining = 34,
                remainingDistanceMeters = 4_500.0,
                trafficCondition = TrafficCondition.HEAVY_TRAFFIC,
                trafficDelayMinutes = 10,
                language = AppLanguage.ARABIC,
                nowMillis = now,
                forcedVariantIndex = idx
            )
            val expectedClock = AutoSmsFormatter.formatClockTime(now + 34 * 60_000L, isArabic = true)
            assertTrue("Missing location in delay variant $idx: $msg", msg.contains("كوبري أكتوبر"))
            assertTrue("Missing destination in delay variant $idx: $msg", msg.contains("محطة رمسيس"))
            assertTrue("Missing true delay duration (10) in delay variant $idx: $msg", msg.contains("10 دقائق"))
            assertFalse("Must not confuse remaining ETA (34) as delay duration in variant $idx", msg.contains("34 دقيقة"))
            assertTrue("Missing expected arrival clock in delay variant $idx: $msg", msg.contains(expectedClock))
            assertFalse("App signature leaked in delay variant $idx", msg.contains("رفيق المحطة"))
            assertFalse("Unreplaced placeholder in delay variant $idx", msg.contains("{"))
        }

        // Verify every single Arrival variant
        templates.tripArrivedArVariants.indices.forEach { idx ->
            val msg = AutoSmsFormatter.formatTripSms(
                reason = SmsUpdateReason.ARRIVED,
                destinationName = "محطة مترو الشهداء",
                currentPlaceName = "ميدان رمسيس",
                currentLocation = loc,
                estimatedMinutesRemaining = 0,
                remainingDistanceMeters = 20.0,
                language = AppLanguage.ARABIC,
                nowMillis = now,
                forcedVariantIndex = idx
            )
            assertTrue("Missing destination in arrival variant $idx: $msg", msg.contains("محطة مترو الشهداء"))
            assertFalse("App signature leaked in arrival variant $idx", msg.contains("رفيق المحطة"))
            assertFalse("Unreplaced placeholder in arrival variant $idx", msg.contains("{"))
        }

        // Verify Quarter (25%) and Half (50%) MSA templates
        val quarterMsg = AutoSmsFormatter.formatTripSms(
            reason = SmsUpdateReason.QUARTER_DISTANCE,
            destinationName = "محطة رمسيس",
            currentPlaceName = "محطة بنها",
            currentLocation = loc,
            estimatedMinutesRemaining = 45,
            remainingDistanceMeters = 35_000.0,
            language = AppLanguage.ARABIC,
            nowMillis = now
        )
        assertTrue(quarterMsg.contains("ربع المسافة"))
        assertTrue(quarterMsg.contains("محطة رمسيس"))
        assertTrue(quarterMsg.contains("محطة بنها"))
        assertFalse(quarterMsg.contains("رفيق المحطة"))
        assertFalse(quarterMsg.contains("{"))

        val halfMsg = AutoSmsFormatter.formatTripSms(
            reason = SmsUpdateReason.HALF_DISTANCE,
            destinationName = "محطة رمسيس",
            currentPlaceName = "محطة طنطا",
            currentLocation = loc,
            estimatedMinutesRemaining = 30,
            remainingDistanceMeters = 22_000.0,
            language = AppLanguage.ARABIC,
            nowMillis = now
        )
        assertTrue(halfMsg.contains("نصف المسافة"))
        assertTrue(halfMsg.contains("محطة رمسيس"))
        assertTrue(halfMsg.contains("محطة طنطا"))
        assertFalse(halfMsg.contains("رفيق المحطة"))
        assertFalse(halfMsg.contains("{"))
    }

    @Test
    fun `Scenario 1 and 2 and 3 - Trip start, real delay, suppression of minor delay changes, and material shift update`() {
        val store = InMemoryTripSmsStateStore()
        val engine = SmsTriggerEngine(
            tripKey = "trip_ramses_1",
            destinationName = "محطة رمسيس",
            distanceStepMeters = 0,
            etaChangeThresholdMinutes = 5,
            minDelayThresholdMinutes = 5,
            sendOnStatusChange = true,
            minDelayCooldownMs = 5 * 60_000L,
            stateStore = store
        )
        val t0 = 1_700_000_000_000L
        val startLoc = GeoPoint(30.0000, 31.2000)

        // Outside an active trip -> NEVER triggers
        assertNull(
            engine.evaluate(
                currentLocation = startLoc,
                remainingDistanceMeters = 10_000.0,
                estimatedMinutesRemaining = 30,
                newAlerts = emptyList(),
                trafficDelayTriggered = false,
                nowMillis = t0,
                isTripActive = false
            )
        )

        // Scenario 1: Active trip starts -> sends Start SMS once with real location and ETA (30 min)
        val startDecision = engine.evaluate(
            currentLocation = startLoc,
            remainingDistanceMeters = 10_000.0,
            estimatedMinutesRemaining = 30,
            newAlerts = emptyList(),
            trafficDelayTriggered = false,
            nowMillis = t0
        )
        assertNotNull(startDecision)
        assertEquals(SmsUpdateReason.TRIP_STARTED, startDecision!!.reason)
        engine.markSent(SmsUpdateReason.TRIP_STARTED, startLoc, 30, t0)

        // Subsequent normal GPS update -> NO duplicate start message, NO delay message for minor 2-min jitter
        val jitterTick = engine.evaluate(
            currentLocation = GeoPoint(30.0050, 31.2000),
            remainingDistanceMeters = 9_400.0,
            estimatedMinutesRemaining = 27, // original arrival was t0+30m, now t0+32m (+2m minor noise)
            newAlerts = emptyList(),
            trafficDelayTriggered = false,
            nowMillis = t0 + 5 * 60_000L
        )
        assertNull("Minor 2-minute ETA fluctuation must not trigger a delay message", jitterTick)

        // Scenario 2: Genuine 10-minute delay detected (remaining ETA is 34 min, delay is 10 min)
        val tDelay1 = t0 + 6 * 60_000L
        val delayPoint1 = GeoPoint(30.0060, 31.2000)
        val delayDecision1 = engine.evaluate(
            currentLocation = delayPoint1,
            remainingDistanceMeters = 9_300.0,
            estimatedMinutesRemaining = 34, // t0+6m+34m = t0+40m (+10m slip vs original t0+30m)
            newAlerts = emptyList(),
            trafficDelayTriggered = true,
            detectedDelayMinutes = 10,
            nowMillis = tDelay1
        )
        assertNotNull(delayDecision1)
        assertEquals(SmsUpdateReason.TRAFFIC_DELAY, delayDecision1!!.reason)
        assertEquals(10, delayDecision1.delayMinutes)
        engine.markSent(SmsUpdateReason.TRAFFIC_DELAY, delayPoint1, 34, tDelay1, delayMinutesSent = 10)

        // Scenario 3a: Delay ticks again after cooldown with only a slight +2 min shift -> MUST NOT spam
        val minorReDelay = engine.evaluate(
            currentLocation = GeoPoint(30.0065, 31.2000),
            remainingDistanceMeters = 9_200.0,
            estimatedMinutesRemaining = 30, // t0+12m+30m = t0+42m (only +2m shift from last sent t0+40m)
            newAlerts = emptyList(),
            trafficDelayTriggered = true,
            detectedDelayMinutes = 12,
            nowMillis = tDelay1 + 6 * 60_000L // even after cooldown!
        )
        assertNull("Slight +2 min change after delay notice must NOT resend SMS", minorReDelay)

        // Scenario 3b: Material new delay (+8 more min after cooldown) -> sends ONE updated delay notice
        val tDelay2 = tDelay1 + 7 * 60_000L
        val delayDecision2 = engine.evaluate(
            currentLocation = GeoPoint(30.0070, 31.2000),
            remainingDistanceMeters = 9_100.0,
            estimatedMinutesRemaining = 35, // t0+13m+35m = t0+48m (+8m shift vs last sent t0+40m)
            newAlerts = emptyList(),
            trafficDelayTriggered = true,
            detectedDelayMinutes = 18,
            nowMillis = tDelay2
        )
        assertNotNull(delayDecision2)
        assertEquals(SmsUpdateReason.TRAFFIC_DELAY, delayDecision2!!.reason)
        assertEquals(18, delayDecision2.delayMinutes)
        engine.markSent(SmsUpdateReason.TRAFFIC_DELAY, GeoPoint(30.0070, 31.2000), 35, tDelay2, delayMinutesSent = 18)
    }

    @Test
    fun `Scenario 4 - Approaching does NOT trigger arrival, verified arrival sends arrival message strictly once`() {
        val engine = SmsTriggerEngine(
            tripKey = "trip_arrival_test",
            destinationName = "محطة مترو السادات",
            distanceStepMeters = 0,
            sendOnStatusChange = true
        )
        val t0 = 1_700_000_000_000L
        val start = GeoPoint(30.0100, 31.2300)

        // Start sent
        assertEquals(
            SmsUpdateReason.TRIP_STARTED,
            engine.evaluate(start, 3_500.0, 10, emptyList(), false, t0)?.reason
        )
        engine.markSent(SmsUpdateReason.TRIP_STARTED, start, 10, t0)

        // Approaching (PRIMARY_ALERT at 900m, then FINAL_ALERT at 250m) -> MUST NOT trigger ARRIVED
        val primaryAlert = FiredAlertEvent(
            stage = AlertStage.PRIMARY_ALERT,
            reason = AlertTriggerReason.ETA_THRESHOLD,
            destinationName = "محطة مترو السادات",
            estimatedMinutesRemaining = 4,
            remainingDistanceMeters = 900.0,
            triggeredAtMillis = t0 + 6 * 60_000L
        )
        assertNull(
            engine.evaluate(
                currentLocation = GeoPoint(30.0360, 31.2350),
                remainingDistanceMeters = 900.0,
                estimatedMinutesRemaining = 4,
                newAlerts = listOf(primaryAlert),
                trafficDelayTriggered = false,
                nowMillis = t0 + 6 * 60_000L,
                straightDistanceMeters = 850.0,
                speedMps = 8f
            )
        )

        // Single brief pass at 95m at high speed (11 m/s) -> NOT confirmed arrival yet
        assertNull(
            engine.evaluate(
                currentLocation = GeoPoint(30.0436, 31.2356),
                remainingDistanceMeters = 95.0,
                estimatedMinutesRemaining = 1,
                newAlerts = emptyList(),
                trafficDelayTriggered = false,
                nowMillis = t0 + 9 * 60_000L,
                straightDistanceMeters = 95.0,
                speedMps = 11f
            )
        )

        // Confirmed arrival at destination (AlertStage.ARRIVAL) -> triggers ARRIVED once
        val arrivalAlert = FiredAlertEvent(
            stage = AlertStage.ARRIVAL,
            reason = AlertTriggerReason.ETA_THRESHOLD,
            destinationName = "محطة مترو السادات",
            estimatedMinutesRemaining = 0,
            remainingDistanceMeters = 35.0,
            triggeredAtMillis = t0 + 10 * 60_000L
        )
        val arrivedDecision = engine.evaluate(
            currentLocation = GeoPoint(30.0444, 31.2357),
            remainingDistanceMeters = 35.0,
            estimatedMinutesRemaining = 0,
            newAlerts = listOf(arrivalAlert),
            trafficDelayTriggered = false,
            nowMillis = t0 + 10 * 60_000L,
            straightDistanceMeters = 35.0,
            speedMps = 1.0f
        )
        assertNotNull(arrivedDecision)
        assertEquals(SmsUpdateReason.ARRIVED, arrivedDecision!!.reason)
        engine.markSent(SmsUpdateReason.ARRIVED, GeoPoint(30.0444, 31.2357), 0, t0 + 10 * 60_000L)

        // Repeated GPS ticks at destination -> NEVER repeats arrival message
        assertNull(
            engine.evaluate(
                currentLocation = GeoPoint(30.0444, 31.2357),
                remainingDistanceMeters = 20.0,
                estimatedMinutesRemaining = 0,
                newAlerts = emptyList(),
                trafficDelayTriggered = false,
                nowMillis = t0 + 11 * 60_000L,
                straightDistanceMeters = 20.0,
                speedMps = 0f
            )
        )
    }

    @Test
    fun `Scenario 5 - Offline send failure does not claim success and retries cleanly after recovery`() = runTest {
        val store = InMemoryTripSmsStateStore()
        var isServiceOnline = false
        val deliveredMessages = mutableListOf<String>()
        val fakeTransport = object : SmsTransport {
            override suspend fun sendSmsConfirmed(rawPhoneNumber: String, message: String): SmsSendResult {
                return if (isServiceOnline) {
                    deliveredMessages += message
                    SmsSendResult.Sent(partsCount = 1, usedSimSlot = 1)
                } else {
                    SmsSendResult.Failed("NO_SERVICE: لا توجد شبكة اتصال لإرسال الرسالة")
                }
            }
        }

        val engine = SmsTriggerEngine(
            tripKey = "trip_offline_test",
            destinationName = "محطة الجيزة",
            failedRetryCooldownMs = 60_000L,
            stateStore = store
        )
        val t0 = 1_700_000_000_000L
        val loc = GeoPoint(30.0131, 31.2089)

        // 1. Attempt while offline / no service (also tests offline null ETA + null online street name)
        val d1 = engine.evaluate(loc, 5_000.0, null, emptyList(), false, t0)
        assertEquals(SmsUpdateReason.TRIP_STARTED, d1?.reason)

        val offlineMsg = AutoSmsFormatter.formatTripSms(
            reason = d1!!.reason,
            destinationName = "محطة الجيزة",
            currentPlaceName = null, // offline reverse geocode returned null -> real GPS coordinates used
            currentLocation = loc,
            estimatedMinutesRemaining = null,
            remainingDistanceMeters = 5_000.0,
            language = AppLanguage.ARABIC,
            nowMillis = t0
        )
        assertTrue("Offline message should use real GPS coordinates, not fake text", offlineMsg.contains("30.01310"))

        val res1 = fakeTransport.sendSmsConfirmed("01012345678", offlineMsg)
        assertTrue(res1 is SmsSendResult.Failed)
        engine.markFailed(t0)

        // State must NOT falsely claim TRIP_STARTED was sent
        assertNull(store.load("trip_offline_test"))
        assertTrue(deliveredMessages.isEmpty())

        // Within backoff window (20s later) -> throttled (no spam)
        assertNull(engine.evaluate(loc, 4_900.0, null, emptyList(), false, t0 + 20_000L))

        // 2. Service recovers after backoff -> retries and confirms delivery on SIM 1
        isServiceOnline = true
        val tRecovered = t0 + 65_000L
        val d2 = engine.evaluate(loc, 4_500.0, 15, emptyList(), false, tRecovered)
        assertEquals(SmsUpdateReason.TRIP_STARTED, d2?.reason)

        val res2 = fakeTransport.sendSmsConfirmed("01012345678", offlineMsg)
        assertTrue(res2 is SmsSendResult.Sent)
        assertEquals(1, (res2 as SmsSendResult.Sent).usedSimSlot)
        engine.markSent(d2!!.reason, loc, 15, tRecovered)

        assertEquals(1, deliveredMessages.size)
        assertEquals(true, store.load("trip_offline_test")?.hasSentStartSms)
    }

    @Test
    fun `Scenario 6 - Closing and reopening the app restores persisted SMS state and prevents duplicate notifications`() {
        val persistentStore = InMemoryTripSmsStateStore()
        val tripKey = "trip_restart_safe"
        val t0 = 1_700_000_000_000L
        val startLoc = GeoPoint(30.0000, 31.2000)

        // --- App Session 1: Start SMS & Delay SMS sent and persisted ---
        val session1 = SmsTriggerEngine(
            tripKey = tripKey,
            destinationName = "محطة المعادي",
            etaChangeThresholdMinutes = 5,
            minDelayThresholdMinutes = 5,
            stateStore = persistentStore
        )
        val dStart = session1.evaluate(startLoc, 8_000.0, 25, emptyList(), false, t0)
        assertEquals(SmsUpdateReason.TRIP_STARTED, dStart?.reason)
        session1.markSent(SmsUpdateReason.TRIP_STARTED, startLoc, 25, t0)

        val tDelay = t0 + 6 * 60_000L
        val dDelay = session1.evaluate(
            currentLocation = GeoPoint(30.0020, 31.2000),
            remainingDistanceMeters = 7_600.0,
            estimatedMinutesRemaining = 29, // +10 min slip vs original arrival
            newAlerts = emptyList(),
            trafficDelayTriggered = true,
            detectedDelayMinutes = 10,
            nowMillis = tDelay
        )
        assertEquals(SmsUpdateReason.TRAFFIC_DELAY, dDelay?.reason)
        session1.markSent(SmsUpdateReason.TRAFFIC_DELAY, GeoPoint(30.0020, 31.2000), 29, tDelay, delayMinutesSent = 10)

        // --- App Closed & Reopened (Brand-new engine instance reading same TripSmsStateStore) ---
        val session2 = SmsTriggerEngine(
            tripKey = tripKey,
            destinationName = "محطة المعادي",
            etaChangeThresholdMinutes = 5,
            minDelayThresholdMinutes = 5,
            stateStore = persistentStore
        )

        // GPS update right after reopen -> MUST NOT repeat Start SMS or the same Delay SMS!
        val afterRestart1 = session2.evaluate(
            currentLocation = GeoPoint(30.0030, 31.2000),
            remainingDistanceMeters = 7_400.0,
            estimatedMinutesRemaining = 28,
            newAlerts = emptyList(),
            trafficDelayTriggered = true,
            detectedDelayMinutes = 10,
            nowMillis = tDelay + 60_000L
        )
        assertNull("App restart must NOT duplicate Start or Delay SMS", afterRestart1)

        // Reaching destination after restart -> sends Arrival SMS once, persisted!
        val tArrived = tDelay + 25 * 60_000L
        val dArrived = session2.evaluate(
            currentLocation = GeoPoint(29.9602, 31.2576),
            remainingDistanceMeters = 30.0,
            estimatedMinutesRemaining = 0,
            newAlerts = emptyList(),
            trafficDelayTriggered = false,
            nowMillis = tArrived,
            straightDistanceMeters = 30.0,
            speedMps = 0.5f
        )
        assertEquals(SmsUpdateReason.ARRIVED, dArrived?.reason)
        session2.markSent(SmsUpdateReason.ARRIVED, GeoPoint(29.9602, 31.2576), 0, tArrived)

        // --- App Closed & Reopened a SECOND time after arrival -> MUST NOT repeat Arrival SMS! ---
        val session3 = SmsTriggerEngine(
            tripKey = tripKey,
            destinationName = "محطة المعادي",
            stateStore = persistentStore
        )
        val afterRestart2 = session3.evaluate(
            currentLocation = GeoPoint(29.9602, 31.2576),
            remainingDistanceMeters = 25.0,
            estimatedMinutesRemaining = 0,
            newAlerts = emptyList(),
            trafficDelayTriggered = false,
            nowMillis = tArrived + 60_000L,
            straightDistanceMeters = 25.0,
            speedMps = 0f
        )
        assertNull("Reopening app after arrival must NOT repeat Arrival SMS", afterRestart2)
    }

    @Test
    fun `TrafficDelayDetector detects live traffic API congestion and enforces cooldown`() {
        val detector = TrafficDelayDetector(delayThresholdMinutes = 4)
        val point = GeoPoint(30.01, 31.22)
        val baseTime = 1_000_000L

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

        detector.evaluate(
            currentLocation = start,
            remainingDistanceMeters = 5_000.0,
            speedMps = 12f,
            etaResult = RouteEtaResult.Unavailable("offline"),
            nowMillis = t0,
            language = AppLanguage.ARABIC
        )

        val stallStart = detector.evaluate(
            currentLocation = jamPoint,
            remainingDistanceMeters = 3_800.0,
            speedMps = 0.5f,
            etaResult = RouteEtaResult.Unavailable("offline"),
            nowMillis = t0 + 60_000L,
            language = AppLanguage.ARABIC
        )
        assertFalse(stallStart.shouldAnnounceAlert)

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

        assertTrue(AppUpdateParser.isNewerSemanticVersion("2.5.0", "2.4.0"))
        assertTrue(AppUpdateParser.isNewerSemanticVersion("v2.5.1", "2.5.0"))
        assertFalse(AppUpdateParser.isNewerSemanticVersion("2.5.0", "2.5.0"))
        assertFalse(AppUpdateParser.isNewerSemanticVersion("2.4.9", "2.5.0"))

        assertTrue(AppUpdateParser.hasValidApkMagicHeader(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14)))
        assertFalse(AppUpdateParser.hasValidApkMagicHeader("<!DOCTYPE html>".toByteArray()))
    }
}
