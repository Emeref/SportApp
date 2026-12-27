package com.example.sportapp.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.sportapp.data.db.AppDatabase
import com.example.sportapp.data.db.WorkoutDao
import com.example.sportapp.data.db.WorkoutDefinitionDao
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.healthconnect.model.ExerciseSessionSyncDto
import com.example.sportapp.healthconnect.model.SessionTimeSeries
import com.example.sportapp.healthconnect.model.SpeedSample
import com.example.sportapp.presentation.settings.ReportingPeriod
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import java.time.Instant
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkoutRepositoryTest {

    private lateinit var db: AppDatabase
    private lateinit var workoutDao: WorkoutDao
    private lateinit var workoutDefinitionDao: WorkoutDefinitionDao
    private lateinit var repository: WorkoutRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        workoutDao = db.workoutDao()
        workoutDefinitionDao = db.workoutDefinitionDao()
        repository = WorkoutRepository(context, workoutDao, workoutDefinitionDao)
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `formatDistance returns correct strings for various ranges`() {
        assertEquals("500 m", repository.formatDistance(500.0))
        assertEquals("1.23 km", repository.formatDistance(1234.0))
        assertEquals("12.3 km", repository.formatDistance(12345.0))
        assertEquals("123 km", repository.formatDistance(123456.0))
    }

    @Test
    fun `insert and get workout works correctly`() = runTest {
        val workout = WorkoutEntity(
            activityName = "Running",
            startTime = 1000L,
            durationFormatted = "00:10:00",
            steps = 1000,
            distanceSteps = 800.0,
            distanceGps = 1000.0,
            avgSpeedSteps = 1.3,
            avgSpeedGps = 1.6,
            totalAscent = 10.0,
            totalDescent = 5.0,
            avgBpm = 140.0,
            maxBpm = 160,
            totalCalories = 100.0,
            maxCalorieMin = 10.0,
            durationSeconds = 600L
        )

        repository.insertWorkout(workout)
        val all = repository.getAllWorkouts().first()
        
        assertEquals(1, all.size)
        assertEquals("Running", all[0].activityName)
    }

    @Test
    fun `saveImportedSession converts mps to kmh in header and time series points`() = runTest {
        val start = Instant.parse("2026-05-01T10:00:00Z")
        val end = start.plusSeconds(3)
        val dto = ExerciseSessionSyncDto(
            hcSessionId = "hc-1",
            title = "Running",
            exerciseType = 56,
            startTime = start,
            endTime = end,
            distanceMeters = 9.0,
            activeCalories = 5.0,
            avgSpeedMps = 3.0,
            maxSpeedMps = 5.0
        )
        val timeSeries = SessionTimeSeries(
            speeds = listOf(
                SpeedSample(time = start.plusSeconds(1), speedMps = 2.5),
                SpeedSample(time = start.plusSeconds(2), speedMps = 4.0)
            )
        )

        val workoutId = repository.saveImportedSession(dto, timeSeries)
        val savedWorkout = repository.getWorkoutById(workoutId)!!
        val savedPoints = repository.getPointsForWorkout(workoutId)

        assertEquals(10.8, savedWorkout.avgSpeedGps!!, 0.001)
        assertEquals(18.0, savedWorkout.maxSpeed!!, 0.001)
        assertNull(savedPoints[0].speedGps)
        assertEquals(9.0, savedPoints[1].speedGps!!, 0.001)
        assertEquals(14.4, savedPoints[2].speedGps!!, 0.001)
    }

    @Test
    fun `saveImportedSession computes avgSpeedGps fallback from distance and duration when avgSpeedMps is null`() = runTest {
        val start = Instant.parse("2026-05-01T12:00:00Z")
        val end = start.plusSeconds(1800) // 30 minutes
        val dto = ExerciseSessionSyncDto(
            hcSessionId = "hc-fallback",
            title = "Cycling",
            exerciseType = 8,
            startTime = start,
            endTime = end,
            distanceMeters = 10_000.0, // 10 km in 30 min = 20 km/h
            avgSpeedMps = null
        )

        val workoutId = repository.saveImportedSession(dto, timeSeries = null)
        val savedWorkout = repository.getWorkoutById(workoutId)!!

        assertEquals(20.0, savedWorkout.avgSpeedGps!!, 0.001)
    }

    @Test
    fun `getActivityItems preserves null raw GPS metrics for indoor workouts`() = runTest {
        repository.insertWorkout(
            WorkoutEntity(
                activityName = "Strength",
                startTime = 2000L,
                durationFormatted = "00:45:00",
                durationSeconds = 2700L,
                distanceGps = null,
                distanceSteps = null,
                avgSpeedGps = null,
                avgSpeedSteps = null,
                totalCalories = 320.0
            )
        )

        val items = repository.getActivityItems()
        assertEquals(1, items.size)
        assertNull(items[0].rawDistanceGps)
        assertNull(items[0].rawDistanceSteps)
        assertNull(items[0].rawAvgSpeedGps)
        assertNull(items[0].rawAvgSpeedSteps)
    }

    @Test
    fun `SQL period aggregate returns zeroes on empty DB and filters by period with 1800s maxAvgSpeed threshold`() = runTest {
        val emptyStats = repository.getStatsForPeriod(ReportingPeriod.WEEK)
        assertEquals(0, emptyStats["count"])
        assertEquals(0.0, emptyStats["calories"] as Double, 0.001)
        assertEquals(0.0, emptyStats["max_avg_speed"] as Double, 0.001)
        assertEquals(0L, emptyStats["steps"])

        val now = System.currentTimeMillis()
        // Old workout outside WEEK (30 days ago) — must be excluded from WEEK
        repository.insertWorkout(
            WorkoutEntity(
                activityName = "Cycling",
                startTime = now - 30L * 86_400_000L,
                durationFormatted = "01:00:00",
                durationSeconds = 3600L,
                distanceGps = 40_000.0,
                totalCalories = 900.0,
                steps = 0
            )
        )
        // Short sprint within WEEK (< 1800s) — counted in totals, excluded from max_avg_speed
        repository.insertWorkout(
            WorkoutEntity(
                activityName = "Running",
                startTime = now - 2L * 86_400_000L,
                durationFormatted = "00:10:00",
                durationSeconds = 600L,
                distanceGps = 3_000.0, // 18 km/h but < 1800s!
                totalCalories = 200.0,
                steps = 1_500,
                avgBpm = 160.0
            )
        )
        // Long workout within WEEK (>= 1800s) — eligible for max_avg_speed (10 km in 1h = 10 km/h)
        repository.insertWorkout(
            WorkoutEntity(
                activityName = "Running",
                startTime = now - 1L * 86_400_000L,
                durationFormatted = "01:00:00",
                durationSeconds = 3600L,
                distanceGps = 10_000.0,
                totalCalories = 600.0,
                steps = 8_500,
                avgBpm = 140.0
            )
        )

        val weekStats = repository.getStatsForPeriod(ReportingPeriod.WEEK)
        assertEquals(2, weekStats["count"])
        assertEquals(13_000.0, weekStats["distanceGpsM"] as Double, 0.001)
        assertEquals(800.0, weekStats["calories"] as Double, 0.001)
        assertEquals(10_000L, weekStats["steps"])
        assertEquals(150.0, weekStats["avgBpm"] as Double, 0.001)
        assertEquals(10.0, weekStats["max_avg_speed"] as Double, 0.001)

        val flowStats = repository.getStatsForPeriodFlow(ReportingPeriod.YEAR).first()
        assertEquals(3, flowStats["count"])
        assertEquals(40.0, flowStats["max_avg_speed"] as Double, 0.001)
    }

    @Test
    fun `deleteWorkout removes target workout with points and laps, preserves other workouts, and syncs deletion to watch`() = runTest {
        val target = WorkoutEntity(
            activityName = "TEST_COPY_DELETE",
            startTime = 1_700_100_000_000L,
            durationFormatted = "00:10:00",
            durationSeconds = 600L,
            distanceGps = 1500.0
        )
        val preserved = WorkoutEntity(
            activityName = "Running",
            startTime = 1_700_200_000_000L,
            durationFormatted = "00:20:00",
            durationSeconds = 1200L,
            distanceGps = 3500.0
        )

        val targetId = repository.insertWorkout(target)
        val preservedId = repository.insertWorkout(preserved)

        val targetPoints = listOf(
            com.example.sportapp.data.db.WorkoutPointEntity(workoutId = targetId, time = "00:00:00", latitude = 52.0, longitude = 21.0, bpm = 120, steps = 0, stepsMin = 0.0, distanceSteps = 0, distanceGps = 0, speedGps = 0.0, speedSteps = 0.0, altitude = 100.0, totalAscent = 0.0, totalDescent = 0.0, calorieMin = 5.0, calorieSum = 0.0),
            com.example.sportapp.data.db.WorkoutPointEntity(workoutId = targetId, time = "00:10:00", latitude = 52.01, longitude = 21.01, bpm = 145, steps = 1000, stepsMin = 100.0, distanceSteps = 1200, distanceGps = 1500, speedGps = 9.0, speedSteps = 7.2, altitude = 105.0, totalAscent = 5.0, totalDescent = 0.0, calorieMin = 8.0, calorieSum = 80.0)
        )
        val preservedPoints = listOf(
            com.example.sportapp.data.db.WorkoutPointEntity(workoutId = preservedId, time = "00:00:00", latitude = 52.1, longitude = 21.1, bpm = 130, steps = 0, stepsMin = 0.0, distanceSteps = 0, distanceGps = 0, speedGps = 0.0, speedSteps = 0.0, altitude = 110.0, totalAscent = 0.0, totalDescent = 0.0, calorieMin = 6.0, calorieSum = 0.0),
            com.example.sportapp.data.db.WorkoutPointEntity(workoutId = preservedId, time = "00:20:00", latitude = 52.12, longitude = 21.12, bpm = 155, steps = 2400, stepsMin = 120.0, distanceSteps = 3000, distanceGps = 3500, speedGps = 10.5, speedSteps = 9.0, altitude = 120.0, totalAscent = 10.0, totalDescent = 0.0, calorieMin = 10.0, calorieSum = 200.0)
        )
        repository.insertPoints(targetPoints + preservedPoints)

        repository.insertLaps(
            listOf(
                com.example.sportapp.data.model.WorkoutLap(
                    workoutId = targetId,
                    lapNumber = 1,
                    durationMillis = 600_000L,
                    distanceMeters = 1500.0,
                    avgPaceSecondsPerKm = 400,
                    avgSpeed = 9.0,
                    maxSpeed = 9.0,
                    avgHeartRate = 132,
                    maxHeartRate = 145,
                    totalAscent = 5.0,
                    totalDescent = 0.0,
                    startLocationIndex = 0,
                    endLocationIndex = 1
                ),
                com.example.sportapp.data.model.WorkoutLap(
                    workoutId = preservedId,
                    lapNumber = 1,
                    durationMillis = 1_200_000L,
                    distanceMeters = 3500.0,
                    avgPaceSecondsPerKm = 342,
                    avgSpeed = 10.5,
                    maxSpeed = 10.5,
                    avgHeartRate = 142,
                    maxHeartRate = 155,
                    totalAscent = 10.0,
                    totalDescent = 0.0,
                    startLocationIndex = 0,
                    endLocationIndex = 1
                )
            )
        )

        val watchNode = io.mockk.mockk<com.google.android.gms.wearable.Node>(relaxed = true) {
            io.mockk.every { id } returns "watch-node-1"
            io.mockk.every { displayName } returns "Pixel Watch 4"
        }
        val messageClient = io.mockk.mockk<com.google.android.gms.wearable.MessageClient>(relaxed = true) {
            io.mockk.every { sendMessage(any(), any(), any()) } returns com.google.android.gms.tasks.Tasks.forResult(1)
        }
        val dataClient = io.mockk.mockk<com.google.android.gms.wearable.DataClient>(relaxed = true) {
            io.mockk.every { putDataItem(any()) } returns com.google.android.gms.tasks.Tasks.forResult(io.mockk.mockk(relaxed = true))
        }

        io.mockk.mockkObject(WearNodeResolver)
        io.mockk.mockkStatic(com.google.android.gms.wearable.Wearable::class)
        try {
            io.mockk.coEvery { WearNodeResolver.resolveReachableWatchNodes(any()) } returns listOf(watchNode)
            io.mockk.every { com.google.android.gms.wearable.Wearable.getMessageClient(any<Context>()) } returns messageClient
            io.mockk.every { com.google.android.gms.wearable.Wearable.getDataClient(any<Context>()) } returns dataClient

            repository.deleteWorkout(target.copy(id = targetId))

            // Docelowy trening wraz z punktami i okrążeniami usunięty
            assertNull(repository.getWorkoutById(targetId))
            assertEquals(0, workoutDao.getPointsForWorkout(targetId).size)
            assertEquals(0, workoutDao.getLapsForWorkout(targetId).size)

            // Pozostały trening nienaruszony
            val kept = repository.getWorkoutById(preservedId)
            assertEquals("Running", kept?.activityName)
            assertEquals(2, workoutDao.getPointsForWorkout(preservedId).size)
            assertEquals(1, workoutDao.getLapsForWorkout(preservedId).size)

            // Wysłana wiadomość /delete_workout z kluczem naturalnym i tombstone w DataLayer
            val expectedPayload = "$targetId|${target.startTime}|${target.activityName}".toByteArray(Charsets.UTF_8)
            io.mockk.verify(exactly = 1) {
                messageClient.sendMessage(
                    "watch-node-1",
                    "/delete_workout",
                    match { it.contentEquals(expectedPayload) }
                )
            }
            io.mockk.verify(exactly = 1) {
                dataClient.putDataItem(
                    match { it.uri.path == "/deleted_workouts/$targetId" }
                )
            }
        } finally {
            io.mockk.unmockkObject(WearNodeResolver)
            io.mockk.unmockkStatic(com.google.android.gms.wearable.Wearable::class)
        }
    }
}
