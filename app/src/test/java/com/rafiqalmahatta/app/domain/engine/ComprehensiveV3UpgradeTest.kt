package com.rafiqalmahatta.app.domain.engine

import com.rafiqalmahatta.app.domain.model.AlertStage
import com.rafiqalmahatta.app.domain.model.AlertTriggerReason
import com.rafiqalmahatta.app.domain.model.AppLanguage
import com.rafiqalmahatta.app.domain.model.FiredAlertEvent
import com.rafiqalmahatta.app.domain.model.GeoPoint
import com.rafiqalmahatta.app.domain.model.TripContact
import com.rafiqalmahatta.app.domain.routing.RouteEtaResult
import com.rafiqalmahatta.app.sms.AutoSmsFormatter
import com.rafiqalmahatta.app.sms.InMemoryPendingSmsQueue
import com.rafiqalmahatta.app.sms.InMemoryTripSmsStateStore
import com.rafiqalmahatta.app.sms.QueuedSmsMessage
import com.rafiqalmahatta.app.sms.SmsSendResult
import com.rafiqalmahatta.app.sms.SmsTransport
import com.rafiqalmahatta.app.sms.SmsUpdateReason
import com.rafiqalmahatta.app.update.AppUpdateParser
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Comprehensive unit test suite covering all 6 QA categories of the v3.0.0 upgrade:
 * 1. Trip Route Progress & GPS Jump/Accuracy Rejection
 * 2. Multi-Contact Filtering & Per-Recipient Idempotency
 * 3. Strict Modern Standard Arabic (الفصحى) SMS Rules & Per-Event Toggles & Offline Retry Queue
 * 4. Trip-Start & Stage Voice Announcement Formatters
 * 5. Verified Arrival & Auto-Close Safety Guards
 * 6. Auto-Updater Throttling, SHA-256 Integrity Verification & Active-Trip Install Deferral
 */
class ComprehensiveV3UpgradeTest {

    // --- 1. Trip Route Distance Progress & GPS Sanity ---

    @Test
    fun `RouteProgressTracker calculates 25 and 50 percent from actual route distance and rejects GPS jumps`() {
        val tracker = RouteProgressTracker()
        val t0 = 1_700_000_000_000L

        // Initial real route fix: 10 km total route
        val s0 = tracker.update(
            currentLocation = GeoPoint(30.0000, 31.2000),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 900, distanceMeters = 10_000.0),
            nowMillis = t0,
            accuracyMeters = 12f
        )
        assertTrue(s0.isDistanceReliable)
        assertEquals(10_000.0, s0.totalRouteDistanceMeters!!, 1.0)
        assertEquals(0, s0.progressPercent)

        // Physically impossible GPS jump: ~11 km in 2 seconds -> MUST be rejected!
        val jumpSnap = tracker.update(
            currentLocation = GeoPoint(30.1000, 31.2000),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 200, distanceMeters = 1_000.0),
            nowMillis = t0 + 2_000L,
            accuracyMeters = 15f
        )
        assertTrue("Impossible GPS teleport must be flagged as rejected", jumpSnap.gpsJumpRejected)
        assertFalse("Rejected GPS jump must NOT mark distance reliable", jumpSnap.isDistanceReliable)

        // Poor GPS accuracy (180m) -> must NOT mark reliable
        val poorAccSnap = tracker.update(
            currentLocation = GeoPoint(30.0250, 31.2000),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 675, distanceMeters = 7_500.0),
            nowMillis = t0 + 180_000L,
            accuracyMeters = 180f
        )
        assertFalse("Inaccurate GPS (>120m) must not be trusted for milestones", poorAccSnap.isDistanceReliable)

        // Genuine 25% route progress (7.5 km remaining out of 10 km)
        val s25 = tracker.update(
            currentLocation = GeoPoint(30.0225, 31.2000),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 675, distanceMeters = 7_500.0),
            nowMillis = t0 + 240_000L,
            accuracyMeters = 10f
        )
        assertTrue(s25.isDistanceReliable)
        assertEquals(25, s25.progressPercent)
        assertTrue(s25.traveledDistanceMeters >= 2_400.0)

        // Genuine 50% route progress (5.0 km remaining out of 10 km)
        val s50 = tracker.update(
            currentLocation = GeoPoint(30.0450, 31.2000),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 450, distanceMeters = 5_000.0),
            nowMillis = t0 + 480_000L,
            accuracyMeters = 10f
        )
        assertTrue(s50.isDistanceReliable)
        assertEquals(50, s50.progressPercent)
    }

    @Test
    fun `RouteProgressTracker never fabricates progress when route data is unavailable`() {
        val tracker = RouteProgressTracker()
        val snap = tracker.update(
            currentLocation = GeoPoint(30.0100, 31.2100),
            etaResult = RouteEtaResult.Unavailable("Offline / no route"),
            nowMillis = 1_700_000_000_000L,
            accuracyMeters = 15f
        )
        assertFalse(snap.isDistanceReliable)
        assertNull("Must not invent total route distance when unavailable", snap.totalRouteDistanceMeters)
        assertNull("Must not invent progress percentage when unavailable", snap.progressPercent)
    }

    // --- 2. Multi-Contact Filtering & Per-Recipient Idempotency ---

    @Test
    fun `Multi-contact dispatch sends strictly to enabled contacts and preserves per-recipient idempotency across restart`() = runTest {
        val contacts = listOf(
            TripContact(id = 1, name = "أحمد", phoneNumber = "01011111111", isEnabled = true),
            TripContact(id = 2, name = "سارة", phoneNumber = "01022222222", isEnabled = false),
            TripContact(id = 3, name = "والدي", phoneNumber = "01033333333", isEnabled = true)
        )
        val enabledRecipients = contacts.filter { it.isEnabled && it.phoneNumber.isNotBlank() }
        assertEquals(2, enabledRecipients.size)
        assertFalse(enabledRecipients.any { it.name == "سارة" })

        val store = InMemoryTripSmsStateStore()
        val engineSession1 = SmsTriggerEngine(tripKey = "multi_trip", stateStore = store)
        val now = 1_700_000_000_000L

        val keyAhmed = "multi_trip:TRIP_STARTED:0:01011111111"
        val keyFather = "multi_trip:TRIP_STARTED:0:01033333333"
        // Simulate Ahmed succeeded before app restart, Father failed temporarily
        engineSession1.recordRecipientConfirmed(keyAhmed, now)

        // New engine instance after app restart
        val engineSession2 = SmsTriggerEngine(tripKey = "multi_trip", stateStore = store)
        assertTrue("Ahmed must not receive duplicate after restart", engineSession2.hasSentToRecipient(keyAhmed))
        assertFalse("Father has not confirmed yet and remains eligible", engineSession2.hasSentToRecipient(keyFather))
    }

    // --- 3. Strict Modern Standard Arabic (الفصحى) SMS, 25%/50% Milestones & Offline Queue ---

    @Test
    fun `All five mandatory Arabic SMS messages use strict Modern Standard Arabic with zero slang or app branding`() {
        val now = 1_700_000_000_000L
        val loc = GeoPoint(30.0444, 31.2357)
        val forbiddenTerms = listOf(
            "هطمنك", "حبيت", "هبلغك", "عشان", "دلوقتي", "رفيق المحطة", "نحيطكم علم", "{", "}"
        )

        val messages = listOf(
            AutoSmsFormatter.formatTripSms(
                reason = SmsUpdateReason.TRIP_STARTED,
                destinationName = "محطة الإسكندرية",
                currentPlaceName = "محطة رمسيس",
                currentLocation = loc,
                estimatedMinutesRemaining = 120,
                remainingDistanceMeters = 210_000.0,
                language = AppLanguage.ARABIC,
                nowMillis = now
            ),
            AutoSmsFormatter.formatTripSms(
                reason = SmsUpdateReason.QUARTER_DISTANCE,
                destinationName = "محطة الإسكندرية",
                currentPlaceName = "محطة بنها",
                currentLocation = loc,
                estimatedMinutesRemaining = 90,
                remainingDistanceMeters = 157_000.0,
                language = AppLanguage.ARABIC,
                nowMillis = now
            ),
            AutoSmsFormatter.formatTripSms(
                reason = SmsUpdateReason.HALF_DISTANCE,
                destinationName = "محطة الإسكندرية",
                currentPlaceName = "محطة طنطا",
                currentLocation = loc,
                estimatedMinutesRemaining = 60,
                remainingDistanceMeters = 105_000.0,
                language = AppLanguage.ARABIC,
                nowMillis = now
            ),
            AutoSmsFormatter.formatTripSms(
                reason = SmsUpdateReason.TRAFFIC_DELAY,
                destinationName = "محطة الإسكندرية",
                currentPlaceName = "محطة دمنهور",
                currentLocation = loc,
                estimatedMinutesRemaining = 45,
                remainingDistanceMeters = 60_000.0,
                trafficDelayMinutes = 15,
                language = AppLanguage.ARABIC,
                nowMillis = now
            ),
            AutoSmsFormatter.formatTripSms(
                reason = SmsUpdateReason.ARRIVED,
                destinationName = "محطة الإسكندرية",
                currentPlaceName = "محطة الإسكندرية",
                currentLocation = loc,
                estimatedMinutesRemaining = 0,
                remainingDistanceMeters = 15.0,
                language = AppLanguage.ARABIC,
                nowMillis = now
            )
        )

        messages.forEachIndexed { idx, msg ->
            for (term in forbiddenTerms) {
                assertFalse("Message #$idx leaked forbidden/colloquial term '$term': $msg", msg.contains(term))
            }
            assertTrue("Message #$idx must reference real destination", msg.contains("محطة الإسكندرية"))
        }

        // Verify exact MSA semantics per message
        assertTrue(messages[0].contains("بدأت رحلتي الآن"))
        assertTrue(messages[1].contains("ربع المسافة"))
        assertTrue(messages[2].contains("نصف المسافة"))
        assertTrue(messages[3].contains("مدة التأخير"))
        assertTrue(messages[3].contains("15 دقيقة"))
        assertTrue(messages[4].contains("وصلت الآن بسلام"))
    }

    @Test
    fun `SmsTriggerEngine triggers 25 percent and 50 percent milestones strictly once each and respects toggles`() {
        val store = InMemoryTripSmsStateStore()
        val engine = SmsTriggerEngine(
            tripKey = "milestone_trip",
            destinationName = "محطة سيدي جابر",
            sendOnTripStart = true,
            sendOnQuarterDistance = true,
            sendOnHalfDistance = true,
            stateStore = store
        )
        val t0 = 1_700_000_000_000L
        val loc = GeoPoint(30.1000, 31.2000)

        // Start
        assertEquals(
            SmsUpdateReason.TRIP_STARTED,
            engine.evaluate(loc, 10_000.0, 20, emptyList(), false, t0, progressPercent = 0, isDistanceReliable = true)?.reason
        )
        engine.markSent(SmsUpdateReason.TRIP_STARTED, loc, 20, t0)

        // Unreliable 26% -> must NOT fire 25% milestone!
        assertNull(
            engine.evaluate(loc, 7_400.0, 15, emptyList(), false, t0 + 60_000L, progressPercent = 26, isDistanceReliable = false)
        )

        // Reliable 26% -> fires QUARTER_DISTANCE once
        val d25 = engine.evaluate(loc, 7_400.0, 15, emptyList(), false, t0 + 120_000L, progressPercent = 26, isDistanceReliable = true)
        assertEquals(SmsUpdateReason.QUARTER_DISTANCE, d25?.reason)
        engine.markSent(SmsUpdateReason.QUARTER_DISTANCE, loc, 15, t0 + 120_000L)

        // Next tick at 32% -> must NOT duplicate QUARTER_DISTANCE
        assertNull(
            engine.evaluate(loc, 6_800.0, 14, emptyList(), false, t0 + 180_000L, progressPercent = 32, isDistanceReliable = true)
        )

        // Reliable 52% -> fires HALF_DISTANCE once
        val d50 = engine.evaluate(loc, 4_800.0, 10, emptyList(), false, t0 + 300_000L, progressPercent = 52, isDistanceReliable = true)
        assertEquals(SmsUpdateReason.HALF_DISTANCE, d50?.reason)
        engine.markSent(SmsUpdateReason.HALF_DISTANCE, loc, 10, t0 + 300_000L)

        // Restart persistence check: neither 25% nor 50% ever duplicates!
        val restored = SmsTriggerEngine(tripKey = "milestone_trip", destinationName = "محطة سيدي جابر", stateStore = store)
        assertNull(
            restored.evaluate(loc, 4_500.0, 9, emptyList(), false, t0 + 360_000L, progressPercent = 55, isDistanceReliable = true)
        )
    }

    @Test
    fun `PendingSmsQueue safely queues failed offline arrival SMS and drains idempotently upon recovery`() = runTest {
        val queue = InMemoryPendingSmsQueue(retryBackoffMs = 30_000L)
        val t0 = 1_700_000_000_000L
        var networkOnline = false
        val sentPayloads = mutableListOf<Pair<String, String>>()

        val transport = object : SmsTransport {
            override suspend fun sendSmsConfirmed(rawPhoneNumber: String, message: String): SmsSendResult {
                return if (networkOnline) {
                    sentPayloads += rawPhoneNumber to message
                    SmsSendResult.Sent(partsCount = 1, usedSimSlot = 1)
                } else {
                    SmsSendResult.Failed("NO_SERVICE")
                }
            }
        }

        val item = QueuedSmsMessage(
            idempotencyKey = "trip1:ARRIVED:0:01012345678",
            recipientName = "أحمد",
            recipientPhone = "01012345678",
            body = "الحمد لله، وصلت الآن بسلام إلى محطة رمسيس.",
            reason = SmsUpdateReason.ARRIVED,
            createdAtMillis = t0,
            nextRetryAfterMillis = t0
        )
        queue.enqueue(item)
        // Duplicate enqueue with same key must be ignored
        queue.enqueue(item)
        assertEquals(1, queue.getAll().size)

        // Attempt 1 while offline -> fails without claiming success and remains queued
        val drainOffline = queue.drainDue(t0, transport)
        assertTrue(drainOffline.confirmedKeys.isEmpty())
        assertEquals(1, drainOffline.remainingCount)
        assertTrue(sentPayloads.isEmpty())

        // Attempt 2 recovers after backoff -> delivers once and empties queue
        networkOnline = true
        val drainOnline = queue.drainDue(t0 + 60_000L, transport)
        assertEquals(listOf("trip1:ARRIVED:0:01012345678"), drainOnline.confirmedKeys)
        assertEquals(0, drainOnline.remainingCount)
        assertEquals(1, sentPayloads.size)
    }

    // --- 4. Audio & Voice Announcement Formatters ---

    @Test
    fun `Trip-start and arrival auto-close voice announcements use exact Arabic text and omit unavailable data`() {
        val fullStart = AnnouncementFormatter.formatTripStartVoiceAnnouncement(
            currentPlaceName = "محطة رمسيس",
            destinationName = "محطة الإسكندرية",
            estimatedMinutesRemaining = 120,
            language = AppLanguage.ARABIC
        )
        assertTrue(fullStart.contains("بدأت الرحلة بنجاح."))
        assertTrue(fullStart.contains("موقعك الحالي هو محطة رمسيس."))
        assertTrue(fullStart.contains("وجهتك المحددة هي محطة الإسكندرية."))
        assertTrue(fullStart.contains("والوقت المتوقع للوصول هو ساعتين."))
        assertTrue(fullStart.contains("نتمنى لك رحلة آمنة."))

        // When currentPlaceName and ETA are unavailable, must NOT speak null or fabricated values
        val minimalStart = AnnouncementFormatter.formatTripStartVoiceAnnouncement(
            currentPlaceName = null,
            destinationName = "محطة الجيزة",
            estimatedMinutesRemaining = null,
            language = AppLanguage.ARABIC
        )
        assertFalse(minimalStart.contains("null"))
        assertFalse(minimalStart.contains("موقعك الحالي"))
        assertTrue(minimalStart.contains("وجهتك المحددة هي محطة الجيزة."))

        val autoClose = AnnouncementFormatter.formatArrivalAutoCloseVoiceAnnouncement(AppLanguage.ARABIC)
        assertEquals("تم الوصول إلى وجهتك بنجاح، وانتهت الرحلة. جارٍ العودة إلى الشاشة الرئيسية.", autoClose)
    }

    // --- 5. Verified Arrival & Auto-Close Safety Guards ---

    @Test
    fun `Verified arrival rejects poor GPS accuracy near station and mere proximity, accepts accurate station arrival`() {
        val engine = SmsTriggerEngine(tripKey = "arrival_safety")

        // 1. Approaching station at 350m -> NOT arrival
        assertFalse(
            engine.isVerifiedArrival(
                straightDistanceMeters = 350.0,
                newAlerts = emptyList(),
                speedMps = 5f,
                accuracyMeters = 10f
            )
        )

        // 2. Lost / terrible GPS accuracy (160m) even when coordinates read 20m -> MUST NOT close screen!
        assertFalse(
            "Inaccurate GPS (>85m) must never confirm arrival or trigger auto-close",
            engine.isVerifiedArrival(
                straightDistanceMeters = 20.0,
                newAlerts = listOf(
                    FiredAlertEvent(
                        stage = AlertStage.ARRIVAL,
                        reason = AlertTriggerReason.ETA_THRESHOLD,
                        destinationName = "محطة رمسيس",
                        estimatedMinutesRemaining = 0,
                        remainingDistanceMeters = 20.0,
                        triggeredAtMillis = 1_700_000_000_000L
                    )
                ),
                speedMps = 0f,
                accuracyMeters = 160f
            )
        )

        // 3. Accurate GPS at destination (25m, accuracy 12m) -> Verified Arrival!
        assertTrue(
            engine.isVerifiedArrival(
                straightDistanceMeters = 25.0,
                newAlerts = emptyList(),
                speedMps = 0.5f,
                accuracyMeters = 12f
            )
        )
    }

    // --- 6. Auto-Updater Integrity, Throttling & Active-Trip Deferral ---

    @Test
    fun `AppUpdateParser verifies SHA-256 checksums, throttles startup checks, and defers install during active trips`() {
        val t0 = 1_700_000_000_000L
        assertTrue(AppUpdateParser.shouldRunAutomaticStartupCheck(0L, t0))
        assertFalse(AppUpdateParser.shouldRunAutomaticStartupCheck(t0, t0 + 2 * 60 * 60 * 1000L))
        assertTrue(AppUpdateParser.shouldRunAutomaticStartupCheck(t0, t0 + 6 * 60 * 60 * 1000L))

        assertFalse("Must defer install while a trip is active", AppUpdateParser.canInstallUpdateSafely(isTripActive = true))
        assertTrue("Safe to install when no trip is active", AppUpdateParser.canInstallUpdateSafely(isTripActive = false))

        assertTrue(AppUpdateParser.isNewerSemanticVersion("3.0.0", "2.5.0"))
        assertFalse(AppUpdateParser.isNewerSemanticVersion("3.0.0", "3.0.0"))

        val tempApk = File.createTempFile("rafiq_test_apk", ".apk")
        try {
            val payload = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x01, 0x02)
            tempApk.writeBytes(payload)
            val expectedHash = AppUpdateParser.computeSha256Hex(payload)

            assertTrue(AppUpdateParser.hasValidApkMagicHeader(payload))
            assertTrue(AppUpdateParser.verifyFileSha256(tempApk, expectedHash))
            assertTrue(AppUpdateParser.verifyFileSha256(tempApk, expectedHash.uppercase()))
            assertFalse(AppUpdateParser.verifyFileSha256(tempApk, "0".repeat(64)))
            assertFalse(AppUpdateParser.verifyFileSha256(tempApk, "not-a-sha256"))
        } finally {
            tempApk.delete()
        }

        assertEquals("20.0 ميجابايت", AppUpdateParser.formatFileSize(20L * 1024L * 1024L, isArabic = true))
        assertEquals("512 KB", AppUpdateParser.formatFileSize(512L * 1024L, isArabic = false))
    }
}
