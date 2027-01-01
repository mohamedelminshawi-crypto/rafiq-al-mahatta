package com.rafiqalmahatta.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.rafiqalmahatta.app.domain.model.AlertPreferences
import com.rafiqalmahatta.app.domain.model.PlaceCategory

@Database(
    entities = [
        SavedPlaceEntity::class,
        TripHistoryEntity::class,
        AlertPreferencesEntity::class
    ],
    version = 9,
    exportSchema = false
)
abstract class RafiqDatabase : RoomDatabase() {
    abstract fun savedPlaceDao(): SavedPlaceDao
    abstract fun tripHistoryDao(): TripHistoryDao
    abstract fun alertPreferencesDao(): AlertPreferencesDao

    suspend fun seedInitialDataIfEmpty() {
        if (alertPreferencesDao().getOnce() == null) {
            alertPreferencesDao().upsert(
                AlertPreferencesEntity.fromDomain(AlertPreferences())
            )
        }
        if (savedPlaceDao().count() == 0) {
            val now = System.currentTimeMillis()
            savedPlaceDao().insertAll(
                listOf(
                    SavedPlaceEntity(
                        name = "المنزل",
                        address = "المعادي، القاهرة",
                        latitude = 29.9602,
                        longitude = 31.2577,
                        category = PlaceCategory.HOME.name,
                        defaultLeadTimeMinutes = 5,
                        defaultOfflineRadiusMeters = 800,
                        isFavorite = true,
                        lastUsedAtMillis = now
                    ),
                    SavedPlaceEntity(
                        name = "العمل",
                        address = "وسط البلد — ميدان التحرير، القاهرة",
                        latitude = 30.0444,
                        longitude = 31.2357,
                        category = PlaceCategory.WORK.name,
                        defaultLeadTimeMinutes = 10,
                        defaultOfflineRadiusMeters = 1000,
                        isFavorite = true,
                        lastUsedAtMillis = now - 1_000L
                    ),
                    SavedPlaceEntity(
                        name = "محطة مترو الشهداء (رمسيس)",
                        address = "ميدان رمسيس — الخط الأول والثاني",
                        latitude = 30.0619,
                        longitude = 31.2461,
                        category = PlaceCategory.STATION.name,
                        defaultLeadTimeMinutes = 5,
                        defaultOfflineRadiusMeters = 1000,
                        isFavorite = true,
                        lastUsedAtMillis = now - 2_000L
                    ),
                    SavedPlaceEntity(
                        name = "محطة مترو السادات",
                        address = "التحرير — الخط الأول والثاني",
                        latitude = 30.0444,
                        longitude = 31.2357,
                        category = PlaceCategory.STATION.name,
                        defaultLeadTimeMinutes = 5,
                        defaultOfflineRadiusMeters = 900,
                        isFavorite = true,
                        lastUsedAtMillis = now - 3_000L
                    ),
                    SavedPlaceEntity(
                        name = "محطة مترو العتبة",
                        address = "ميدان العتبة — الخط الثاني والثالث",
                        latitude = 30.0524,
                        longitude = 31.2468,
                        category = PlaceCategory.STATION.name,
                        defaultLeadTimeMinutes = 5,
                        defaultOfflineRadiusMeters = 800,
                        isFavorite = false,
                        lastUsedAtMillis = now - 4_000L
                    ),
                    SavedPlaceEntity(
                        name = "محطة جامعة القاهرة",
                        address = "الجيزة — الخط الثاني والثالث",
                        latitude = 30.0261,
                        longitude = 31.2011,
                        category = PlaceCategory.STATION.name,
                        defaultLeadTimeMinutes = 5,
                        defaultOfflineRadiusMeters = 750,
                        isFavorite = false,
                        lastUsedAtMillis = now - 5_000L
                    )
                )
            )
        }
    }

    companion object {
        private const val DB_NAME = "rafiq_al_mahatta.db"

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE alert_preferences ADD COLUMN keepScreenOnDuringTrip INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE alert_preferences ADD COLUMN autoStopAfterArrival INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE alert_preferences ADD COLUMN autoSmsEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE alert_preferences ADD COLUMN smsContactName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE alert_preferences ADD COLUMN smsContactPhone TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE alert_preferences ADD COLUMN smsIntervalMinutes INTEGER NOT NULL DEFAULT 10")
                db.execSQL("ALTER TABLE alert_preferences ADD COLUMN smsOnStatusChange INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE alert_preferences ADD COLUMN trafficDelayAlertsEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE alert_preferences ADD COLUMN trafficDelayThresholdMinutes INTEGER NOT NULL DEFAULT 4")
                db.execSQL("ALTER TABLE alert_preferences ADD COLUMN updateManifestUrl TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE alert_preferences ADD COLUMN fontScale REAL NOT NULL DEFAULT 1.0")
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE alert_preferences ADD COLUMN smsDistanceStepMeters INTEGER NOT NULL DEFAULT 2000")
                db.execSQL("ALTER TABLE alert_preferences ADD COLUMN smsEtaChangeThresholdMinutes INTEGER NOT NULL DEFAULT 5")
            }
        }

        fun create(context: Context): RafiqDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                RafiqDatabase::class.java,
                DB_NAME
            )
                .addMigrations(MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
                .fallbackToDestructiveMigration()
                .build()
    }
}
