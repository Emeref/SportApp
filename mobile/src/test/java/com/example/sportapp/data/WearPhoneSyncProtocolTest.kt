package com.example.sportapp.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.sportapp.data.db.AppDatabase
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.data.db.WorkoutPointEntity
import com.example.sportapp.data.model.BaseType
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutLap
import com.google.gson.Gson
import com.google.gson.stream.JsonWriter
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WearPhoneSyncProtocolTest {

    private lateinit var context: Context
    private lateinit var phoneDb: AppDatabase
    private lateinit var processor: WorkoutSyncProcessor
    private val gson = Gson()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        phoneDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        processor = WorkoutSyncProcessor(
            workoutDao = phoneDb.workoutDao(),
            workoutDefinitionDao = phoneDb.workoutDefinitionDao(),
            lapManager = LapManager()
        )
    }

    @After
    fun tearDown() {
        phoneDb.close()
    }

    private fun streamWatchPayloadToBytes(
        workout: WorkoutEntity,
        points: List<WorkoutPointEntity>
    ): ByteArray {
        val out = ByteArrayOutputStream()
        JsonWriter(OutputStreamWriter(out, Charsets.UTF_8)).use { writer ->
            writer.beginObject()
            writer.name("workout")
            gson.toJson(workout, WorkoutEntity::class.java, writer)
            writer.name("points")
            writer.beginArray()
            points.forEach { pt ->
                gson.toJson(pt, WorkoutPointEntity::class.java, writer)
            }
            writer.endArray()
            writer.endObject()
        }
        return out.toByteArray()
    }

    @Test
    fun `primary key collision between watch workout ID 1 and existing phone GPX workout ID 1 preserves both and generates laps`() = runBlocking {
        // 1. Phone already has an unrelated imported workout with primary key ID = 1
        val existingPhoneId = phoneDb.workoutDao().insertWorkout(
            WorkoutEntity(
                id = 1L,
                activityName = "Walking",
                startTime = 1_700_000_000_000L,
                durationFormatted = "00:45:00",
                durationSeconds = 2700L,
                distanceGps = 3500.0,
                hcSessionId = "hc_walk_1",
                isFinished = true,
                isSynced = true
            )
        )
        assertEquals(1L, existingPhoneId)

        // 2. Phone has sport definition "Running" with 1000 m auto-lap
        phoneDb.workoutDefinitionDao().insertDefinition(
            WorkoutDefinition(
                id = 10L,
                name = "Running",
                iconName = "Run",
                sensors = emptyList(),
                autoLapDistance = 1000.0,
                baseType = BaseType.RUNNING
            )
        )

        // 3. Watch syncs a brand-new workout whose watch-local primary key is ALSO ID = 1
        val watchWorkout = WorkoutEntity(
            id = 1L,
            activityName = "Running",
            baseType = BaseType.RUNNING,
            startTime = 1_700_500_000_000L,
            durationFormatted = "00:10:00",
            durationSeconds = 600L,
            distanceGps = 2300.0,
            autoLapDistance = null, // Should inherit 1000.0 from phone's WorkoutDefinition
            isFinished = true,
            isSynced = false
        )
        val watchPoints = listOf(
            WorkoutPointEntity(workoutId = 1L, time = "00:00:00", latitude = 52.0, longitude = 21.0, bpm = 140, steps = 0, stepsMin = 170.0, distanceSteps = 0, distanceGps = 0, speedGps = 13.8, speedSteps = null, altitude = 100.0, totalAscent = 0.0, totalDescent = 0.0, calorieMin = 11.0, calorieSum = 0.0),
            WorkoutPointEntity(workoutId = 1L, time = "00:04:20", latitude = 52.009, longitude = 21.0, bpm = 150, steps = 740, stepsMin = 172.0, distanceSteps = 980, distanceGps = 1000, speedGps = 13.8, speedSteps = null, altitude = 104.0, totalAscent = 4.0, totalDescent = 0.0, calorieMin = 12.0, calorieSum = 50.0),
            WorkoutPointEntity(workoutId = 1L, time = "00:08:40", latitude = 52.018, longitude = 21.0, bpm = 155, steps = 1480, stepsMin = 174.0, distanceSteps = 1960, distanceGps = 2000, speedGps = 13.8, speedSteps = null, altitude = 108.0, totalAscent = 8.0, totalDescent = 0.0, calorieMin = 12.5, calorieSum = 102.0),
            WorkoutPointEntity(workoutId = 1L, time = "00:10:00", latitude = 52.021, longitude = 21.0, bpm = 158, steps = 1700, stepsMin = 175.0, distanceSteps = 2250, distanceGps = 2300, speedGps = 13.8, speedSteps = null, altitude = 110.0, totalAscent = 10.0, totalDescent = 0.0, calorieMin = 13.0, calorieSum = 120.0)
        )

        val payloadBytes = streamWatchPayloadToBytes(watchWorkout, watchPoints)
        val ackInfo = processor.processAssetStream(ByteArrayInputStream(payloadBytes), fallbackWearId = 1L)

        // Verify ACK carries original wearId = 1L while assigning a fresh non-colliding localId != 1L
        assertEquals(1L, ackInfo.wearWorkoutId)
        assertNotEquals(1L, ackInfo.localWorkoutId)

        // Existing phone workout #1 ("Walking") must be 100% intact
        val preservedWalking = phoneDb.workoutDao().getWorkoutById(1L)
        assertNotNull(preservedWalking)
        assertEquals("Walking", preservedWalking?.activityName)
        assertEquals("hc_walk_1", preservedWalking?.hcSessionId)

        // Synced watch workout ("Running") must be stored with points and 3 generated laps (1km, 1km, 300m)
        val syncedRunning = phoneDb.workoutDao().getWorkoutById(ackInfo.localWorkoutId)
        assertNotNull(syncedRunning)
        assertEquals("Running", syncedRunning?.activityName)
        assertTrue(syncedRunning!!.isSynced)
        assertEquals(4, phoneDb.workoutDao().getPointsForWorkout(ackInfo.localWorkoutId).size)
        val laps = phoneDb.workoutDao().getLapsForWorkout(ackInfo.localWorkoutId)
        assertEquals(3, laps.size)
        assertEquals(1000.0, laps[0].distanceMeters, 0.01)
        assertEquals(1000.0, laps[1].distanceMeters, 0.01)
        assertEquals(300.0, laps[2].distanceMeters, 0.01)
    }

    @Test
    fun `idempotent re-sync updates workout via non-cascading UPDATE preserving existing workout_laps and cloud export flags`() = runBlocking {
        val startTime = 1_700_600_000_000L
        val localId = phoneDb.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Indoor Gym",
                startTime = startTime,
                durationFormatted = "00:30:00",
                durationSeconds = 1800L,
                hcSessionId = "hc_gym_99",
                isExportedToStrava = true,
                autoLapDistance = null,
                isFinished = true,
                isSynced = true
            )
        )
        phoneDb.workoutDao().insertLaps(
            listOf(
                WorkoutLap(
                    workoutId = localId,
                    lapNumber = 1,
                    durationMillis = 900_000L,
                    distanceMeters = 0.0,
                    avgPaceSecondsPerKm = 0,
                    avgSpeed = 0.0,
                    maxSpeed = 0.0,
                    avgHeartRate = 128,
                    maxHeartRate = 148,
                    totalAscent = 0.0,
                    totalDescent = 0.0,
                    startLocationIndex = 0,
                    endLocationIndex = 1
                )
            )
        )

        // Duplicate / retried asset delivery from watch for the same (startTime, activityName)
        val incomingRetry = WorkoutEntity(
            id = 42L,
            activityName = "Indoor Gym",
            startTime = startTime,
            durationFormatted = "00:30:05",
            durationSeconds = 1805L,
            totalCalories = 260.0,
            autoLapDistance = null,
            isFinished = true,
            isSynced = false
        )
        val points = listOf(
            WorkoutPointEntity(workoutId = 42L, time = "00:00:01", latitude = null, longitude = null, bpm = 125, steps = 0, stepsMin = 0.0, distanceSteps = 0, distanceGps = null, speedGps = null, speedSteps = 0.0, altitude = null, totalAscent = null, totalDescent = null, calorieMin = 8.0, calorieSum = 0.1),
            WorkoutPointEntity(workoutId = 42L, time = "00:30:05", latitude = null, longitude = null, bpm = 135, steps = 200, stepsMin = 10.0, distanceSteps = 150, distanceGps = null, speedGps = null, speedSteps = 1.0, altitude = null, totalAscent = null, totalDescent = null, calorieMin = 9.0, calorieSum = 260.0)
        )

        val ackInfo = processor.processAssetStream(
            ByteArrayInputStream(streamWatchPayloadToBytes(incomingRetry, points)),
            fallbackWearId = 42L
        )

        assertEquals(localId, ackInfo.localWorkoutId)
        assertEquals(42L, ackInfo.wearWorkoutId)

        val updated = phoneDb.workoutDao().getWorkoutById(localId)!!
        assertEquals(1805L, updated.durationSeconds)
        assertEquals("hc_gym_99", updated.hcSessionId)
        assertTrue(updated.isExportedToStrava)

        // Existing workout_laps must NOT be wiped by ON DELETE CASCADE!
        val preservedLaps = phoneDb.workoutDao().getLapsForWorkout(localId)
        assertEquals(1, preservedLaps.size)
        assertEquals(128, preservedLaps.first().avgHeartRate)
    }

    @Test
    fun `streaming JsonWriter and JsonReader handle 10-hour workout with 36000 points via file descriptor without OOM`() = runBlocking {
        val tempFile = File(context.cacheDir, "large_10h_workout_stream_test.json")
        try {
            val largeWorkout = WorkoutEntity(
                id = 77L,
                activityName = "Ultra Trail",
                baseType = BaseType.RUNNING,
                startTime = 1_700_700_000_000L,
                durationFormatted = "10:00:00",
                durationSeconds = 36_000L,
                distanceGps = 72_000.0,
                autoLapDistance = 5000.0,
                isFinished = true,
                isSynced = false
            )

            FileOutputStream(tempFile).buffered().use { fos ->
                JsonWriter(OutputStreamWriter(fos, Charsets.UTF_8)).use { writer ->
                    writer.beginObject()
                    writer.name("workout")
                    gson.toJson(largeWorkout, WorkoutEntity::class.java, writer)
                    writer.name("points")
                    writer.beginArray()
                    for (sec in 1..36_000) {
                        val h = sec / 3600
                        val m = (sec % 3600) / 60
                        val s = sec % 60
                        val pt = WorkoutPointEntity(
                            workoutId = 77L,
                            time = String.format(Locale.US, "%02d:%02d:%02d", h, m, s),
                            latitude = 49.20 + sec * 0.00001,
                            longitude = 19.90 + sec * 0.00001,
                            bpm = 135 + (sec % 25),
                            steps = sec * 2,
                            stepsMin = 155.0,
                            distanceSteps = sec * 2,
                            distanceGps = sec * 2,
                            speedGps = 7.2,
                            speedSteps = 7.2,
                            altitude = 800.0 + (sec % 500),
                            totalAscent = (sec / 100) * 5.0,
                            totalDescent = (sec / 100) * 4.0,
                            calorieMin = 10.5,
                            calorieSum = sec * 0.175
                        )
                        gson.toJson(pt, WorkoutPointEntity::class.java, writer)
                    }
                    writer.endArray()
                    writer.endObject()
                }
            }

            val ackInfo = FileInputStream(tempFile).buffered().use { fis ->
                processor.processAssetStream(fis, fallbackWearId = 77L)
            }

            assertEquals(77L, ackInfo.wearWorkoutId)
            val savedPoints = phoneDb.workoutDao().getPointsForWorkout(ackInfo.localWorkoutId)
            assertEquals(36_000, savedPoints.size)
            assertEquals("10:00:00", savedPoints.last().time)
            val laps = phoneDb.workoutDao().getLapsForWorkout(ackInfo.localWorkoutId)
            assertTrue("Expected generated 5km auto-laps, got ${laps.size}", laps.size >= 14)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `watch to mobile sync persists isIndoor=true and preserves it on legacy re-sync without isIndoor key`() = runBlocking {
        val indoorWatchWorkout = WorkoutEntity(
            id = 55L,
            activityName = "Wspinaczka ",
            baseType = BaseType.BOULDERING,
            startTime = 1_705_000_000_000L,
            durationFormatted = "00:30:00",
            durationSeconds = 1800L,
            totalAscent = 31.0,
            totalDescent = 31.0,
            isIndoor = true,
            isFinished = true
        )
        val payloadBytes = streamWatchPayloadToBytes(indoorWatchWorkout, emptyList())
        val firstAck = processor.processAssetStream(ByteArrayInputStream(payloadBytes), fallbackWearId = 55L)
        val saved = phoneDb.workoutDao().getWorkoutById(firstAck.localWorkoutId)!!
        assertTrue("Synced indoor watch workout must persist isIndoor=true", saved.isIndoor)

        // Legacy 0.6.0 watch re-sync JSON missing "isIndoor" key -> must NOT wipe existing isIndoor=true
        val legacyJson = """
            {
              "workout": {
                "id": 55,
                "activityName": "Wspinaczka ",
                "baseType": "Bouldering",
                "startTime": 1705000000000,
                "durationFormatted": "00:30:00",
                "durationSeconds": 1800,
                "totalAscent": 31.0,
                "totalDescent": 31.0,
                "isFinished": true
              },
              "points": []
            }
        """.trimIndent()
        val secondAck = processor.processAssetStream(ByteArrayInputStream(legacyJson.toByteArray()), fallbackWearId = 55L)
        assertEquals(firstAck.localWorkoutId, secondAck.localWorkoutId)
        assertTrue(
            "Legacy re-sync without isIndoor must preserve existing isIndoor=true",
            phoneDb.workoutDao().getWorkoutById(secondAck.localWorkoutId)!!.isIndoor
        )
    }
}
