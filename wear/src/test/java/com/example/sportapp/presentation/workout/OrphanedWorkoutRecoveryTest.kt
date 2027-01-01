package com.example.sportapp.presentation.workout

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.sportapp.data.db.AppDatabase
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.data.db.WorkoutPointEntity
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.presentation.sensors.WorkoutStatus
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
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OrphanedWorkoutRecoveryTest {

    private lateinit var db: AppDatabase
    private lateinit var fakeSessionStorage: FakeActiveSessionStorage
    private lateinit var dataLayerManager: DataLayerManager

    private class FakeActiveSessionStorage(
        var current: PersistedActiveSession = PersistedActiveSession()
    ) : ActiveSessionStorage {
        override suspend fun readSession(): PersistedActiveSession = current

        override suspend fun saveCheckpoint(
            workoutId: Long,
            definitionId: Long,
            activityName: String,
            status: WorkoutStatus,
            accumulatedDurationSeconds: Long,
            checkpointTimeMillis: Long
        ) {
            current = PersistedActiveSession(
                activeWorkoutId = workoutId,
                definitionId = definitionId,
                activityName = activityName,
                status = status,
                accumulatedDurationSeconds = accumulatedDurationSeconds,
                lastCheckpointAt = checkpointTimeMillis
            )
        }

        override suspend fun clearSession() {
            current = PersistedActiveSession()
        }
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        fakeSessionStorage = FakeActiveSessionStorage()
        dataLayerManager = mockk(relaxed = true)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `battery death during active workout recovers 120 points, recomputes stats, marks finished and triggers sync`() = runBlocking {
        val workoutId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Running",
                startTime = 1_700_300_000_000L,
                durationFormatted = "00:15",
                durationSeconds = 15L, // Stale header before last 120s point flush
                isFinished = false,
                isSynced = false
            )
        )

        val points = (1..120).map { sec ->
            val m = sec / 60
            val s = sec % 60
            WorkoutPointEntity(
                workoutId = workoutId,
                time = String.format(Locale.US, "00:%02d:%02d", m, s),
                latitude = 52.2300 + sec * 0.0001,
                longitude = 21.0100 + sec * 0.0001,
                bpm = 130 + (sec % 20), // range 130..149 -> max 149, avg ~139
                steps = sec * 3,
                stepsMin = 180.0,
                distanceSteps = sec * 3,
                distanceGps = sec * 5, // 600 m in 120 s -> 18.0 km/h
                speedGps = 18.0,
                speedSteps = 9.0,
                altitude = 100.0 + (sec / 10) * 2.0, // climbs 2m every 10s -> +24m ascent
                totalAscent = (sec / 10) * 2.0,
                totalDescent = 0.0,
                calorieMin = 12.0,
                calorieSum = sec * 0.2
            )
        }
        db.workoutDao().insertPoints(points)
        fakeSessionStorage.saveCheckpoint(
            workoutId = workoutId,
            definitionId = 1L,
            activityName = "Running",
            status = WorkoutStatus.ACTIVE,
            accumulatedDurationSeconds = 105L,
            checkpointTimeMillis = 1_700_300_105_000L
        )

        val manager = OrphanedWorkoutRecoveryManager(
            workoutDao = db.workoutDao(),
            workoutDefinitionDao = db.workoutDefinitionDao(),
            activeSessionStorage = fakeSessionStorage,
            dataLayerManager = dataLayerManager,
            isServiceRunningProvider = { false }
        )

        val outcome = manager.inspectAndRecover(nowMillis = 1_700_305_000_000L)
        assertTrue(outcome is RecoveryOutcome.Recovered)
        val recovered = outcome as RecoveryOutcome.Recovered
        assertEquals(listOf(workoutId), recovered.finalizedWorkoutIds)
        assertTrue(recovered.deletedEmptyWorkoutIds.isEmpty())

        val updated = db.workoutDao().getWorkoutById(workoutId)
        assertNotNull(updated)
        assertTrue(updated!!.isFinished)
        assertFalse(updated.isSynced)
        assertEquals(120L, updated.durationSeconds)
        assertEquals("02:00", updated.durationFormatted)
        assertEquals(600.0, updated.distanceGps ?: 0.0, 0.01)
        assertEquals(18.0, updated.avgSpeedGps ?: 0.0, 0.01)
        assertEquals(149, updated.maxBpm)
        assertEquals(139.0, updated.avgBpm ?: 0.0, 1.0)
        val expectedAscent = WorkoutMath.calculateSessionStats(
            points = points,
            durationSeconds = 120L,
            totalDistanceMeters = 600.0,
            totalSteps = 360,
            totalDistanceGpsMeters = 600.0,
            baseType = updated.baseType
        ).totalAscent
        assertEquals(expectedAscent, updated.totalAscent ?: 0.0, 0.01)
        assertTrue("Expected filtered ascent ~21-24m, got ${updated.totalAscent}", (updated.totalAscent ?: 0.0) in 20.0..24.0)
        assertEquals(24.0, updated.totalCalories ?: 0.0, 0.01)
        assertFalse(fakeSessionStorage.readSession().hasActiveWorkout)
        coVerify(exactly = 1) { dataLayerManager.syncAll() }
    }

    @Test
    fun `empty orphaned workout with 0 points and 0 seconds is deleted without leaving garbage in history`() = runBlocking {
        val emptyId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Running",
                startTime = 1_700_310_000_000L,
                durationFormatted = "00:00",
                durationSeconds = 0L,
                isFinished = false,
                isSynced = false
            )
        )

        val manager = OrphanedWorkoutRecoveryManager(
            workoutDao = db.workoutDao(),
            workoutDefinitionDao = db.workoutDefinitionDao(),
            activeSessionStorage = fakeSessionStorage,
            dataLayerManager = dataLayerManager,
            isServiceRunningProvider = { false }
        )

        val outcome = manager.inspectAndRecover()
        assertTrue(outcome is RecoveryOutcome.Recovered)
        assertEquals(listOf(emptyId), (outcome as RecoveryOutcome.Recovered).deletedEmptyWorkoutIds)
        assertNull(db.workoutDao().getWorkoutById(emptyId))
        coVerify(exactly = 0) { dataLayerManager.syncAll() }
    }

    @Test
    fun `active in-memory WorkoutService session is never closed by recovery`() = runBlocking {
        val activeId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Cycling",
                startTime = 1_700_320_000_000L,
                durationFormatted = "05:00",
                durationSeconds = 300L,
                isFinished = false,
                isSynced = false
            )
        )

        val manager = OrphanedWorkoutRecoveryManager(
            workoutDao = db.workoutDao(),
            workoutDefinitionDao = db.workoutDefinitionDao(),
            activeSessionStorage = fakeSessionStorage,
            dataLayerManager = dataLayerManager,
            isServiceRunningProvider = { true }
        )

        val outcome = manager.inspectAndRecover()
        assertEquals(RecoveryOutcome.ActiveSessionInProgress, outcome)
        val stillActive = db.workoutDao().getWorkoutById(activeId)
        assertNotNull(stillActive)
        assertFalse(stillActive!!.isFinished)
        coVerify(exactly = 0) { dataLayerManager.syncAll() }
    }

    @Test
    fun `3-value BVA around 30-minute pause window preserves fresh PAUSED session for resume and auto-closes stale PAUSED session`() = runBlocking {
        db.workoutDefinitionDao().insertDefinition(
            WorkoutDefinition(
                id = 7L,
                name = "Hiking",
                iconName = "Hiking",
                sensors = emptyList(),
                baseType = "Hiking"
            )
        )
        val checkpointAt = 1_700_400_000_000L
        val pausedId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "Hiking",
                startTime = checkpointAt - 1800_000L,
                durationFormatted = "30:00",
                durationSeconds = 1800L,
                distanceGps = 2200.0,
                isFinished = false,
                isSynced = false
            )
        )
        db.workoutDao().insertPoint(
            WorkoutPointEntity(
                workoutId = pausedId,
                time = "00:30:00",
                latitude = 49.2992,
                longitude = 19.9496,
                bpm = 115,
                steps = 3000,
                stepsMin = 100.0,
                distanceSteps = 2100,
                distanceGps = 2200,
                speedGps = 4.4,
                speedSteps = 4.2,
                altitude = 1050.0,
                totalAscent = 250.0,
                totalDescent = 20.0,
                calorieMin = 7.5,
                calorieSum = 225.0
            )
        )
        fakeSessionStorage.saveCheckpoint(
            workoutId = pausedId,
            definitionId = 7L,
            activityName = "Hiking",
            status = WorkoutStatus.PAUSED,
            accumulatedDurationSeconds = 1800L,
            checkpointTimeMillis = checkpointAt
        )

        val manager = OrphanedWorkoutRecoveryManager(
            workoutDao = db.workoutDao(),
            workoutDefinitionDao = db.workoutDefinitionDao(),
            activeSessionStorage = fakeSessionStorage,
            dataLayerManager = dataLayerManager,
            isServiceRunningProvider = { false }
        )

        // Boundary - 1s (29m 59s) and exact boundary (30m 00s) -> PausedSessionResumable (NOT auto-closed!)
        val outcomeJustInside = manager.inspectAndRecover(
            nowMillis = checkpointAt + OrphanedWorkoutRecoveryManager.PAUSED_RESUME_WINDOW_MS - 1_000L
        )
        assertTrue(outcomeJustInside is RecoveryOutcome.PausedSessionResumable)
        val outcomeExactBoundary = manager.inspectAndRecover(
            nowMillis = checkpointAt + OrphanedWorkoutRecoveryManager.PAUSED_RESUME_WINDOW_MS
        )
        assertTrue(outcomeExactBoundary is RecoveryOutcome.PausedSessionResumable)
        assertFalse(db.workoutDao().getWorkoutById(pausedId)!!.isFinished)

        // Boundary + 1s (30m 01s) -> stale paused session automatically finalized & synced
        val outcomePastWindow = manager.inspectAndRecover(
            nowMillis = checkpointAt + OrphanedWorkoutRecoveryManager.PAUSED_RESUME_WINDOW_MS + 1_000L
        )
        assertTrue(outcomePastWindow is RecoveryOutcome.Recovered)
        assertTrue(db.workoutDao().getWorkoutById(pausedId)!!.isFinished)
        coVerify(exactly = 1) { dataLayerManager.syncAll() }
    }

    @Test
    fun `battery threshold decision table checkpoints at 5-4 percent and stops safely at 3 percent or below only when not charging`() {
        assertEquals(WorkoutService.BatteryAction.NONE, WorkoutService.resolveBatteryAction(6, isCharging = false))
        assertEquals(WorkoutService.BatteryAction.CHECKPOINT_SAVE, WorkoutService.resolveBatteryAction(5, isCharging = false))
        assertEquals(WorkoutService.BatteryAction.CHECKPOINT_SAVE, WorkoutService.resolveBatteryAction(4, isCharging = false))
        assertEquals(WorkoutService.BatteryAction.CONTROLLED_STOP, WorkoutService.resolveBatteryAction(3, isCharging = false))
        assertEquals(WorkoutService.BatteryAction.CONTROLLED_STOP, WorkoutService.resolveBatteryAction(1, isCharging = false))

        // Charging suppresses emergency checkpoint/stop
        assertEquals(WorkoutService.BatteryAction.NONE, WorkoutService.resolveBatteryAction(5, isCharging = true))
        assertEquals(WorkoutService.BatteryAction.NONE, WorkoutService.resolveBatteryAction(2, isCharging = true))
    }

    @Test
    fun `fresh PAUSED session whose WorkoutDefinition was deleted auto-finalizes safely instead of hanging UI`() = runBlocking {
        val checkpointAt = 1_700_450_000_000L
        val pausedId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "DeletedCustomSport",
                startTime = checkpointAt - 600_000L,
                durationFormatted = "10:00",
                durationSeconds = 600L,
                distanceGps = 1500.0,
                isFinished = false,
                isSynced = false
            )
        )
        db.workoutDao().insertPoint(
            WorkoutPointEntity(
                workoutId = pausedId,
                time = "00:10:00",
                latitude = 52.0,
                longitude = 21.0,
                bpm = 140,
                steps = 1200,
                stepsMin = 120.0,
                distanceSteps = 1400,
                distanceGps = 1500,
                speedGps = 9.0,
                speedSteps = 8.4,
                altitude = 100.0,
                totalAscent = 10.0,
                totalDescent = 2.0,
                calorieMin = 9.0,
                calorieSum = 90.0
            )
        )
        fakeSessionStorage.saveCheckpoint(
            workoutId = pausedId,
            definitionId = 999L,
            activityName = "DeletedCustomSport",
            status = WorkoutStatus.PAUSED,
            accumulatedDurationSeconds = 600L,
            checkpointTimeMillis = checkpointAt
        )

        val manager = OrphanedWorkoutRecoveryManager(
            workoutDao = db.workoutDao(),
            workoutDefinitionDao = db.workoutDefinitionDao(),
            activeSessionStorage = fakeSessionStorage,
            dataLayerManager = dataLayerManager,
            isServiceRunningProvider = { false }
        )

        val outcome = manager.inspectAndRecover(nowMillis = checkpointAt + 60_000L)
        assertTrue(outcome is RecoveryOutcome.Recovered)
        assertTrue(db.workoutDao().getWorkoutById(pausedId)!!.isFinished)
        assertFalse(fakeSessionStorage.readSession().hasActiveWorkout)
        coVerify(exactly = 1) { dataLayerManager.syncAll() }
    }

    @Test
    fun `indoor orphaned workout recovery uses workout isIndoor snapshot even when definition was deleted`() = runBlocking {
        val indoorId = db.workoutDao().insertWorkout(
            WorkoutEntity(
                activityName = "DeletedIndoorBoulder",
                baseType = "Bouldering",
                startTime = 1_700_400_000_000L,
                durationFormatted = "00:25",
                durationSeconds = 25L,
                isIndoor = true,
                isFinished = false,
                isSynced = false
            )
        )
        val alts = listOf(0.0, 0.0, 0.0, 0.0, 0.7, 1.4, 2.2, 2.9, 2.9, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        db.workoutDao().insertPoints(
            alts.mapIndexed { idx, alt ->
                WorkoutPointEntity(
                    workoutId = indoorId,
                    time = String.format(Locale.US, "00:00:%02d", idx + 1),
                    latitude = null,
                    longitude = null,
                    bpm = 130,
                    steps = null,
                    stepsMin = null,
                    distanceSteps = null,
                    distanceGps = null,
                    speedGps = null,
                    speedSteps = null,
                    altitude = alt,
                    totalAscent = 0.0,
                    totalDescent = 0.0,
                    calorieMin = 6.0,
                    calorieSum = 1.0,
                    pressure = null
                )
            }
        )

        val manager = OrphanedWorkoutRecoveryManager(
            workoutDao = db.workoutDao(),
            workoutDefinitionDao = db.workoutDefinitionDao(),
            activeSessionStorage = fakeSessionStorage,
            dataLayerManager = dataLayerManager,
            isServiceRunningProvider = { false }
        )

        val outcome = manager.inspectAndRecover(nowMillis = 1_700_410_000_000L)
        assertTrue(outcome is RecoveryOutcome.Recovered)
        val finalized = db.workoutDao().getWorkoutById(indoorId)!!
        assertTrue(finalized.isFinished)
        assertTrue(finalized.isIndoor)
        assertTrue("Expected indoor recovered ascent >= 2.5m, got ${finalized.totalAscent}", (finalized.totalAscent ?: 0.0) >= 2.5)
        assertTrue("Expected indoor recovered descent >= 2.5m, got ${finalized.totalDescent}", (finalized.totalDescent ?: 0.0) >= 2.5)
    }
}
