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
    private val dbName = "migration_25_26_test.db"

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
    fun `MIGRATION_25_26 creates all SQLite performance indexes and preserves workouts, points, and sync metadata`() = runBlocking {
        // 1. Bootstrap a database file and downgrade it to v25 state (without v26 indexes)
        val bootstrapDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()

        val workoutId = bootstrapDb.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Cycling",
                startTime = 1_700_123_456_000L,
                durationFormatted = "01:00:00",
                durationSeconds = 3600L,
                distanceGps = 25000.0,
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
                    bpm = 135,
                    steps = null,
                    stepsMin = null,
                    distanceSteps = null,
                    distanceGps = 8,
                    speedGps = 28.8,
                    speedSteps = null,
                    altitude = 110.0,
                    totalAscent = 0.0,
                    totalDescent = 0.0,
                    calorieMin = 9.5,
                    calorieSum = 0.15
                ),
                WorkoutPointEntity(
                    workoutId = workoutId,
                    time = "00:00:02",
                    latitude = 52.2298,
                    longitude = 21.0124,
                    bpm = 138,
                    steps = null,
                    stepsMin = null,
                    distanceSteps = null,
                    distanceGps = 16,
                    speedGps = 29.1,
                    speedSteps = null,
                    altitude = 111.0,
                    totalAscent = 1.0,
                    totalDescent = 0.0,
                    calorieMin = 9.8,
                    calorieSum = 0.31
                )
            )
        )
        bootstrapDb.syncMetadataDao().insert(
            SyncMetadataEntity(
                hcRecordId = "hc_test_record_1",
                localRecordId = workoutId,
                recordType = "EXERCISE",
                lastSyncTime = 1_700_123_500_000L,
                syncDirection = "TO_HC",
                localModifiedTime = 1_700_123_500_000L,
                hcModifiedTime = 1_700_123_500_000L
            )
        )

        val rawDb = bootstrapDb.openHelper.writableDatabase
        rawDb.execSQL("DROP INDEX IF EXISTS `index_workouts_startTime`")
        rawDb.execSQL("DROP INDEX IF EXISTS `index_workouts_activityName`")
        rawDb.execSQL("DROP INDEX IF EXISTS `index_workouts_isSynced_isFinished`")
        rawDb.execSQL("DROP INDEX IF EXISTS `index_workout_points_workoutId`")
        rawDb.execSQL("DROP INDEX IF EXISTS `index_sync_metadata_localRecordId`")
        rawDb.execSQL("DROP TABLE IF EXISTS `live_metric_samples`")
        rawDb.version = 25
        bootstrapDb.close()

        // 2. Re-open with Room v28 + MIGRATION_25_26..27_28 -> triggers real migration + Room schema validation
        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_25_26, AppDatabase.MIGRATION_26_27, AppDatabase.MIGRATION_27_28)
            .allowMainThreadQueries()
            .build()

        try {
            val workout = migratedDb.workoutDao().getWorkoutById(workoutId)
            assertNotNull(workout)
            assertEquals("Cycling", workout?.activityName)
            assertEquals(25000.0, workout?.distanceGps ?: 0.0, 0.01)

            val points = migratedDb.workoutDao().getPointsForWorkout(workoutId)
            assertEquals(2, points.size)
            assertEquals(138, points[1].bpm)

            val syncMeta = migratedDb.syncMetadataDao().getByLocalId(workoutId, "EXERCISE")
            assertNotNull(syncMeta)
            assertEquals("hc_test_record_1", syncMeta?.hcRecordId)

            // 3. Verify SQLite query planner uses index_workout_points_workoutId instead of FULL TABLE SCAN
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
