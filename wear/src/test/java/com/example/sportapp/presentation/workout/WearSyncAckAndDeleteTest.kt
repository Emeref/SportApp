package com.example.sportapp.presentation.workout

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.sportapp.data.db.AppDatabase
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.data.db.WorkoutPointEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WearSyncAckAndDeleteTest {

    private lateinit var watchDb: AppDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        watchDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        watchDb.close()
    }

    @Test
    fun `watch workout stays unsynced until ACK arrives and marks synced only on ACK`() = runBlocking {
        val wearId = watchDb.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Running",
                startTime = 1_700_800_000_000L,
                durationFormatted = "00:20:00",
                durationSeconds = 1200L,
                distanceGps = 4000.0,
                isFinished = true,
                isSynced = false
            )
        )

        // Stream codec produces valid JSON without marking workout synced in DB
        val out = ByteArrayOutputStream()
        WorkoutAssetStreamingCodec.writeWorkoutToStream(
            out,
            watchDb.workoutDao().getWorkoutById(wearId)!!,
            listOf(
                WorkoutPointEntity(
                    workoutId = wearId,
                    time = "00:00:01",
                    latitude = 52.0,
                    longitude = 21.0,
                    bpm = 142,
                    steps = 3,
                    stepsMin = 170.0,
                    distanceSteps = 2,
                    distanceGps = 3,
                    speedGps = 12.0,
                    speedSteps = 11.5,
                    altitude = 100.0,
                    totalAscent = 0.0,
                    totalDescent = 0.0,
                    calorieMin = 10.0,
                    calorieSum = 0.16
                )
            )
        )
        assertTrue(out.size() > 50)

        // Before ACK: still in unsynced queue (retries safely after offline/failure)
        assertEquals(1, watchDb.workoutDao().getUnsyncedWorkouts().size)
        assertFalse(watchDb.workoutDao().getWorkoutById(wearId)!!.isSynced)

        // Parse phone ACK payload and apply ACK to DB
        val parsedAck = WearSyncService.parseAckMessagePayload("$wearId|1700800000000|Running")
        assertNotNull(parsedAck)
        DataLayerManager.markWorkoutSyncedInDb(
            workoutDao = watchDb.workoutDao(),
            wearWorkoutId = parsedAck!!.first,
            startTime = parsedAck.second,
            activityName = parsedAck.third
        )

        assertTrue(watchDb.workoutDao().getWorkoutById(wearId)!!.isSynced)
        assertTrue(watchDb.workoutDao().getUnsyncedWorkouts().isEmpty())
    }

    @Test
    fun `remote deletion from phone matches by (startTime, activityName) without harming different watch IDs`() = runBlocking {
        // Watch workout #1: Cycling at T1
        val cyclingWatchId = watchDb.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Cycling",
                startTime = 1_700_900_000_000L,
                durationFormatted = "01:00:00",
                durationSeconds = 3600L,
                isFinished = true,
                isSynced = true
            )
        )
        // Watch workout #2: Running at T2 (on phone this workout had localId = 1 because of collision!)
        val runningWatchId = watchDb.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Running",
                startTime = 1_700_950_000_000L,
                durationFormatted = "00:30:00",
                durationSeconds = 1800L,
                isFinished = true,
                isSynced = true
            )
        )

        // Phone sends delete request for phone's localId=1, startTime=T2, activityName="Running"
        // Under the old ID-based delete, watch ID 1 ("Cycling") would have been wrongly wiped!
        val parsedDelete = WearSyncService.parseDeletePayload("1|1700950000000|Running")
        assertNotNull(parsedDelete)
        val deleted = watchDb.workoutDao().deleteWorkoutsMatchingRemote(
            workoutId = parsedDelete!!.first,
            startTime = parsedDelete.second,
            activityName = parsedDelete.third
        )

        assertEquals(1, deleted)
        // Cycling (watch ID 1!) MUST survive untouched, while Running (watch ID 2) is deleted
        assertNotNull(watchDb.workoutDao().getWorkoutById(cyclingWatchId))
        assertNull(watchDb.workoutDao().getWorkoutById(runningWatchId))
    }
}
