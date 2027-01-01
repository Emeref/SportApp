package com.example.sportapp.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseMigration26To27Test {

    private lateinit var context: Context
    private val dbName = "migration_26_27_test.db"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(dbName)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(dbName)
    }

    @Test
    fun `MIGRATION_26_27 preserves existing tables and supports idempotent live metric sample ops`() = runBlocking {
        val bootstrapDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()

        val workoutId = bootstrapDb.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Running",
                startTime = 1_700_000_000_000L,
                durationFormatted = "00:30:00",
                durationSeconds = 1800L,
                distanceGps = 5000.0,
                isSynced = true,
                isFinished = true
            )
        )
        bootstrapDb.workoutDao().insertPoints(
            listOf(
                WorkoutPointEntity(
                    workoutId = workoutId,
                    time = "00:00:01",
                    latitude = 52.2297,
                    longitude = 21.0122,
                    bpm = 140,
                    steps = 10,
                    stepsMin = 170.0,
                    distanceSteps = 8,
                    distanceGps = 8,
                    speedGps = 12.0,
                    speedSteps = 11.8,
                    altitude = 105.0,
                    totalAscent = 0.0,
                    totalDescent = 0.0,
                    calorieMin = 10.0,
                    calorieSum = 0.2
                )
            )
        )
        bootstrapDb.liveLocationDao().insert(
            LiveLocationPoint(
                latitude = 52.2297,
                longitude = 21.0122,
                timestamp = 1_700_000_001_000L
            )
        )

        val rawDb = bootstrapDb.openHelper.writableDatabase
        rawDb.execSQL("DROP TABLE IF EXISTS `live_metric_samples`")
        rawDb.version = 26
        bootstrapDb.close()

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_26_27, AppDatabase.MIGRATION_27_28)
            .allowMainThreadQueries()
            .build()

        try {
            val workout = migratedDb.workoutDao().getWorkoutById(workoutId)
            assertNotNull(workout)
            assertEquals("Running", workout?.activityName)
            assertEquals(1, migratedDb.workoutDao().getPointsForWorkout(workoutId).size)
            assertEquals(1, migratedDb.liveLocationDao().getAllPoints().first().size)

            val dao = migratedDb.liveMetricSampleDao()
            val sessionA = 10_000L
            val sessionB = 20_000L

            dao.upsert(LiveMetricSampleEntity(sessionA, elapsedBucket = 1, elapsedSeconds = 3L, recordedAtMillis = 100L, bpm = 130f))
            dao.upsert(LiveMetricSampleEntity(sessionA, elapsedBucket = 0, elapsedSeconds = 0L, recordedAtMillis = 50L, bpm = 120f))
            // REPLACE for identical PK
            dao.upsert(LiveMetricSampleEntity(sessionA, elapsedBucket = 1, elapsedSeconds = 4L, recordedAtMillis = 110L, bpm = 135f))
            // IGNORE for backfill on existing PK, insert for missing PK
            dao.insertBackfill(
                listOf(
                    LiveMetricSampleEntity(sessionA, elapsedBucket = 1, elapsedSeconds = 3L, recordedAtMillis = 90L, bpm = 99f),
                    LiveMetricSampleEntity(sessionA, elapsedBucket = 2, elapsedSeconds = 6L, recordedAtMillis = 120L, bpm = 140f)
                )
            )
            dao.upsert(LiveMetricSampleEntity(sessionB, elapsedBucket = 0, elapsedSeconds = 0L, recordedAtMillis = 200L, bpm = 110f))

            val sessionASamples = dao.observeSessionSamples(sessionA).first()
            assertEquals(listOf(0, 1, 2), sessionASamples.map { it.elapsedBucket })
            assertEquals(135f, sessionASamples[1].bpm)
            assertEquals(140f, sessionASamples[2].bpm)

            dao.deleteOtherSessions(sessionB)
            assertTrue(dao.observeSessionSamples(sessionA).first().isEmpty())
            assertEquals(1, dao.observeSessionSamples(sessionB).first().size)

            dao.clear()
            assertTrue(dao.observeSessionSamples(sessionB).first().isEmpty())
        } finally {
            migratedDb.close()
        }
    }
}
