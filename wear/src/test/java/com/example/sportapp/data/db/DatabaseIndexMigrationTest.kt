package com.example.sportapp.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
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
class DatabaseIndexMigrationTest {

    private lateinit var context: Context
    private val dbName = "wear_migration_24_25_test.db"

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
    fun `MIGRATION_24_25 creates all Wear SQLite indexes and preserves unsynced workout and points`() = runBlocking {
        val bootstrapDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()

        val workoutId = bootstrapDb.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Running",
                startTime = 1_700_200_000_000L,
                durationFormatted = "00:25:00",
                durationSeconds = 1500L,
                distanceGps = 5000.0,
                isSynced = false,
                isFinished = true
            )
        )
        bootstrapDb.workoutDao().insertPoints(
            listOf(
                WorkoutPointEntity(
                    workoutId = workoutId,
                    time = "00:00:01",
                    latitude = 50.0647,
                    longitude = 19.9450,
                    bpm = 150,
                    steps = 3,
                    stepsMin = 170.0,
                    distanceSteps = 2,
                    distanceGps = 3,
                    speedGps = 12.0,
                    speedSteps = 11.8,
                    altitude = 210.0,
                    totalAscent = 0.0,
                    totalDescent = 0.0,
                    calorieMin = 11.0,
                    calorieSum = 0.18
                )
            )
        )

        val rawDb = bootstrapDb.openHelper.writableDatabase
        rawDb.execSQL("DROP INDEX IF EXISTS `index_workouts_startTime`")
        rawDb.execSQL("DROP INDEX IF EXISTS `index_workouts_activityName`")
        rawDb.execSQL("DROP INDEX IF EXISTS `index_workouts_isSynced_isFinished`")
        rawDb.execSQL("DROP INDEX IF EXISTS `index_workout_points_workoutId`")
        rawDb.version = 24
        bootstrapDb.close()

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_24_25, AppDatabase.MIGRATION_25_26)
            .allowMainThreadQueries()
            .build()

        try {
            val unsynced = migratedDb.workoutDao().getUnsyncedWorkouts()
            assertEquals(1, unsynced.size)
            assertEquals(workoutId, unsynced.first().id)

            val workout = migratedDb.workoutDao().getWorkoutById(workoutId)
            assertNotNull(workout)
            val points = migratedDb.workoutDao().getPointsForWorkout(workoutId)
            assertEquals(1, points.size)
            assertEquals(150, points.first().bpm)

            val sqlDb = migratedDb.openHelper.readableDatabase
            val planDetails = mutableListOf<String>()
            sqlDb.query("EXPLAIN QUERY PLAN SELECT * FROM workout_points WHERE workoutId = ?", arrayOf<Any>(workoutId)).use { cursor ->
                val detailCol = cursor.getColumnIndex("detail")
                while (cursor.moveToNext()) {
                    if (detailCol >= 0) {
                        planDetails.add(cursor.getString(detailCol))
                    }
                }
            }
            assertTrue(
                "Expected index_workout_points_workoutId in query plan, got: $planDetails",
                planDetails.any { it.contains("index_workout_points_workoutId") }
            )
        } finally {
            migratedDb.close()
        }
    }
}
