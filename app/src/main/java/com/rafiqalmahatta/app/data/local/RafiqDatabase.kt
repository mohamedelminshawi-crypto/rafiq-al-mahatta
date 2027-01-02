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
        AlertPreferencesEntity::class,
        TripContactEntity::class
    ],
    version = 10,
    exportSchema = false
)
abstract class RafiqDatabase : RoomDatabase() {
    abstract fun savedPlaceDao(): SavedPlaceDao
    abstract fun tripHistoryDao(): TripHistoryDao
    abstract fun alertPreferencesDao(): AlertPreferencesDao
    abstract fun tripContactDao(): TripContactDao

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

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Multi-contact table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `trip_contacts` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `phoneNumber` TEXT NOT NULL,
                        `isEnabled` INTEGER NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                // Preserve any previously configured single SMS contact automatically!
                db.execSQL(
                    """
                    INSERT INTO `trip_contacts` (`name`, `phoneNumber`, `isEnabled`, `createdAtMillis`)
                    SELECT CASE WHEN TRIM(smsContactName) != '' THEN TRIM(smsContactName) ELSE TRIM(smsContactPhone) END,
                           TRIM(smsContactPhone),
                           1,
                           strftime('%s','now') * 1000
                    FROM `alert_preferences`
                    WHERE TRIM(smsContactPhone) != ''
                    """.trimIndent()
                )

                // 2. Trip history departure & distance summary columns
                db.execSQL("ALTER TABLE trip_history ADD COLUMN departureName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE trip_history ADD COLUMN totalDistanceMeters REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE trip_history ADD COLUMN traveledDistanceMeters REAL NOT NULL DEFAULT 0.0")

                // 3. Per-event SMS, start audio, stage voice, effects volume & auto-updater preferences
                db.execSQL("ALTER TABLE alert_preferences ADD COLUMN smsSendOnTripStart INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE alert_preferences ADD COLUMN smsSendOnQuarterDistance INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE alert_preferences ADD COLUMN smsSendOnHalfDistance INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE alert_preferences ADD COLUMN smsSendOnDelay INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE alert_preferences ADD COLUMN smsSendOnArrival INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE alert_preferences ADD COLUMN tripStartSoundEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE alert_preferences ADD COLUMN stageVoiceAnnouncementsEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE alert_preferences ADD COLUMN effectsVolumePercent REAL NOT NULL DEFAULT 0.85")
                db.execSQL("ALTER TABLE alert_preferences ADD COLUMN autoCheckUpdatesOnLaunch INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE alert_preferences ADD COLUMN autoDownloadUpdates INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE alert_preferences ADD COLUMN updateNotificationsEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE alert_preferences ADD COLUMN lastUpdateCheckAtMillis INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE alert_preferences ADD COLUMN lastUpdateCheckSummary TEXT NOT NULL DEFAULT ''")
            }
        }

        fun create(context: Context): RafiqDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                RafiqDatabase::class.java,
                DB_NAME
            )
                .addMigrations(MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10)
                .fallbackToDestructiveMigration()
                .build()
    }
}
