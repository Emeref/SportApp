package com.example.sportapp.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.sportapp.TextsMobilePL
import com.example.sportapp.data.db.AppDatabase
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.data.db.WorkoutPointEntity
import com.example.sportapp.data.model.BaseType
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.model.WorkoutLap
import com.example.sportapp.presentation.settings.HealthData
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ElevationAndRecalculationTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repository: WorkoutRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = WorkoutRepository(
            context = context,
            workoutDao = db.workoutDao(),
            workoutDefinitionDao = db.workoutDefinitionDao(),
            lapManager = LapManager()
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `recalculateWorkoutElevation cleans legacy inflated ascent and refreshes points and laps`() = runBlocking {
        val workoutId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Spacer",
                baseType = BaseType.WALKING,
                startTime = 1_702_000_000_000L,
                durationFormatted = "05:00",
                durationSeconds = 300L,
                distanceGps = 1200.0,
                totalAscent = 195.0,
                totalDescent = 202.0,
                autoLapDistance = 500.0,
                isFinished = true,
                isSynced = true
            )
        )

        // 300 punktów płaskiego spaceru z szumem barometru +/-1.5 m i podmuchami +4.5 m
        val noisyPoints = (0 until 300).map { sec ->
            val alt = when {
                sec % 40 == 0 -> 154.5
                sec % 2 == 0 -> 151.3
                else -> 149.7
            }
            WorkoutPointEntity(
                workoutId = workoutId,
                time = String.format(Locale.US, "00:%02d:%02d", sec / 60, sec % 60),
                latitude = 52.2300 + sec * 0.00003,
                longitude = 21.0100,
                bpm = 105,
                steps = sec * 2,
                stepsMin = 115.0,
                distanceSteps = sec * 2,
                distanceGps = sec * 4, // 0..1196 m
                speedGps = 5.0,
                speedSteps = 5.0,
                altitude = alt,
                totalAscent = sec * 0.65, // stare zawyżone wartości
                totalDescent = sec * 0.67,
                calorieMin = 4.5,
                calorieSum = sec * 0.075,
                pressure = 1000.0 - (alt - 150.0) * 0.12
            )
        }
        db.workoutDao().insertPoints(noisyPoints)

        val result = repository.recalculateWorkoutElevation(workoutId)
        assertNotNull(result)
        assertEquals(ElevationSource.BAROMETER, result!!.source)
        assertEquals(195.0, result.previousAscent ?: 0.0, 0.01)
        assertEquals(0.0, result.newAscent, 0.01)
        assertEquals(0.0, result.newDescent, 0.01)

        val updatedWorkout = db.workoutDao().getWorkoutById(workoutId)!!
        assertEquals(0.0, updatedWorkout.totalAscent ?: -1.0, 0.01)
        assertEquals(0.0, updatedWorkout.totalDescent ?: -1.0, 0.01)
        assertEquals(154.5, updatedWorkout.maxAltitude ?: 0.0, 0.01)
        assertEquals(149.7, updatedWorkout.minAltitude ?: 0.0, 0.01)

        val updatedPoints = db.workoutDao().getPointsForWorkout(workoutId)
        assertEquals(0.0, updatedPoints.last().totalAscent ?: -1.0, 0.01)
        assertEquals(0.0, updatedPoints.last().totalDescent ?: -1.0, 0.01)

        val updatedLaps = db.workoutDao().getLapsForWorkout(workoutId)
        assertTrue("Expected regenerated laps", updatedLaps.size >= 2)
        assertTrue("All laps should have 0m phantom ascent", updatedLaps.all { it.totalAscent == 0.0 && it.totalDescent == 0.0 })
    }

    @Test
    fun `recalculateWorkoutElevation returns null for indoor workout without altitude`() = runBlocking {
        val workoutId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Siłownia",
                baseType = BaseType.STRENGTH_TRAINING,
                startTime = 1_702_100_000_000L,
                durationFormatted = "01:00",
                durationSeconds = 60L,
                isFinished = true
            )
        )
        db.workoutDao().insertPoints(
            listOf(
                WorkoutPointEntity(
                    workoutId = workoutId,
                    time = "00:00:01",
                    latitude = null,
                    longitude = null,
                    bpm = 120,
                    steps = null,
                    stepsMin = null,
                    distanceSteps = null,
                    distanceGps = null,
                    speedGps = null,
                    speedSteps = null,
                    altitude = null,
                    totalAscent = null,
                    totalDescent = null,
                    calorieMin = 7.0,
                    calorieSum = 0.1
                )
            )
        )

        val result = repository.recalculateWorkoutElevation(workoutId)
        assertNull(result)
    }

    @Test
    fun `recalculateWorkoutElevation updates pre-existing manual laps when autoLapDistance is null`() = runBlocking {
        val workoutId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Spacer",
                baseType = BaseType.WALKING,
                startTime = 1_702_150_000_000L,
                durationFormatted = "03:00",
                durationSeconds = 180L,
                distanceGps = 720.0,
                totalAscent = 160.0,
                totalDescent = 155.0,
                autoLapDistance = null,
                isFinished = true,
                isSynced = true
            )
        )
        val noisyPoints = (0 until 180).map { sec ->
            val alt = if (sec % 2 == 0) 151.4 else 149.6
            WorkoutPointEntity(
                workoutId = workoutId,
                time = String.format(Locale.US, "00:%02d:%02d", sec / 60, sec % 60),
                latitude = 52.23 + sec * 0.00003,
                longitude = 21.01,
                bpm = 102,
                steps = sec * 2,
                stepsMin = 110.0,
                distanceSteps = sec * 2,
                distanceGps = sec * 4,
                speedGps = 4.8,
                speedSteps = 4.8,
                altitude = alt,
                totalAscent = sec * 0.9,
                totalDescent = sec * 0.85,
                calorieMin = 4.0,
                calorieSum = sec * 0.06,
                pressure = 1005.0
            )
        }
        db.workoutDao().insertPoints(noisyPoints)
        db.workoutDao().insertLaps(
            listOf(
                WorkoutLap(
                    workoutId = workoutId,
                    lapNumber = 1,
                    durationMillis = 90_000L,
                    distanceMeters = 360.0,
                    avgPaceSecondsPerKm = 750,
                    avgSpeed = 4.8,
                    maxSpeed = 5.2,
                    avgHeartRate = 102,
                    maxHeartRate = 110,
                    totalAscent = 80.0,
                    totalDescent = 75.0,
                    startLocationIndex = 0,
                    endLocationIndex = 89
                ),
                WorkoutLap(
                    workoutId = workoutId,
                    lapNumber = 2,
                    durationMillis = 90_000L,
                    distanceMeters = 360.0,
                    avgPaceSecondsPerKm = 750,
                    avgSpeed = 4.8,
                    maxSpeed = 5.2,
                    avgHeartRate = 102,
                    maxHeartRate = 110,
                    totalAscent = 80.0,
                    totalDescent = 80.0,
                    startLocationIndex = 90,
                    endLocationIndex = 179
                )
            )
        )

        val result = repository.recalculateWorkoutElevation(workoutId)
        assertNotNull(result)
        assertEquals(0.0, result!!.newAscent, 0.01)

        val updatedLaps = db.workoutDao().getLapsForWorkout(workoutId)
        assertEquals(2, updatedLaps.size)
        assertTrue("Manual laps must also have stale ascent cleared", updatedLaps.all { it.totalAscent == 0.0 && it.totalDescent == 0.0 })
    }

    @Test
    fun `trimWorkout recalculates elevation with ElevationProcessor instead of carrying old noisy deltas`() = runBlocking {
        val workoutId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Spacer",
                baseType = BaseType.WALKING,
                startTime = 1_702_200_000_000L,
                durationFormatted = "02:00",
                durationSeconds = 120L,
                distanceGps = 360.0,
                totalAscent = 100.0,
                totalDescent = 100.0,
                isFinished = true
            )
        )
        val pts = (0 until 120).map { sec ->
            // Płaski teren z drobnym szumem +/-1.2 m, ale stare totalAscent sztucznie rosło o +1 m/s
            val alt = if (sec % 2 == 0) 151.2 else 148.8
            WorkoutPointEntity(
                workoutId = workoutId,
                time = String.format(Locale.US, "00:%02d:%02d", sec / 60, sec % 60),
                latitude = 52.23 + sec * 0.00002,
                longitude = 21.01,
                bpm = 100,
                steps = sec * 2,
                stepsMin = 110.0,
                distanceSteps = sec * 2,
                distanceGps = sec * 3,
                speedGps = 4.5,
                speedSteps = 4.5,
                altitude = alt,
                totalAscent = sec.toDouble(),
                totalDescent = sec.toDouble(),
                calorieMin = 4.0,
                calorieSum = sec * 0.06,
                pressure = 1005.0
            )
        }
        db.workoutDao().insertPoints(pts)
        val saved = db.workoutDao().getPointsForWorkout(workoutId)
        val workout = db.workoutDao().getWorkoutById(workoutId)!!

        repository.trimWorkout(workout, saved[20].id, saved[100].id)

        val trimmed = db.workoutDao().getWorkoutById(workoutId)!!
        assertEquals(0.0, trimmed.totalAscent ?: -1.0, 0.01)
        assertEquals(0.0, trimmed.totalDescent ?: -1.0, 0.01)
    }

    @Test
    fun `GpxImporter suppresses plus-minus 2m flat GPS noise while preserving real 40m climb`() {
        val def = WorkoutDefinition(
            id = 1L,
            name = "Hiking",
            iconName = "Hiking",
            sensors = emptyList(),
            baseType = BaseType.HIKING
        )
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?><gpx version=\"1.1\"><trk><trkseg>")
        // 30 punktów płaskich z szumem GPS +/-2.0 m
        for (i in 0 until 30) {
            val ele = if (i % 2 == 0) 202.0 else 198.0
            val lat = 50.0 + i * 0.0001
            sb.append("<trkpt lat=\"$lat\" lon=\"20.0\"><ele>$ele</ele><time>2026-05-01T10:00:%02dZ</time></trkpt>".format(Locale.US, i))
        }
        sb.append("</trkseg></trk></gpx>")

        val flatResult = GpxImporter().importGpx(
            inputStream = ByteArrayInputStream(sb.toString().toByteArray()),
            definition = def,
            healthData = HealthData(),
            texts = TextsMobilePL
        )
        assertEquals(BaseType.HIKING, flatResult.workout.baseType)
        assertEquals(0.0, flatResult.workout.totalAscent ?: -1.0, 0.01)
        assertEquals(0.0, flatResult.workout.totalDescent ?: -1.0, 0.01)

        // Prawdziwe podejście +40 m w 40 sekund (1 m/s) + 10 s plateau
        val climbSb = StringBuilder()
        climbSb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?><gpx version=\"1.1\"><trk><trkseg>")
        for (i in 0 until 50) {
            val ele = 200.0 + minOf(i, 40).toDouble()
            val lat = 50.0 + i * 0.00005
            climbSb.append("<trkpt lat=\"$lat\" lon=\"20.0\"><ele>$ele</ele><time>2026-05-01T10:01:%02dZ</time></trkpt>".format(Locale.US, i))
        }
        climbSb.append("</trkseg></trk></gpx>")

        val climbResult = GpxImporter().importGpx(
            inputStream = ByteArrayInputStream(climbSb.toString().toByteArray()),
            definition = def,
            healthData = HealthData(),
            texts = TextsMobilePL
        )
        assertEquals(BaseType.HIKING, climbResult.workout.baseType)
        assertTrue(
            "Expected ~40m climb in GPX import, got ${climbResult.workout.totalAscent}",
            (climbResult.workout.totalAscent ?: 0.0) in 33.0..41.0
        )
        assertEquals(0.0, climbResult.workout.totalDescent ?: -1.0, 0.01)
    }

    @Test
    fun `mobile AltitudeManager calibrates baro, rejects zero accuracy, and locks datum`() {
        val manager = AltitudeManager()
        manager.reset(hasBarometer = false)
        assertNull(manager.setGpsAltitude(400.0, verticalAccuracyMeters = 80.0f, isMsl = true))
        assertNull(manager.setGpsAltitude(400.0, verticalAccuracyMeters = 0.0f, isMsl = true))
        assertEquals(225.0, manager.setGpsAltitude(225.0, verticalAccuracyMeters = 8.0f, isMsl = true) ?: 0.0, 0.01)
        assertEquals(ElevationSource.GPS, manager.activeSource)
        // Inny datum (WGS84) nie nadpisuje ustalonego MSL
        assertEquals(225.0, manager.setGpsAltitude(265.0, verticalAccuracyMeters = 5.0f, isMsl = false) ?: 0.0, 0.01)
    }
}
