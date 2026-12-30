package com.example.sportapp.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.sportapp.data.db.AppDatabase
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.data.db.WorkoutPointEntity
import com.example.sportapp.data.model.BaseType
import com.example.sportapp.data.model.WorkoutLap
import com.example.sportapp.presentation.settings.MobileSettingsManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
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
import java.io.File
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ElevationMigrationManagerTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var settingsManager: MobileSettingsManager
    private var storedVersion: Int = 0
    private var storedFailedReport: List<FailedElevationMigrationItem> = emptyList()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, ElevationMigrationManager.BACKUP_DIR_NAME).deleteRecursively()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        storedVersion = 0
        storedFailedReport = emptyList()
        settingsManager = mockk(relaxed = true)
        coEvery { settingsManager.getElevationMigrationVersion() } answers { storedVersion }
        coEvery { settingsManager.setElevationMigrationVersion(any()) } answers {
            storedVersion = firstArg()
        }
        coEvery { settingsManager.saveElevationMigrationFailedReport(any()) } answers {
            storedFailedReport = firstArg()
        }
        coEvery { settingsManager.clearElevationMigrationFailedReport() } answers {
            storedFailedReport = emptyList()
        }
    }

    @After
    fun tearDown() {
        db.close()
        File(context.filesDir, ElevationMigrationManager.BACKUP_DIR_NAME).deleteRecursively()
    }

    private fun createNoisyWalkPoints(workoutId: Long, count: Int): List<WorkoutPointEntity> {
        return (0 until count).map { sec ->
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
                distanceGps = sec * 4,
                speedGps = 5.0,
                speedSteps = 5.0,
                altitude = alt,
                totalAscent = sec * 0.65,
                totalDescent = sec * 0.67,
                calorieMin = 4.5,
                calorieSum = sec * 0.075,
                pressure = 1000.0 - (alt - 150.0) * 0.12
            )
        }
    }

    @Test
    fun `migrates auto-lap and manual-lap workouts, skips indoor and unfinished, cleans backup, and is idempotent`() = runBlocking {
        // 1. Zakończony spacer z autoLapDistance = 500 m
        val walkAutoLapId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Spacer",
                baseType = BaseType.WALKING,
                startTime = 1_702_000_000_000L,
                durationFormatted = "05:00",
                durationSeconds = 300L,
                distanceGps = 1200.0,
                totalCalories = 210.0,
                avgBpm = 105.0,
                maxBpm = 122,
                totalAscent = 195.0,
                totalDescent = 202.0,
                autoLapDistance = 500.0,
                hcSessionId = "hc-123",
                isExportedToStrava = true,
                isFinished = true,
                isSynced = true
            )
        )
        db.workoutDao().insertPoints(createNoisyWalkPoints(walkAutoLapId, 300))

        // 2. Zakończony spacer z ręcznymi odcinkami (autoLapDistance = null)
        val walkManualLapId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Wędrówka",
                baseType = BaseType.HIKING,
                startTime = 1_702_100_000_000L,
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
        db.workoutDao().insertPoints(createNoisyWalkPoints(walkManualLapId, 180))
        db.workoutDao().insertLaps(
            listOf(
                WorkoutLap(
                    workoutId = walkManualLapId,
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
                    workoutId = walkManualLapId,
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

        // 3. Trening halowy bez wysokości -> pominięty bez błędu
        val indoorId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Siłownia",
                baseType = BaseType.STRENGTH_TRAINING,
                startTime = 1_702_200_000_000L,
                durationFormatted = "01:00",
                durationSeconds = 60L,
                isFinished = true
            )
        )
        db.workoutDao().insertPoints(
            listOf(
                WorkoutPointEntity(
                    workoutId = indoorId,
                    time = "00:00:01",
                    latitude = null,
                    longitude = null,
                    bpm = 125,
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

        // 4. Aktywny niezakończony trening (isFinished = false) -> nie może zostać dotknięty
        val activeId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Bieganie",
                baseType = BaseType.RUNNING,
                startTime = 1_702_300_000_000L,
                durationFormatted = "01:00",
                durationSeconds = 60L,
                totalAscent = 42.0,
                totalDescent = 41.0,
                isFinished = false
            )
        )
        db.workoutDao().insertPoints(createNoisyWalkPoints(activeId, 60))

        val manager = ElevationMigrationManager(
            context = context,
            workoutDao = db.workoutDao(),
            workoutDefinitionDao = db.workoutDefinitionDao(),
            lapManager = LapManager(),
            settingsManager = settingsManager
        )

        val report = manager.runMigrationIfNeeded()
        assertNotNull(report)
        assertEquals(2, report!!.recalculatedCount)
        assertEquals(1, report.skippedCount)
        assertTrue(report.failedItems.isEmpty())
        assertNull("Backup file should be deleted after 100% clean migration", report.backupFilePath)
        assertEquals(2, manager.completedSuccessCount.value)
        assertEquals(ElevationMigrationManager.TARGET_MIGRATION_VERSION, storedVersion)
        assertTrue(storedFailedReport.isEmpty())

        // Weryfikacja treningu 1 (auto-lapy + niezmienność pól nie-wysokościowych)
        val updated1 = db.workoutDao().getWorkoutById(walkAutoLapId)!!
        assertEquals(0.0, updated1.totalAscent ?: -1.0, 0.01)
        assertEquals(0.0, updated1.totalDescent ?: -1.0, 0.01)
        assertEquals(154.5, updated1.maxAltitude ?: 0.0, 0.01)
        assertEquals(149.7, updated1.minAltitude ?: 0.0, 0.01)
        assertEquals("hc-123", updated1.hcSessionId)
        assertTrue(updated1.isExportedToStrava)
        assertEquals(1200.0, updated1.distanceGps ?: 0.0, 0.01)
        val laps1 = db.workoutDao().getLapsForWorkout(walkAutoLapId)
        assertTrue(laps1.size >= 2)
        assertTrue(laps1.all { it.totalAscent == 0.0 && it.totalDescent == 0.0 })

        // Weryfikacja treningu 2 (ręczne lapy zaktualizowane)
        val laps2 = db.workoutDao().getLapsForWorkout(walkManualLapId)
        assertEquals(2, laps2.size)
        assertTrue(laps2.all { it.totalAscent == 0.0 && it.totalDescent == 0.0 })

        // Weryfikacja treningu 4 (niezakończony) — nienaruszony
        val activeAfter = db.workoutDao().getWorkoutById(activeId)!!
        assertEquals(42.0, activeAfter.totalAscent ?: 0.0, 0.01)

        // Idempotentność: ponowne uruchomienie zwraca null
        val secondRun = manager.runMigrationIfNeeded()
        assertNull(secondRun)
    }

    @Test
    fun `rolls back corrupted workout to exact 1to1 backup, keeps healthy workout, retains backup file, and saves failure report`() = runBlocking {
        val healthyId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Spacer",
                baseType = BaseType.WALKING,
                startTime = 1_702_400_000_000L,
                durationFormatted = "03:00",
                durationSeconds = 180L,
                distanceGps = 720.0,
                totalAscent = 150.0,
                totalDescent = 148.0,
                isFinished = true
            )
        )
        db.workoutDao().insertPoints(createNoisyWalkPoints(healthyId, 180))

        val brokenStartTime = 1_702_500_000_000L
        val brokenId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Bieganie",
                baseType = BaseType.RUNNING,
                startTime = brokenStartTime,
                durationFormatted = "03:00",
                durationSeconds = 180L,
                distanceGps = 900.0,
                totalCalories = 250.0,
                totalAscent = 195.0,
                totalDescent = 202.0,
                autoLapDistance = null,
                isFinished = true
            )
        )
        db.workoutDao().insertPoints(createNoisyWalkPoints(brokenId, 180))
        db.workoutDao().insertLaps(
            listOf(
                WorkoutLap(
                    workoutId = brokenId,
                    lapNumber = 1,
                    durationMillis = 180_000L,
                    distanceMeters = 900.0,
                    avgPaceSecondsPerKm = 330,
                    avgSpeed = 10.8,
                    maxSpeed = 12.0,
                    avgHeartRate = 150,
                    maxHeartRate = 165,
                    totalAscent = 195.0,
                    totalDescent = 202.0,
                    startLocationIndex = 0,
                    endLocationIndex = 179
                )
            )
        )

        val originalBrokenWorkout = db.workoutDao().getWorkoutById(brokenId)!!
        val originalBrokenPoints = db.workoutDao().getPointsForWorkout(brokenId)
        val originalBrokenLaps = db.workoutDao().getLapsForWorkout(brokenId)

        // Symulacja uszkodzenia danych po zapisie w DB wyłącznie dla brokenId (uszkodzone punkty + błędna suma podejść)
        val manager = ElevationMigrationManager(
            context = context,
            workoutDao = db.workoutDao(),
            workoutDefinitionDao = db.workoutDefinitionDao(),
            lapManager = LapManager(),
            settingsManager = settingsManager,
            postWriteHook = { id ->
                if (id == brokenId) {
                    db.workoutDao().updateWorkoutElevationFields(
                        id = brokenId,
                        totalAscent = 9999.0,
                        totalDescent = 8888.0,
                        maxAltitude = 500.0,
                        minAltitude = 10.0
                    )
                    val pts = db.workoutDao().getPointsForWorkout(brokenId)
                    db.workoutDao().deletePointsForWorkout(brokenId)
                    db.workoutDao().insertPoints(pts.dropLast(5))
                }
            }
        )

        val report = manager.runMigrationIfNeeded()
        assertNotNull(report)
        assertEquals(1, report!!.recalculatedCount)
        assertEquals(1, report.failedItems.size)
        assertEquals(brokenId, report.failedItems.first().workoutId)
        assertEquals("Bieganie", report.failedItems.first().activityName)
        assertEquals(brokenStartTime, report.failedItems.first().startTime)
        assertNull("Success snackbar must NOT fire when any activity failed", manager.completedSuccessCount.value)
        assertEquals(1, storedFailedReport.size)
        assertEquals(brokenId, storedFailedReport.first().workoutId)

        // Plik backupu musi pozostać na dysku dla bezpieczeństwa przy częściowym niepowodzeniu
        assertNotNull(report.backupFilePath)
        assertTrue(File(report.backupFilePath!!).exists())

        // Poprawny trening został przeliczony
        assertEquals(0.0, db.workoutDao().getWorkoutById(healthyId)!!.totalAscent ?: -1.0, 0.01)

        // Uszkodzony trening został przywrócony 1:1 (rekord + wszystkie punkty + wszystkie lapy)
        assertEquals(originalBrokenWorkout, db.workoutDao().getWorkoutById(brokenId))
        assertEquals(originalBrokenPoints, db.workoutDao().getPointsForWorkout(brokenId))
        assertEquals(originalBrokenLaps, db.workoutDao().getLapsForWorkout(brokenId))
        coVerify(exactly = 1) { settingsManager.saveElevationMigrationFailedReport(any()) }
    }

    @Test
    fun `rolls back workout cleanly when exception occurs during migration step`() = runBlocking {
        val workoutId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Rower",
                baseType = BaseType.CYCLING,
                startTime = 1_702_600_000_000L,
                durationFormatted = "02:00",
                durationSeconds = 120L,
                distanceGps = 1500.0,
                totalAscent = 88.0,
                totalDescent = 91.0,
                isFinished = true
            )
        )
        db.workoutDao().insertPoints(createNoisyWalkPoints(workoutId, 120))
        val originalWorkout = db.workoutDao().getWorkoutById(workoutId)!!
        val originalPoints = db.workoutDao().getPointsForWorkout(workoutId)

        val manager = ElevationMigrationManager(
            context = context,
            workoutDao = db.workoutDao(),
            workoutDefinitionDao = db.workoutDefinitionDao(),
            lapManager = LapManager(),
            settingsManager = settingsManager,
            postWriteHook = { throw RuntimeException("Simulated storage write error") }
        )

        val report = manager.runMigrationIfNeeded()
        assertNotNull(report)
        assertEquals(0, report!!.recalculatedCount)
        assertEquals(1, report.failedItems.size)
        assertEquals("Rower", report.failedItems.first().activityName)
        assertEquals(originalWorkout, db.workoutDao().getWorkoutById(workoutId))
        assertEquals(originalPoints, db.workoutDao().getPointsForWorkout(workoutId))
        assertNotNull(report.backupFilePath)
        assertTrue(File(report.backupFilePath!!).exists())
    }

    @Test
    fun `verifyPostUpdateConsistency catches non-monotonic points and minAltitude above maxAltitude`() {
        val origW = WorkoutEntity(
            id = 1L,
            activityName = "Spacer",
            baseType = BaseType.WALKING,
            startTime = 1000L,
            durationFormatted = "00:02",
            durationSeconds = 2L,
            totalAscent = 10.0,
            totalDescent = 5.0
        )
        val p0 = WorkoutPointEntity(
            id = 1L, workoutId = 1L, time = "00:00:00",
            latitude = null, longitude = null, bpm = null, steps = null, stepsMin = null,
            distanceSteps = null, distanceGps = null, speedGps = null, speedSteps = null,
            altitude = 100.0, totalAscent = 0.0, totalDescent = 0.0, calorieMin = null, calorieSum = null
        )
        val p1 = p0.copy(id = 2L, time = "00:00:01", altitude = 105.0, totalAscent = 5.0)
        val expW = origW.copy(totalAscent = 5.0, totalDescent = 0.0, minAltitude = 100.0, maxAltitude = 105.0)
        val expPts = listOf(p0.copy(totalAscent = 0.0, totalDescent = 0.0), p1.copy(totalAscent = 5.0, totalDescent = 0.0))

        // 1. Poprawny stan -> null (brak błędu)
        assertNull(
            ElevationMigrationManager.verifyPostUpdateConsistency(
                origW, listOf(p0, p1), emptyList(),
                expW, expPts, null,
                expW, expPts, emptyList()
            )
        )

        // 2. minAltitude > maxAltitude -> wykryte!
        val badMinMax = expW.copy(minAltitude = 120.0, maxAltitude = 100.0)
        assertEquals(
            "min_altitude_greater_than_max",
            ElevationMigrationManager.verifyPostUpdateConsistency(
                origW, listOf(p0, p1), emptyList(),
                expW, expPts, null,
                badMinMax, expPts, emptyList()
            )
        )

        // 3. Niemonotoniczne punkty (p0=5.0 -> p1=2.0) -> wykryte!
        val nonMonotonicPts = listOf(p0.copy(totalAscent = 5.0, totalDescent = 0.0), p1.copy(totalAscent = 2.0, totalDescent = 0.0))
        val nonMonotonicReason = ElevationMigrationManager.verifyPostUpdateConsistency(
            origW, listOf(p0, p1), emptyList(),
            expW, expPts, null,
            expW, nonMonotonicPts, emptyList()
        )
        assertFalse(nonMonotonicReason.isNullOrBlank())
    }

    @Test
    fun `migrates real-world watch workout with leading null altitude points before barometer calibration`() = runBlocking {
        val workoutId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Spacer",
                baseType = BaseType.WALKING,
                startTime = 1_702_700_000_000L,
                durationFormatted = "02:00",
                durationSeconds = 120L,
                distanceGps = 480.0,
                totalAscent = 110.0,
                totalDescent = 115.0,
                isFinished = true
            )
        )
        // Pierwsze 15 s przed kalibracją GPS->barometr ma altitude == null i totalAscent == null
        val points = (0 until 120).map { sec ->
            val alt = if (sec < 15) null else if (sec % 2 == 0) 151.2 else 149.8
            WorkoutPointEntity(
                workoutId = workoutId,
                time = String.format(Locale.US, "00:%02d:%02d", sec / 60, sec % 60),
                latitude = 52.23 + sec * 0.00003,
                longitude = 21.01,
                bpm = 104,
                steps = sec * 2,
                stepsMin = 112.0,
                distanceSteps = sec * 2,
                distanceGps = sec * 4,
                speedGps = 4.8,
                speedSteps = 4.8,
                altitude = alt,
                totalAscent = if (sec < 15) null else sec * 0.9,
                totalDescent = if (sec < 15) null else sec * 0.95,
                calorieMin = 4.2,
                calorieSum = sec * 0.07,
                pressure = 1004.0
            )
        }
        db.workoutDao().insertPoints(points)

        val manager = ElevationMigrationManager(
            context = context,
            workoutDao = db.workoutDao(),
            workoutDefinitionDao = db.workoutDefinitionDao(),
            lapManager = LapManager(),
            settingsManager = settingsManager
        )

        val report = manager.runMigrationIfNeeded()
        assertNotNull(report)
        assertEquals(1, report!!.recalculatedCount)
        assertTrue("Leading null altitude points must pass verification without rollback", report.failedItems.isEmpty())

        val reloadedPoints = db.workoutDao().getPointsForWorkout(workoutId)
        assertTrue(reloadedPoints.take(15).all { it.totalAscent == null && it.totalDescent == null })
        assertEquals(0.0, reloadedPoints.last().totalAscent ?: -1.0, 0.01)
    }

    @Test
    fun `backup serialization handles special floating point values and concurrent delete leaves no orphaned points`() = runBlocking {
        // Trening 1 z historycznym Double.NaN w polu nie-wysokościowym (nie może wysadzić Gson backupu!)
        val nanWorkoutId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Spacer",
                baseType = BaseType.WALKING,
                startTime = 1_702_800_000_000L,
                durationFormatted = "01:00",
                durationSeconds = 60L,
                avgPace = Double.NaN,
                totalAscent = 55.0,
                totalDescent = 54.0,
                isFinished = true
            )
        )
        db.workoutDao().insertPoints(createNoisyWalkPoints(nanWorkoutId, 60))

        // Trening 2 zostanie równolegle usunięty w trakcie migracji -> zero osieroconych punktów!
        val deletedWorkoutId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Bieganie",
                baseType = BaseType.RUNNING,
                startTime = 1_702_850_000_000L,
                durationFormatted = "01:00",
                durationSeconds = 60L,
                totalAscent = 60.0,
                totalDescent = 60.0,
                isFinished = true
            )
        )
        db.workoutDao().insertPoints(createNoisyWalkPoints(deletedWorkoutId, 60))

        val manager = ElevationMigrationManager(
            context = context,
            workoutDao = db.workoutDao(),
            workoutDefinitionDao = db.workoutDefinitionDao(),
            lapManager = LapManager(),
            settingsManager = settingsManager,
            postWriteHook = { id ->
                if (id == deletedWorkoutId) {
                    val w = db.workoutDao().getWorkoutById(deletedWorkoutId)
                    if (w != null) db.workoutDao().deleteWorkoutWithAllData(w)
                }
            }
        )

        val report = manager.runMigrationIfNeeded()
        assertNotNull(report)
        assertEquals(1, report!!.recalculatedCount)
        assertTrue(report.failedItems.isEmpty())
        assertNull(db.workoutDao().getWorkoutById(deletedWorkoutId))
        assertTrue("Deleted workout must not leave orphaned points", db.workoutDao().getPointsForWorkout(deletedWorkoutId).isEmpty())
    }

    @Test
    fun `aborts without modifying any workout or bumping version when backup file cannot be created`() = runBlocking {
        val workoutId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Spacer",
                baseType = BaseType.WALKING,
                startTime = 1_702_900_000_000L,
                durationFormatted = "01:00",
                durationSeconds = 60L,
                totalAscent = 77.0,
                totalDescent = 75.0,
                isFinished = true
            )
        )
        db.workoutDao().insertPoints(createNoisyWalkPoints(workoutId, 60))

        // Zablokuj utworzenie katalogu backupu (zwykły plik pod ścieżką katalogu)
        val blockingFile = File(context.filesDir, ElevationMigrationManager.BACKUP_DIR_NAME)
        blockingFile.writeText("blocker")

        val manager = ElevationMigrationManager(
            context = context,
            workoutDao = db.workoutDao(),
            workoutDefinitionDao = db.workoutDefinitionDao(),
            lapManager = LapManager(),
            settingsManager = settingsManager
        )

        val report = manager.runMigrationIfNeeded()
        assertNull("Migration must abort cleanly when backup cannot be created", report)
        assertEquals(0, storedVersion)
        assertEquals(77.0, db.workoutDao().getWorkoutById(workoutId)!!.totalAscent ?: 0.0, 0.01)
    }
}
