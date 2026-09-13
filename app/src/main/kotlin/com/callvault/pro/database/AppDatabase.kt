package com.callvault.pro.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        CallRecordingEntity::class,
        ValidationResultEntity::class,
        EngineStatsEntity::class,
        RecordingValidationEntity::class
    ],
    version = 3,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun callRecordingDao(): CallRecordingDao
    abstract fun validationResultDao(): ValidationResultDao
    abstract fun engineStatsDao(): EngineStatsDao
    abstract fun recordingValidationDao(): RecordingValidationDao

    companion object {
        const val DATABASE_NAME = "callvault.db"

        /**
         * v1 → v2: adds quality, qualityReason, peakRms, averageRms to call_recordings
         * and creates the new validation_results table.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE call_recordings ADD COLUMN quality TEXT NOT NULL DEFAULT 'FAILED'")
                db.execSQL("ALTER TABLE call_recordings ADD COLUMN qualityReason TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE call_recordings ADD COLUMN peakRms REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE call_recordings ADD COLUMN averageRms REAL NOT NULL DEFAULT 0.0")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS validation_results (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        timestampMs INTEGER NOT NULL,
                        manufacturer TEXT NOT NULL,
                        brand TEXT NOT NULL,
                        model TEXT NOT NULL,
                        romIdentifier TEXT,
                        probeResultsJson TEXT NOT NULL,
                        selectedEngineId TEXT,
                        confidenceScore REAL NOT NULL
                    )
                """)
            }
        }

        /**
         * v2 → v3: adds the self-learning engine_stats table and the per-recording deep
         * validation_results table (recording_validations) from the production hardening pass.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS engine_stats (
                        engineId TEXT PRIMARY KEY NOT NULL,
                        successCount INTEGER NOT NULL DEFAULT 0,
                        partialCount INTEGER NOT NULL DEFAULT 0,
                        micOnlyCount INTEGER NOT NULL DEFAULT 0,
                        failureCount INTEGER NOT NULL DEFAULT 0,
                        emptyFileCount INTEGER NOT NULL DEFAULT 0,
                        corruptedCount INTEGER NOT NULL DEFAULT 0,
                        totalAverageRmsSum REAL NOT NULL DEFAULT 0.0,
                        totalSilenceFractionSum REAL NOT NULL DEFAULT 0.0,
                        lastOutcome TEXT NOT NULL DEFAULT 'NONE',
                        lastUpdatedMs INTEGER NOT NULL DEFAULT 0
                    )
                """)
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS recording_validations (
                        recordingId INTEGER PRIMARY KEY NOT NULL,
                        fileExists INTEGER NOT NULL,
                        durationValid INTEGER NOT NULL,
                        fileSizeValid INTEGER NOT NULL,
                        samplesPresent INTEGER NOT NULL,
                        estimatedBitrateBps INTEGER NOT NULL,
                        bitrateValid INTEGER NOT NULL,
                        rmsAboveThreshold INTEGER NOT NULL,
                        silencePercentage REAL NOT NULL,
                        micOnlyLikelihood REAL NOT NULL,
                        duplexLikelihood REAL NOT NULL,
                        status TEXT NOT NULL,
                        notes TEXT NOT NULL,
                        validatedAtMs INTEGER NOT NULL
                    )
                """)
            }
        }
    }
}
