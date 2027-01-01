package com.rafiqalmahatta.app.domain.engine

import com.rafiqalmahatta.app.domain.model.AlertStage
import com.rafiqalmahatta.app.domain.model.AlertTriggerReason
import com.rafiqalmahatta.app.domain.model.GeoPoint
import com.rafiqalmahatta.app.domain.model.SavedPlace
import com.rafiqalmahatta.app.domain.model.TrackingMode
import com.rafiqalmahatta.app.domain.model.TripConfig
import com.rafiqalmahatta.app.domain.routing.RouteEtaResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertTriggerEngineTest {

    private val destination = SavedPlace(
        id = 1L,
        name = "محطة مترو الشهداء",
        latitude = 30.0619,
        longitude = 31.2461
    )

    private fun defaultConfig(
        leadMin: Int = 5,
        preMin: Int? = 10,
        finalMin: Int? = 2,
        offlineRadiusMeters: Int = 1000,
        periodicEnabled: Boolean = false,
        periodicIntervalMin: Int = 3
    ) = TripConfig(
        destination = destination,
        leadTimeMinutes = leadMin,
        preAlertMinutes = preMin,
        finalAlertMinutes = finalMin,
        offlineRadiusMeters = offlineRadiusMeters,
        periodicAnnouncementEnabled = periodicEnabled,
        periodicAnnouncementIntervalMinutes = periodicIntervalMin
    )

    private fun pointSouthOfDestination(metersSouth: Double): GeoPoint {
        val deltaLat = metersSouth / 111_320.0
        return GeoPoint(destination.latitude - deltaLat, destination.longitude)
    }

    @Test
    fun onlineEta_triggersPrePrimaryFinalAndArrivalInOrder() {
        val engine = AlertTriggerEngine(defaultConfig())
        var now = 1_000L

        val r1 = engine.evaluate(
            currentLocation = pointSouthOfDestination(6000.0),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 900, distanceMeters = 6000.0),
            nowMillis = now
        )
        assertTrue(r1.newAlerts.isEmpty())
        assertEquals(TrackingMode.ONLINE_ETA, r1.trackingMode)

        now += 30_000L
        val r2 = engine.evaluate(
            currentLocation = pointSouthOfDestination(3500.0),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 600, distanceMeters = 3500.0),
            nowMillis = now
        )
        assertEquals(1, r2.newAlerts.size)
        assertEquals(AlertStage.PRE_ALERT, r2.newAlerts[0].stage)
        assertEquals(AlertTriggerReason.ETA_THRESHOLD, r2.newAlerts[0].reason)

        now += 30_000L
        val r3 = engine.evaluate(
            currentLocation = pointSouthOfDestination(1800.0),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 290, distanceMeters = 1800.0),
            nowMillis = now
        )
        assertEquals(1, r3.newAlerts.size)
        assertEquals(AlertStage.PRIMARY_ALERT, r3.newAlerts[0].stage)

        now += 30_000L
        val r4 = engine.evaluate(
            currentLocation = pointSouthOfDestination(600.0),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 115, distanceMeters = 600.0),
            nowMillis = now
        )
        assertEquals(1, r4.newAlerts.size)
        assertEquals(AlertStage.FINAL_ALERT, r4.newAlerts[0].stage)

        now += 30_000L
        val r5 = engine.evaluate(
            currentLocation = pointSouthOfDestination(80.0),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 15, distanceMeters = 80.0),
            nowMillis = now
        )
        assertEquals(1, r5.newAlerts.size)
        assertEquals(AlertStage.ARRIVAL, r5.newAlerts[0].stage)
    }

    @Test
    fun deduplication_preventsRepeatedAlertsWhenEtaJitterCrossesThreshold() {
        val engine = AlertTriggerEngine(defaultConfig())
        var now = 1_000L

        val first = engine.evaluate(
            currentLocation = pointSouthOfDestination(1700.0),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 295, distanceMeters = 1700.0),
            nowMillis = now
        )
        assertEquals(1, first.newAlerts.size)
        assertEquals(AlertStage.PRIMARY_ALERT, first.newAlerts[0].stage)

        now += 10_000L
        val bounceUp = engine.evaluate(
            currentLocation = pointSouthOfDestination(1650.0),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 360, distanceMeters = 1650.0),
            nowMillis = now
        )
        assertTrue(bounceUp.newAlerts.isEmpty())

        now += 10_000L
        val bounceDown = engine.evaluate(
            currentLocation = pointSouthOfDestination(1500.0),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 280, distanceMeters = 1500.0),
            nowMillis = now
        )
        assertTrue("PRIMARY_ALERT must be deduplicated across jitter", bounceDown.newAlerts.isEmpty())
    }

    @Test
    fun offlineFallback_switchesModeAndTriggersByHaversineDistance() {
        val engine = AlertTriggerEngine(defaultConfig(offlineRadiusMeters = 1000))
        var now = 1_000L

        val online = engine.evaluate(
            currentLocation = pointSouthOfDestination(4000.0),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 900, distanceMeters = 4000.0),
            nowMillis = now
        )
        assertEquals(TrackingMode.ONLINE_ETA, online.trackingMode)
        assertFalse(online.modeSwitched)

        now += 15_000L
        val offline = engine.evaluate(
            currentLocation = pointSouthOfDestination(950.0),
            etaResult = RouteEtaResult.Unavailable("Tunnel / no network"),
            nowMillis = now
        )
        assertEquals(TrackingMode.OFFLINE_DISTANCE, offline.trackingMode)
        assertTrue("Mode switch should be flagged", offline.modeSwitched)
        assertNull(offline.estimatedMinutesRemaining)
        assertEquals(1, offline.newAlerts.size)
        assertEquals(AlertStage.PRIMARY_ALERT, offline.newAlerts[0].stage)
        assertEquals(AlertTriggerReason.OFFLINE_DISTANCE_FALLBACK, offline.newAlerts[0].reason)

        now += 15_000L
        val restored = engine.evaluate(
            currentLocation = pointSouthOfDestination(850.0),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 240, distanceMeters = 850.0),
            nowMillis = now
        )
        assertEquals(TrackingMode.ONLINE_ETA, restored.trackingMode)
        assertTrue(restored.modeSwitched)
        assertTrue("Already fired PRIMARY_ALERT should not repeat after reconnect", restored.newAlerts.isEmpty())
    }

    @Test
    fun geofenceEntry_firesOnceAndDeduplicatesSubsequentCalls() {
        val engine = AlertTriggerEngine(defaultConfig(offlineRadiusMeters = 1000))

        val firstEvent = engine.onGeofenceEntered(nowMillis = 5_000L)
        assertNotNull(firstEvent)
        assertEquals(AlertStage.PRIMARY_ALERT, firstEvent!!.stage)
        assertEquals(AlertTriggerReason.GEOFENCE_ENTRY, firstEvent.reason)

        val duplicateEvent = engine.onGeofenceEntered(nowMillis = 8_000L)
        assertNull("Duplicate geofence entry must be ignored", duplicateEvent)
    }

    @Test
    fun snooze_suppressesAlertsDuringWindowAndFiresReminderWhenExpired() {
        val engine = AlertTriggerEngine(defaultConfig())
        var now = 10_000L

        val primary = engine.evaluate(
            currentLocation = pointSouthOfDestination(1800.0),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 290, distanceMeters = 1800.0),
            nowMillis = now
        )
        assertEquals(1, primary.newAlerts.size)

        val snoozeUntil = engine.snooze(nowMillis = now, durationMillis = 120_000L)
        assertEquals(now + 120_000L, snoozeUntil)

        now += 60_000L
        val duringSnooze = engine.evaluate(
            currentLocation = pointSouthOfDestination(700.0),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 120, distanceMeters = 700.0),
            nowMillis = now
        )
        assertTrue(duringSnooze.isSnoozed)
        assertTrue(duringSnooze.newAlerts.isEmpty())

        now += 65_000L
        val afterSnooze = engine.evaluate(
            currentLocation = pointSouthOfDestination(500.0),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 100, distanceMeters = 500.0),
            nowMillis = now
        )
        assertFalse(afterSnooze.isSnoozed)
        assertTrue(afterSnooze.newAlerts.any { it.stage == AlertStage.SNOOZE_REMINDER })
        assertTrue(afterSnooze.newAlerts.any { it.stage == AlertStage.FINAL_ALERT })
    }

    @Test
    fun periodicLocationAnnouncement_firesAtConfiguredIntervalAndRespectsToggleAndSnooze() {
        val engine = AlertTriggerEngine(
            defaultConfig(periodicEnabled = true, periodicIntervalMin = 2)
        )
        var now = 10_000L

        // First evaluation with periodic enabled speaks initial place update
        val r1 = engine.evaluate(
            currentLocation = pointSouthOfDestination(7000.0),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 1200, distanceMeters = 7000.0),
            nowMillis = now
        )
        assertTrue("Initial periodic announcement should fire", r1.shouldSpeakPeriodicLocation)

        // 1 minute later (< 2 min interval) -> must NOT speak again yet
        now += 60_000L
        val r2 = engine.evaluate(
            currentLocation = pointSouthOfDestination(6500.0),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 1100, distanceMeters = 6500.0),
            nowMillis = now
        )
        assertFalse("Should wait for 2-minute interval", r2.shouldSpeakPeriodicLocation)

        // 2 minutes after first -> fires again
        now += 60_000L
        val r3 = engine.evaluate(
            currentLocation = pointSouthOfDestination(6000.0),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 1000, distanceMeters = 6000.0),
            nowMillis = now
        )
        assertTrue("Should speak after 2 minutes elapsed", r3.shouldSpeakPeriodicLocation)

        // Live disable mid-trip -> never speaks even after interval passes
        engine.updatePeriodicAnnouncement(enabled = false)
        now += 180_000L
        val r4 = engine.evaluate(
            currentLocation = pointSouthOfDestination(5200.0),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 900, distanceMeters = 5200.0),
            nowMillis = now
        )
        assertFalse("Disabled periodic speech must stay silent", r4.shouldSpeakPeriodicLocation)
    }

    @Test
    fun extraWakeUpMilestones_fireInOrderAndDeduplicateCleanly() {
        val engine = AlertTriggerEngine(
            defaultConfig(leadMin = 5, preMin = 10, finalMin = 2).copy(
                extraAlertMinutes = listOf(15, 8, 3, 1)
            )
        )
        var now = 1_000L

        // 15 min -> EXTRA_ALERT (15)
        val at15 = engine.evaluate(
            currentLocation = pointSouthOfDestination(5500.0),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 900, distanceMeters = 5500.0),
            nowMillis = now
        )
        assertEquals(1, at15.newAlerts.size)
        assertEquals(AlertStage.EXTRA_ALERT, at15.newAlerts[0].stage)
        assertEquals(15, at15.newAlerts[0].thresholdMinutes)

        // Jitter at 14.5 min -> must NOT re-fire 15
        now += 15_000L
        val jitter15 = engine.evaluate(
            currentLocation = pointSouthOfDestination(5300.0),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 870, distanceMeters = 5300.0),
            nowMillis = now
        )
        assertTrue(jitter15.newAlerts.isEmpty())

        // 10 min -> PRE_ALERT
        now += 30_000L
        val at10 = engine.evaluate(
            currentLocation = pointSouthOfDestination(3500.0),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 600, distanceMeters = 3500.0),
            nowMillis = now
        )
        assertEquals(AlertStage.PRE_ALERT, at10.newAlerts[0].stage)

        // 8 min -> EXTRA_ALERT (8)
        now += 30_000L
        val at8 = engine.evaluate(
            currentLocation = pointSouthOfDestination(2700.0),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 480, distanceMeters = 2700.0),
            nowMillis = now
        )
        assertEquals(AlertStage.EXTRA_ALERT, at8.newAlerts[0].stage)
        assertEquals(8, at8.newAlerts[0].thresholdMinutes)

        // 5 min -> PRIMARY_ALERT
        now += 30_000L
        val at5 = engine.evaluate(
            currentLocation = pointSouthOfDestination(1800.0),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 300, distanceMeters = 1800.0),
            nowMillis = now
        )
        assertEquals(AlertStage.PRIMARY_ALERT, at5.newAlerts[0].stage)

        // 3 min -> EXTRA_ALERT (3)
        now += 30_000L
        val at3 = engine.evaluate(
            currentLocation = pointSouthOfDestination(1000.0),
            etaResult = RouteEtaResult.OnlineEta(etaSeconds = 180, distanceMeters = 1000.0),
            nowMillis = now
        )
        assertEquals(AlertStage.EXTRA_ALERT, at3.newAlerts[0].stage)
        assertEquals(3, at3.newAlerts[0].thresholdMinutes)
    }

    @Test
    fun adaptivePollingInterval_tightensAsUserApproachesDestination() {
        assertEquals(30_000L, AlertTriggerEngine.computeAdaptivePollingIntervalMs(15_000.0, 35))
        assertEquals(15_000L, AlertTriggerEngine.computeAdaptivePollingIntervalMs(6_000.0, 14))
        assertEquals(7_000L, AlertTriggerEngine.computeAdaptivePollingIntervalMs(2_000.0, 8))
        assertEquals(3_000L, AlertTriggerEngine.computeAdaptivePollingIntervalMs(600.0, 3))
        assertEquals(3_000L, AlertTriggerEngine.computeAdaptivePollingIntervalMs(800.0, null))
        assertEquals(30_000L, AlertTriggerEngine.computeAdaptivePollingIntervalMs(14_000.0, null))
    }
}
