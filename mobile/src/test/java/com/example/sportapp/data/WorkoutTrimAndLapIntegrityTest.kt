package com.example.sportapp.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.sportapp.data.db.AppDatabase
import com.example.sportapp.data.db.SyncMetadataEntity
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.data.db.WorkoutPointEntity
import com.example.sportapp.data.model.BaseType
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.presentation.settings.WidgetItem
import com.example.sportapp.presentation.stats.ActivityDetailSettingsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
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
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkoutTrimAndLapIntegrityTest {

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
    fun `3-value BVA on LapManager elapsed time parser handles 24h boundary and multi-day workouts`() {
        val lapManager = LapManager()
        val points = listOf(
            WorkoutPointEntity(workoutId = 1L, time = "23:59:59", latitude = 52.0, longitude = 21.0, bpm = 120, steps = 0, stepsMin = 150.0, distanceSteps = 0, distanceGps = 0, speedGps = 10.0, speedSteps = null, altitude = 100.0, totalAscent = 0.0, totalDescent = 0.0, calorieMin = 8.0, calorieSum = 0.0),
            WorkoutPointEntity(workoutId = 1L, time = "24:00:00", latitude = 52.001, longitude = 21.0, bpm = 122, steps = 3, stepsMin = 150.0, distanceSteps = 2, distanceGps = 500, speedGps = 10.0, speedSteps = null, altitude = 101.0, totalAscent = 1.0, totalDescent = 0.0, calorieMin = 8.0, calorieSum = 0.2),
            WorkoutPointEntity(workoutId = 1L, time = "24:00:01", latitude = 52.002, longitude = 21.0, bpm = 124, steps = 6, stepsMin = 150.0, distanceSteps = 4, distanceGps = 1000, speedGps = 10.0, speedSteps = null, altitude = 102.0, totalAscent = 2.0, totalDescent = 0.0, calorieMin = 8.0, calorieSum = 0.4),
            WorkoutPointEntity(workoutId = 1L, time = "30:10:01", latitude = 52.050, longitude = 21.0, bpm = 130, steps = 5000, stepsMin = 155.0, distanceSteps = 3800, distanceGps = 2000, speedGps = 10.5, speedSteps = null, altitude = 120.0, totalAscent = 20.0, totalDescent = 0.0, calorieMin = 9.0, calorieSum = 400.0)
        )

        val laps = lapManager.processLaps(workoutId = 1L, points = points, autoLapDistance = 1000.0)
        assertEquals(2, laps.size)

        // Lap 1 spans 23:59:59 -> 24:00:01 (exact 24h rollover: 2,000 ms, not negative or 0!)
        assertEquals(2_000L, laps[0].durationMillis)
        assertEquals(1000.0, laps[0].distanceMeters, 0.01)
        assertEquals(2, laps[0].avgPaceSecondsPerKm)

        // Lap 2 spans 24:00:01 -> 30:10:01 (6h 10m 00s = 22,200,000 ms)
        assertEquals(22_200_000L, laps[1].durationMillis)
        assertEquals(1000.0, laps[1].distanceMeters, 0.01)
    }

    @Test
    fun `trimWorkout recalculates speeds, pace, bestPace1km, cadence, step length and refreshes workout_laps`() = runBlocking {
        // 300 points: first 60s stationary walk (0..60m, 1 m/s), next 240s fast run (60..1260m, 5 m/s = 18 km/h)
        val workoutId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Running",
                startTime = 1_701_000_000_000L,
                durationFormatted = "05:00",
                durationSeconds = 300L,
                distanceGps = 1260.0,
                avgSpeedGps = 15.12,
                avgPace = 3.96,
                bestPace1km = 3.33,
                autoLapDistance = 500.0,
                isFinished = true,
                isSynced = true
            )
        )

        val rawPoints = (0..300).map { sec ->
            val dist = if (sec <= 60) sec else 60 + (sec - 60) * 5
            val speedKmh = if (sec <= 60) 3.6 else 18.0
            val cad = if (sec <= 60) 100.0 else 180.0
            WorkoutPointEntity(
                workoutId = workoutId,
                time = String.format(Locale.US, "00:%02d:%02d", sec / 60, sec % 60),
                latitude = 52.0 + dist * 0.00001,
                longitude = 21.0,
                bpm = if (sec <= 60) 110 else 160,
                steps = sec * 3,
                stepsMin = cad,
                distanceSteps = dist,
                distanceGps = dist,
                speedGps = speedKmh,
                speedSteps = speedKmh,
                altitude = 100.0 + (sec / 30),
                totalAscent = (sec / 30).toDouble(),
                totalDescent = 0.0,
                calorieMin = 12.0,
                calorieSum = sec * 0.2
            )
        }
        db.workoutDao().insertPoints(rawPoints)
        val savedPoints = db.workoutDao().getPointsForWorkout(workoutId)
        val initialWorkout = db.workoutDao().getWorkoutById(workoutId)!!

        // 1. Trim out the slow first 60s -> keep indices 60..300 (241 points, 1200 m at ~18 km/h)
        repository.trimWorkout(
            workout = initialWorkout,
            startPointId = savedPoints[60].id,
            endPointId = savedPoints[300].id
        )

        val trimmed = db.workoutDao().getWorkoutById(workoutId)!!
        assertEquals(241L, trimmed.durationSeconds)
        assertEquals(1200.0, trimmed.distanceGps ?: 0.0, 0.01)
        assertEquals(17.93, trimmed.avgSpeedGps ?: 0.0, 0.15)
        assertEquals(18.0, trimmed.maxSpeed ?: 0.0, 0.01)
        assertEquals(3.35, trimmed.avgPace ?: 0.0, 0.05)
        assertNotNull(trimmed.bestPace1km)
        assertEquals(3.33, trimmed.bestPace1km!!, 0.05) // 1000 m at 5 m/s = 200 s = 3.333 min
        assertEquals(179.6, trimmed.avgCadence ?: 0.0, 0.5)
        assertNotNull(trimmed.avgStepLength)

        // Laps must be regenerated for 1200 m / 500 m = 3 laps (500m, 500m, 200m)
        val lapsAfterFirstTrim = db.workoutDao().getLapsForWorkout(workoutId)
        assertEquals(3, lapsAfterFirstTrim.size)

        // 2. Trim further down to < 1000 m (indices 0..100 of remaining -> 500 m) -> bestPace1km must clear to null!
        val remainingPoints = db.workoutDao().getPointsForWorkout(workoutId)
        repository.trimWorkout(
            workout = trimmed,
            startPointId = remainingPoints[0].id,
            endPointId = remainingPoints[100].id
        )
        val shortTrimmed = db.workoutDao().getWorkoutById(workoutId)!!
        assertEquals(500.0, shortTrimmed.distanceGps ?: 0.0, 0.01)
        assertNull("bestPace1km must become null when trimmed below 1000 m", shortTrimmed.bestPace1km)
    }

    @Test
    fun `renaming sport definition atomically updates historical workouts, sync metadata and detail settings`() = runBlocking {
        val defId = db.workoutDefinitionDao().insertDefinition(
            WorkoutDefinition(
                name = "Bieg Leśny",
                iconName = "Run",
                sensors = emptyList(),
                baseType = BaseType.RUNNING
            )
        )
        val workoutId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Bieg Leśny",
                startTime = 1_701_100_000_000L,
                durationFormatted = "00:30:00",
                durationSeconds = 1800L,
                isFinished = true,
                isSynced = true
            )
        )
        db.syncMetadataDao().insert(
            SyncMetadataEntity(
                hcRecordId = "hc_forest_1",
                localRecordId = workoutId,
                recordType = "EXERCISE",
                lastSyncTime = 1_701_100_500_000L,
                syncDirection = "TO_HC",
                localModifiedTime = 1_701_100_500_000L,
                hcModifiedTime = 1_701_100_500_000L,
                activityName = "Bieg Leśny"
            )
        )

        val settingsManager = ActivityDetailSettingsManager(context)
        val customColor = 0xFF123456.toInt()
        settingsManager.saveTrackColor("Bieg Leśny", customColor)
        settingsManager.saveVisibleWidgets(
            "Bieg Leśny",
            listOf(WidgetItem("duration", "Duration", isEnabled = true))
        )

        val currentDef = db.workoutDefinitionDao().getDefinitionById(defId)!!
        val renamedDef = currentDef.copy(name = "Trail Running")
        val oldName = db.workoutDefinitionDao().updateDefinitionAndRenameHistory(renamedDef)
        assertEquals("Bieg Leśny", oldName)
        settingsManager.migrateSettingsOnRename(oldName!!, "Trail Running")

        assertEquals("Trail Running", db.workoutDao().getWorkoutById(workoutId)?.activityName)
        assertEquals("Trail Running", db.syncMetadataDao().getByHCId("hc_forest_1")?.activityName)
        assertEquals(listOf("Trail Running"), repository.getUniqueActivityTypes())

        val migratedSettings = settingsManager.getSettingsFlow("Trail Running").first()
        assertEquals(customColor, migratedSettings.trackColor)
        assertEquals("duration", migratedSettings.visibleWidgets.first().id)

        // Old key must fall back to default color (cleaned up)
        val oldSettings = settingsManager.getSettingsFlow("Bieg Leśny").first()
        assertEquals(ActivityDetailSettingsManager.DEFAULT_COLOR, oldSettings.trackColor)
    }

    @Test
    fun `concurrent getActivityItems calls format dates safely with DateTimeFormatter`() = runBlocking {
        repeat(15) { idx ->
            db.workoutDao().insertWorkout(
                WorkoutEntity(
                    activityName = "Running",
                    startTime = 1_701_200_000_000L + idx * 86_400_000L,
                    durationFormatted = "00:20:00",
                    durationSeconds = 1200L
                )
            )
        }

        val results = (1..16).map {
            async(Dispatchers.Default) {
                repository.getActivityItems().map { it.date }
            }
        }.awaitAll()

        val baseline = results.first()
        assertEquals(15, baseline.size)
        results.forEach { list ->
            assertEquals(baseline, list)
            assertTrue(list.all { it.matches(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}")) })
        }
    }
}
