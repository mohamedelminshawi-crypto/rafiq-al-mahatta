package com.rafiqalmahatta.app.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SavedPlaceDao {
    @Query("SELECT * FROM saved_places ORDER BY isFavorite DESC, lastUsedAtMillis DESC, id ASC")
    fun observeAll(): Flow<List<SavedPlaceEntity>>

    @Query("SELECT * FROM saved_places WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): SavedPlaceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SavedPlaceEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<SavedPlaceEntity>)

    @Delete
    suspend fun delete(entity: SavedPlaceEntity)

    @Query("UPDATE saved_places SET lastUsedAtMillis = :timestamp WHERE id = :id")
    suspend fun markUsed(id: Long, timestamp: Long)

    @Query("SELECT COUNT(*) FROM saved_places")
    suspend fun count(): Int
}

@Dao
interface TripHistoryDao {
    @Query("SELECT * FROM trip_history ORDER BY startedAtMillis DESC LIMIT :limit")
    fun observeRecent(limit: Int = 25): Flow<List<TripHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: TripHistoryEntity): Long

    @Query("DELETE FROM trip_history")
    suspend fun clearAll()
}

@Dao
interface AlertPreferencesDao {
    @Query("SELECT * FROM alert_preferences WHERE id = 1 LIMIT 1")
    fun observe(): Flow<AlertPreferencesEntity?>

    @Query("SELECT * FROM alert_preferences WHERE id = 1 LIMIT 1")
    suspend fun getOnce(): AlertPreferencesEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AlertPreferencesEntity)
}

@Dao
interface TripContactDao {
    @Query("SELECT * FROM trip_contacts ORDER BY isEnabled DESC, createdAtMillis ASC, id ASC")
    fun observeAll(): Flow<List<TripContactEntity>>

    @Query("SELECT * FROM trip_contacts ORDER BY isEnabled DESC, createdAtMillis ASC, id ASC")
    suspend fun getAllOnce(): List<TripContactEntity>

    @Query("SELECT * FROM trip_contacts WHERE isEnabled = 1 ORDER BY createdAtMillis ASC, id ASC")
    suspend fun getEnabledOnce(): List<TripContactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: TripContactEntity): Long

    @Query("UPDATE trip_contacts SET isEnabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Delete
    suspend fun delete(entity: TripContactEntity)
}
