package com.callvault.pro.di

import android.content.Context
import androidx.room.Room
import com.callvault.pro.data.repository.CallRecordingRepositoryImpl
import com.callvault.pro.data.repository.ContactRepositoryImpl
import com.callvault.pro.data.settings.SettingsDataStore
import com.callvault.pro.database.AppDatabase
import com.callvault.pro.database.CallRecordingDao
import com.callvault.pro.database.EngineStatsDao
import com.callvault.pro.database.RecordingValidationDao
import com.callvault.pro.database.ValidationResultDao
import com.callvault.pro.domain.repository.CallRecordingRepository
import com.callvault.pro.domain.repository.ContactRepository
import com.callvault.pro.domain.repository.SettingsRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.DATABASE_NAME)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3)
            .fallbackToDestructiveMigrationOnDowngrade()
            .build()

    @Provides
    fun provideCallRecordingDao(db: AppDatabase): CallRecordingDao = db.callRecordingDao()

    @Provides
    fun provideValidationResultDao(db: AppDatabase): ValidationResultDao = db.validationResultDao()

    @Provides
    fun provideEngineStatsDao(db: AppDatabase): EngineStatsDao = db.engineStatsDao()

    @Provides
    fun provideRecordingValidationDao(db: AppDatabase): RecordingValidationDao = db.recordingValidationDao()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindCallRecordingRepository(impl: CallRecordingRepositoryImpl): CallRecordingRepository

    @Binds
    @Singleton
    abstract fun bindContactRepository(impl: ContactRepositoryImpl): ContactRepository

    @Binds
    @Singleton
    abstract fun bindSettingsRepository(impl: SettingsDataStore): SettingsRepository
}
