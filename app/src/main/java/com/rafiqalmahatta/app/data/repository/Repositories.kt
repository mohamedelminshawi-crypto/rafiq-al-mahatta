package com.rafiqalmahatta.app.data.repository

import com.rafiqalmahatta.app.data.local.AlertPreferencesDao
import com.rafiqalmahatta.app.data.local.AlertPreferencesEntity
import com.rafiqalmahatta.app.data.local.SavedPlaceDao
import com.rafiqalmahatta.app.data.local.SavedPlaceEntity
import com.rafiqalmahatta.app.data.local.TripHistoryDao
import com.rafiqalmahatta.app.data.local.TripHistoryEntity
import com.rafiqalmahatta.app.domain.model.AlertPreferences
import com.rafiqalmahatta.app.domain.model.SavedPlace
import com.rafiqalmahatta.app.domain.model.TripHistoryEntry
import com.rafiqalmahatta.app.domain.model.TripSnapshot
import com.rafiqalmahatta.app.domain.model.TripState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map

class SavedPlaceRepository(
    private val dao: SavedPlaceDao
) {
    val savedPlaces: Flow<List<SavedPlace>> =
        dao.observeAll().map { entities -> entities.map { it.toDomain() } }

    suspend fun getById(id: Long): SavedPlace? = dao.getById(id)?.toDomain()

    suspend fun save(place: SavedPlace): Long =
        dao.upsert(SavedPlaceEntity.fromDomain(place))

    suspend fun delete(place: SavedPlace) =
        dao.delete(SavedPlaceEntity.fromDomain(place))

    suspend fun toggleFavorite(place: SavedPlace) {
        dao.upsert(SavedPlaceEntity.fromDomain(place.copy(isFavorite = !place.isFavorite)))
    }

    suspend fun markUsed(placeId: Long, nowMillis: Long = System.currentTimeMillis()) {
        if (placeId > 0L) {
            dao.markUsed(placeId, nowMillis)
        }
    }
}

class AlertPreferencesRepository(
    private val dao: AlertPreferencesDao
) {
    val preferences: Flow<AlertPreferences> =
        dao.observe().map { it?.toDomain() ?: AlertPreferences() }

    suspend fun getCurrent(): AlertPreferences =
        dao.getOnce()?.toDomain() ?: AlertPreferences()

    suspend fun update(transform: (AlertPreferences) -> AlertPreferences) {
        val updated = transform(getCurrent())
        dao.upsert(AlertPreferencesEntity.fromDomain(updated))
    }
}

class TripHistoryRepository(
    private val dao: TripHistoryDao
) {
    val recentTrips: Flow<List<TripHistoryEntry>> =
        dao.observeRecent().map { list -> list.map { it.toDomain() } }

    suspend fun record(entry: TripHistoryEntry): Long =
        dao.insert(TripHistoryEntity.fromDomain(entry))

    suspend fun clearAll() = dao.clearAll()
}

/**
 * Process-scoped state holder connecting [com.rafiqalmahatta.app.service.TripTrackingService]
 * with Compose ViewModels without leaking Activity references.
 */
class ActiveTripRepository {
    private val _tripState = MutableStateFlow<TripState>(TripState.Idle)
    val tripState: StateFlow<TripState> = _tripState.asStateFlow()

    /**
     * Discrete high-value accessibility events (trip started, mode switched, alert fired,
     * snoozed, stopped) — never emitted on routine GPS ticks so TalkBack is not spammed.
     */
    private val _accessibilityEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val accessibilityEvents: SharedFlow<String> = _accessibilityEvents.asSharedFlow()

    fun setActive(snapshot: TripSnapshot) {
        _tripState.value = TripState.Active(snapshot)
    }

    fun updateSnapshot(transform: (TripSnapshot) -> TripSnapshot) {
        val current = _tripState.value
        if (current is TripState.Active) {
            _tripState.value = TripState.Active(transform(current.snapshot))
        }
    }

    fun setIdle() {
        _tripState.value = TripState.Idle
    }

    fun emitAccessibilityAnnouncement(message: String) {
        _accessibilityEvents.tryEmit(message)
    }
}
