package com.example.sportapp.di

import android.content.Context
import androidx.room.Room
import com.example.sportapp.data.db.AppDatabase
import com.example.sportapp.data.db.LiveLocationDao
import com.example.sportapp.data.db.LiveMetricSampleDao
import com.example.sportapp.data.db.SyncMetadataDao
import com.example.sportapp.data.db.WorkoutDao
import com.example.sportapp.data.db.WorkoutDefinitionDao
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
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase {
        return Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            "sportapp_db"
        )
        .addMigrations(
            AppDatabase.MIGRATION_14_15, 
            AppDatabase.MIGRATION_15_16,
            AppDatabase.MIGRATION_16_17,
            AppDatabase.MIGRATION_17_18,
            AppDatabase.MIGRATION_18_19,
            AppDatabase.MIGRATION_19_20,
            AppDatabase.MIGRATION_20_21,
            AppDatabase.MIGRATION_21_22,
            AppDatabase.MIGRATION_22_23,
            AppDatabase.MIGRATION_23_24,
            AppDatabase.MIGRATION_24_25,
            AppDatabase.MIGRATION_25_26,
            AppDatabase.MIGRATION_26_27,
            AppDatabase.MIGRATION_27_28
        )
        .build()
    }

    @Provides
    fun provideWorkoutDao(database: AppDatabase): WorkoutDao {
        return database.workoutDao()
    }

    @Provides
    fun provideWorkoutDefinitionDao(database: AppDatabase): WorkoutDefinitionDao {
        return database.workoutDefinitionDao()
    }

    @Provides
    fun provideSyncMetadataDao(database: AppDatabase): SyncMetadataDao {
        return database.syncMetadataDao()
    }

    @Provides
    fun provideLiveLocationDao(database: AppDatabase): LiveLocationDao {
        return database.liveLocationDao()
    }

    @Provides
    fun provideLiveMetricSampleDao(database: AppDatabase): LiveMetricSampleDao {
        return database.liveMetricSampleDao()
    }
}
