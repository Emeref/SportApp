package com.example.sportapp.presentation.workout

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.sportapp.data.db.AppDatabase
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.data.db.WorkoutPointEntity
import com.example.sportapp.presentation.settings.SettingsManager
import io.mockk.coEvery
import io.mockk.mockk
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
import java.io.File
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WearElevationMigrationManagerTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var settingsManager: SettingsManager
    private var storedVersion: Int = 0

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, WearElevationMigrationManager.BACKUP_DIR_NAME).deleteRecursively()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        storedVersion = 0
        settingsManager = mockk(relaxed = true)
        coEvery { settingsManager.getElevationMigrationVersion() } answers { storedVersion }
        coEvery { settingsManager.setElevationMigrationVersion(any()) } answers {
            storedVersion = firstArg()
        }
    }

    @After
    fun tearDown() {
        db.close()
        File(context.filesDir, WearElevationMigrationManager.BACKUP_DIR_NAME).deleteRecursively()
    }

    private fun createNoisyPoints(workoutId: Long, count: Int): List<WorkoutPointEntity> {
        return (0 until count).map { sec ->
            val alt = when {
                sec % 40 == 0 -> 154.5
                sec % 2 == 0 -> 151.3
                else -> 149.7
            }
            WorkoutPointEntity(
                workoutId = workoutId,
                time = String.format(Locale.US, "00:%02d:%02d", sec / 60, sec % 60),
                latitude = 52.23 + sec * 0.00003,
                longitude = 21.01,
                bpm = 110,
                steps = sec * 2,
                stepsMin = 115.0,
                distanceSteps = sec * 2,
                distanceGps = sec * 4,
                speedGps = 5.0,
                speedSteps = 5.0,
                altitude = alt,
                totalAscent = sec * 0.65,
                totalDescent = sec * 0.67,
                calorieMin = 4.5,
                calorieSum = sec * 0.075,
                pressure = 1002.0
            )
        }
    }

    @Test
    fun `migrates finished watch workouts preserving isSynced, skips unfinished and indoor, and is idempotent`() = runBlocking {
        val finishedId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Spacer",
                baseType = "Walking",
                startTime = 1_703_000_000_000L,
                durationFormatted = "03:00",
                durationSeconds = 180L,
                distanceGps = 720.0,
                totalAscent = 150.0,
                totalDescent = 152.0,
                isSynced = true,
                isFinished = true
            )
        )
        db.workoutDao().insertPoints(createNoisyPoints(finishedId, 180))

        val unfinishedId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Bieganie",
                baseType = "Running",
                startTime = 1_703_100_000_000L,
                durationFormatted = "01:00",
                durationSeconds = 60L,
                totalAscent = 40.0,
                totalDescent = 39.0,
                isSynced = false,
                isFinished = false
            )
        )
        db.workoutDao().insertPoints(createNoisyPoints(unfinishedId, 60))

        val manager = WearElevationMigrationManager(
            context = context,
            workoutDao = db.workoutDao(),
            settingsManager = settingsManager
        )

        val report = manager.runMigrationIfNeeded()
        assertNotNull(report)
        assertEquals(1, report!!.recalculatedCount)
        assertTrue(report.failedWorkoutIds.isEmpty())
        assertNull(report.backupFilePath)
        assertEquals(WearElevationMigrationManager.TARGET_MIGRATION_VERSION, storedVersion)

        val migrated = db.workoutDao().getWorkoutById(finishedId)!!
        assertEquals(0.0, migrated.totalAscent ?: -1.0, 0.01)
        assertEquals(0.0, migrated.totalDescent ?: -1.0, 0.01)
        assertTrue("isSynced must stay true so synced workouts are not re-sent to phone", migrated.isSynced)
        assertTrue(migrated.isFinished)

        val activeAfter = db.workoutDao().getWorkoutById(unfinishedId)!!
        assertEquals(40.0, activeAfter.totalAscent ?: 0.0, 0.01)

        // Idempotentność
        assertNull(manager.runMigrationIfNeeded())
    }

    @Test
    fun `rolls back corrupted watch workout 1to1 and retains backup file`() = runBlocking {
        val workoutId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Spacer",
                baseType = "Walking",
                startTime = 1_703_200_000_000L,
                durationFormatted = "02:00",
                durationSeconds = 120L,
                steps = 240,
                distanceGps = 480.0,
                totalAscent = 99.0,
                totalDescent = 98.0,
                isSynced = true,
                isFinished = true
            )
        )
        db.workoutDao().insertPoints(createNoisyPoints(workoutId, 120))
        val originalWorkout = db.workoutDao().getWorkoutById(workoutId)!!
        val originalPoints = db.workoutDao().getPointsForWorkout(workoutId)

        val manager = WearElevationMigrationManager(
            context = context,
            workoutDao = db.workoutDao(),
            settingsManager = settingsManager,
            postWriteHook = { id ->
                // Symulacja uszkodzenia sumy przewyższeń i punktów po zapisie
                db.workoutDao().updateWorkoutElevationFields(
                    id = id,
                    totalAscent = 4321.0,
                    totalDescent = 1234.0,
                    maxAltitude = 900.0,
                    minAltitude = 1.0
                )
                val pts = db.workoutDao().getPointsForWorkout(id)
                db.workoutDao().deletePointsForWorkout(id)
                db.workoutDao().insertPoints(pts.dropLast(3))
            }
        )

        val report = manager.runMigrationIfNeeded()
        assertNotNull(report)
        assertEquals(0, report!!.recalculatedCount)
        assertEquals(listOf(workoutId), report.failedWorkoutIds)
        assertNotNull(report.backupFilePath)
        assertTrue(File(report.backupFilePath!!).exists())

        assertEquals(originalWorkout, db.workoutDao().getWorkoutById(workoutId))
        assertEquals(originalPoints, db.workoutDao().getPointsForWorkout(workoutId))
    }

    @Test
    fun `migrates watch workout with leading null altitude points and skips concurrently deleted workout without orphans`() = runBlocking {
        val leadingNullId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Spacer",
                baseType = "Walking",
                startTime = 1_703_300_000_000L,
                durationFormatted = "02:00",
                durationSeconds = 120L,
                distanceGps = 480.0,
                totalAscent = 95.0,
                totalDescent = 94.0,
                isSynced = true,
                isFinished = true
            )
        )
        val leadingNullPoints = (0 until 120).map { sec ->
            val alt = if (sec < 12) null else if (sec % 2 == 0) 151.2 else 149.8
            WorkoutPointEntity(
                workoutId = leadingNullId,
                time = String.format(Locale.US, "00:%02d:%02d", sec / 60, sec % 60),
                latitude = 52.23 + sec * 0.00003,
                longitude = 21.01,
                bpm = 108,
                steps = sec * 2,
                stepsMin = 112.0,
                distanceSteps = sec * 2,
                distanceGps = sec * 4,
                speedGps = 4.8,
                speedSteps = 4.8,
                altitude = alt,
                totalAscent = if (sec < 12) null else sec * 0.8,
                totalDescent = if (sec < 12) null else sec * 0.8,
                calorieMin = 4.2,
                calorieSum = sec * 0.07,
                pressure = 1004.0
            )
        }
        db.workoutDao().insertPoints(leadingNullPoints)

        val deletedId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Bieganie",
                baseType = "Running",
                startTime = 1_703_400_000_000L,
                durationFormatted = "01:00",
                durationSeconds = 60L,
                totalAscent = 50.0,
                totalDescent = 50.0,
                isSynced = true,
                isFinished = true
            )
        )
        db.workoutDao().insertPoints(createNoisyPoints(deletedId, 60))

        val manager = WearElevationMigrationManager(
            context = context,
            workoutDao = db.workoutDao(),
            settingsManager = settingsManager,
            postWriteHook = { id ->
                if (id == deletedId) {
                    db.workoutDao().deleteWorkoutWithPoints(deletedId)
                }
            }
        )

        val report = manager.runMigrationIfNeeded()
        assertNotNull(report)
        assertEquals(1, report!!.recalculatedCount)
        assertTrue(report.failedWorkoutIds.isEmpty())
        assertEquals(0.0, db.workoutDao().getWorkoutById(leadingNullId)!!.totalAscent ?: -1.0, 0.01)
        assertNull(db.workoutDao().getWorkoutById(deletedId))
        assertTrue(db.workoutDao().getPointsForWorkout(deletedId).isEmpty())
    }

    @Test
    fun `wear v1 to v2 migrates only indoor workouts and excludes outdoor from pre_migration_v2 backup`() = runBlocking {
        storedVersion = 1

        val outdoorId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Spacer",
                baseType = "Walking",
                startTime = 1_703_500_000_000L,
                durationFormatted = "01:00",
                durationSeconds = 60L,
                totalAscent = 15.5,
                totalDescent = 14.5,
                isIndoor = false,
                isSynced = true,
                isFinished = true
            )
        )
        db.workoutDao().insertPoints(createNoisyPoints(outdoorId, 60))

        val indoorId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Wspinaczka ",
                baseType = "Bouldering",
                startTime = 1_703_510_000_000L,
                durationFormatted = "00:15",
                durationSeconds = 15L,
                totalAscent = 0.0,
                totalDescent = 0.0,
                isIndoor = true,
                isSynced = true,
                isFinished = true
            )
        )
        val alts = listOf(0.0, 0.0, 0.0, 0.0, 0.7, 1.4, 2.1, 2.9, 2.9, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        db.workoutDao().insertPoints(
            alts.mapIndexed { idx, alt ->
                WorkoutPointEntity(
                    workoutId = indoorId,
                    time = String.format(Locale.US, "00:00:%02d", idx),
                    latitude = null,
                    longitude = null,
                    bpm = 132,
                    steps = 0,
                    stepsMin = null,
                    distanceSteps = null,
                    distanceGps = null,
                    speedGps = null,
                    speedSteps = null,
                    altitude = alt,
                    totalAscent = 0.0,
                    totalDescent = 0.0,
                    calorieMin = 5.0,
                    calorieSum = idx * 0.1,
                    pressure = null
                )
            }
        )

        var backupText: String? = null
        val manager = WearElevationMigrationManager(
            context = context,
            workoutDao = db.workoutDao(),
            settingsManager = settingsManager,
            postWriteHook = { id ->
                if (id == indoorId) {
                    val file = File(
                        File(context.filesDir, WearElevationMigrationManager.BACKUP_DIR_NAME),
                        "pre_migration_v2.json"
                    )
                    backupText = file.takeIf { it.exists() }?.readText()
                }
            }
        )

        val report = manager.runMigrationIfNeeded()
        assertNotNull(report)
        assertEquals(1, report!!.recalculatedCount)
        assertEquals(1, report.skippedCount)
        assertTrue(report.failedWorkoutIds.isEmpty())
        assertEquals(WearElevationMigrationManager.TARGET_MIGRATION_VERSION, storedVersion)

        // Outdoor untouched & absent from backup
        assertEquals(15.5, db.workoutDao().getWorkoutById(outdoorId)!!.totalAscent ?: 0.0, 0.001)
        assertNotNull(backupText)
        assertTrue(backupText!!.contains("Wspinaczka "))
        assertTrue(!backupText!!.contains("\"Spacer\""))

        // Indoor bouldering recalculated
        val indoorAfter = db.workoutDao().getWorkoutById(indoorId)!!
        assertTrue("Expected Wear migrated indoor ascent >= 2.5m, got ${indoorAfter.totalAscent}", (indoorAfter.totalAscent ?: 0.0) >= 2.5)
        assertTrue("Expected Wear migrated indoor descent >= 2.5m, got ${indoorAfter.totalDescent}", (indoorAfter.totalDescent ?: 0.0) >= 2.5)
        assertTrue("isSynced must remain true after Wear migration", indoorAfter.isSynced)
    }

    @Test
    fun `wear v0 to v2 migrates both noisy outdoor and indoor bouldering with their respective profiles`() = runBlocking {
        storedVersion = 0

        val outdoorId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Spacer",
                baseType = "Walking",
                startTime = 1_703_600_000_000L,
                durationFormatted = "01:00",
                durationSeconds = 60L,
                totalAscent = 65.0,
                totalDescent = 64.0,
                isIndoor = false,
                isSynced = true,
                isFinished = true
            )
        )
        db.workoutDao().insertPoints(createNoisyPoints(outdoorId, 60))

        val indoorId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Wspinaczka ",
                baseType = "Bouldering",
                startTime = 1_703_610_000_000L,
                durationFormatted = "00:15",
                durationSeconds = 15L,
                totalAscent = 0.0,
                totalDescent = 0.0,
                isIndoor = true,
                isSynced = true,
                isFinished = true
            )
        )
        val alts = listOf(0.0, 0.0, 0.0, 0.0, 0.7, 1.4, 2.1, 2.9, 2.9, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        db.workoutDao().insertPoints(
            alts.mapIndexed { idx, alt ->
                WorkoutPointEntity(
                    workoutId = indoorId,
                    time = String.format(Locale.US, "00:00:%02d", idx),
                    latitude = null,
                    longitude = null,
                    bpm = 132,
                    steps = 0,
                    stepsMin = null,
                    distanceSteps = null,
                    distanceGps = null,
                    speedGps = null,
                    speedSteps = null,
                    altitude = alt,
                    totalAscent = 0.0,
                    totalDescent = 0.0,
                    calorieMin = 5.0,
                    calorieSum = idx * 0.1,
                    pressure = null
                )
            }
        )

        val manager = WearElevationMigrationManager(
            context = context,
            workoutDao = db.workoutDao(),
            settingsManager = settingsManager
        )

        val report = manager.runMigrationIfNeeded()
        assertNotNull(report)
        assertEquals(2, report!!.recalculatedCount)
        assertTrue(report.failedWorkoutIds.isEmpty())
        assertEquals(0.0, db.workoutDao().getWorkoutById(outdoorId)!!.totalAscent ?: -1.0, 0.01)
        assertTrue((db.workoutDao().getWorkoutById(indoorId)!!.totalAscent ?: 0.0) >= 2.5)
    }
}
