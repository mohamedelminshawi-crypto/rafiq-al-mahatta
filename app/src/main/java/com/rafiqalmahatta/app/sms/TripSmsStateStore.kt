package com.rafiqalmahatta.app.sms

import android.content.Context

/**
 * Snapshot of sent trip-SMS deduplication state persisted across app/service restarts.
 */
data class PersistedTripSmsState(
    val tripKey: String,
    val destinationName: String,
    val hasSentStartSms: Boolean = false,
    val hasSentQuarterSms: Boolean = false,
    val hasSentHalfSms: Boolean = false,
    val hasSentApproachingSms: Boolean = false,
    val hasSentArrivedSms: Boolean = false,
    val delaySmsCount: Int = 0,
    val lastSentDelayMinutes: Int = 0,
    val lastSentExpectedArrivalMillis: Long? = null,
    val lastDelaySmsAtMillis: Long = 0L,
    val lastDistanceSmsAtMillis: Long = 0L,
    val lastSentLat: Double? = null,
    val lastSentLng: Double? = null,
    val sentRecipientEventKeys: Set<String> = emptySet(),
    val updatedAtMillis: Long = 0L
)

/**
 * Persistence abstraction for sent trip SMS state so closing/reopening the app or restarting
 * the foreground service never causes duplicate start, 25%, 50%, delay, or arrival messages.
 */
interface TripSmsStateStore {
    fun load(tripKey: String): PersistedTripSmsState?
    fun save(state: PersistedTripSmsState)
    fun clear(tripKey: String? = null)
}

/**
 * Pure-Kotlin in-memory store for deterministic JVM unit tests (including simulated restarts).
 */
class InMemoryTripSmsStateStore : TripSmsStateStore {
    private val map = mutableMapOf<String, PersistedTripSmsState>()

    override fun load(tripKey: String): PersistedTripSmsState? = map[tripKey]

    override fun save(state: PersistedTripSmsState) {
        map[state.tripKey] = state
    }

    override fun clear(tripKey: String?) {
        if (tripKey == null) {
            map.clear()
        } else {
            map.remove(tripKey)
        }
    }
}

/**
 * SharedPreferences-backed persistence store for active trip SMS states.
 * Survives process death, app swipe-close, and service restarts without touching Room schema.
 */
class SharedPreferencesTripSmsStateStore(context: Context) : TripSmsStateStore {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun load(tripKey: String): PersistedTripSmsState? {
        val storedKey = prefs.getString(KEY_TRIP_KEY, null) ?: return null
        if (storedKey != tripKey) return null
        val updatedAt = prefs.getLong(KEY_UPDATED_AT, 0L)
        if (updatedAt > 0L && (System.currentTimeMillis() - updatedAt) > MAX_SESSION_AGE_MS) {
            clear()
            return null
        }
        return PersistedTripSmsState(
            tripKey = storedKey,
            destinationName = prefs.getString(KEY_DEST_NAME, "").orEmpty(),
            hasSentStartSms = prefs.getBoolean(KEY_SENT_START, false),
            hasSentQuarterSms = prefs.getBoolean(KEY_SENT_QUARTER, false),
            hasSentHalfSms = prefs.getBoolean(KEY_SENT_HALF, false),
            hasSentApproachingSms = prefs.getBoolean(KEY_SENT_APPROACHING, false),
            hasSentArrivedSms = prefs.getBoolean(KEY_SENT_ARRIVED, false),
            delaySmsCount = prefs.getInt(KEY_DELAY_COUNT, 0),
            lastSentDelayMinutes = prefs.getInt(KEY_LAST_DELAY_MIN, 0),
            lastSentExpectedArrivalMillis = prefs.getLong(KEY_LAST_ETA_MILLIS, -1L).takeIf { it > 0L },
            lastDelaySmsAtMillis = prefs.getLong(KEY_LAST_DELAY_AT, 0L),
            lastDistanceSmsAtMillis = prefs.getLong(KEY_LAST_DIST_AT, 0L),
            lastSentLat = if (prefs.contains(KEY_LAST_LAT)) java.lang.Double.longBitsToDouble(prefs.getLong(KEY_LAST_LAT, 0L)) else null,
            lastSentLng = if (prefs.contains(KEY_LAST_LNG)) java.lang.Double.longBitsToDouble(prefs.getLong(KEY_LAST_LNG, 0L)) else null,
            sentRecipientEventKeys = prefs.getStringSet(KEY_SENT_EVENT_KEYS, emptySet())?.toSet() ?: emptySet(),
            updatedAtMillis = updatedAt
        )
    }

    override fun save(state: PersistedTripSmsState) {
        prefs.edit().apply {
            putString(KEY_TRIP_KEY, state.tripKey)
            putString(KEY_DEST_NAME, state.destinationName)
            putBoolean(KEY_SENT_START, state.hasSentStartSms)
            putBoolean(KEY_SENT_QUARTER, state.hasSentQuarterSms)
            putBoolean(KEY_SENT_HALF, state.hasSentHalfSms)
            putBoolean(KEY_SENT_APPROACHING, state.hasSentApproachingSms)
            putBoolean(KEY_SENT_ARRIVED, state.hasSentArrivedSms)
            putInt(KEY_DELAY_COUNT, state.delaySmsCount)
            putInt(KEY_LAST_DELAY_MIN, state.lastSentDelayMinutes)
            putLong(KEY_LAST_ETA_MILLIS, state.lastSentExpectedArrivalMillis ?: -1L)
            putLong(KEY_LAST_DELAY_AT, state.lastDelaySmsAtMillis)
            putLong(KEY_LAST_DIST_AT, state.lastDistanceSmsAtMillis)
            putStringSet(KEY_SENT_EVENT_KEYS, state.sentRecipientEventKeys.toSet())
            if (state.lastSentLat != null && state.lastSentLng != null) {
                putLong(KEY_LAST_LAT, java.lang.Double.doubleToRawLongBits(state.lastSentLat))
                putLong(KEY_LAST_LNG, java.lang.Double.doubleToRawLongBits(state.lastSentLng))
            } else {
                remove(KEY_LAST_LAT)
                remove(KEY_LAST_LNG)
            }
            putLong(KEY_UPDATED_AT, state.updatedAtMillis)
        }.commit()
    }

    override fun clear(tripKey: String?) {
        if (tripKey == null || prefs.getString(KEY_TRIP_KEY, null) == tripKey) {
            prefs.edit().clear().commit()
        }
    }

    companion object {
        private const val PREFS_NAME = "rafiq_trip_sms_state"
        private const val MAX_SESSION_AGE_MS = 12L * 60L * 60L * 1000L

        private const val KEY_TRIP_KEY = "trip_key"
        private const val KEY_DEST_NAME = "dest_name"
        private const val KEY_SENT_START = "sent_start"
        private const val KEY_SENT_QUARTER = "sent_quarter"
        private const val KEY_SENT_HALF = "sent_half"
        private const val KEY_SENT_APPROACHING = "sent_approaching"
        private const val KEY_SENT_ARRIVED = "sent_arrived"
        private const val KEY_DELAY_COUNT = "delay_count"
        private const val KEY_LAST_DELAY_MIN = "last_delay_min"
        private const val KEY_LAST_ETA_MILLIS = "last_eta_millis"
        private const val KEY_LAST_DELAY_AT = "last_delay_at"
        private const val KEY_LAST_DIST_AT = "last_dist_at"
        private const val KEY_LAST_LAT = "last_lat"
        private const val KEY_LAST_LNG = "last_lng"
        private const val KEY_SENT_EVENT_KEYS = "sent_event_keys"
        private const val KEY_UPDATED_AT = "updated_at"
    }
}
