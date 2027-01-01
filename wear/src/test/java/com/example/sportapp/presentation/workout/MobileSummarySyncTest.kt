package com.example.sportapp.presentation.workout

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.sportapp.data.db.AppDatabase
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.presentation.settings.ReportingPeriod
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MobileSummarySyncTest {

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
    fun `parseMobileWorkoutSummary parses valid payload, applies safe defaults, and rejects malformed JSON`() {
        val validJson = """
            {
              "activityName": "Running",
              "baseType": "Running",
              "startTime": 1704500000000,
              "durationFormatted": "00:30:00",
              "durationSeconds": 1800,
              "steps": 4800,
              "distanceGps": 5200.0,
              "totalAscent": 65.5,
              "totalDescent": 62.0,
              "totalCalories": 380.2
            }
        """.trimIndent()
        val parsed = WearSyncService.parseMobileWorkoutSummary(validJson)
        assertNotNull(parsed)
        assertEquals("Running", parsed!!.activityName)
        assertEquals(1704500000000L, parsed.startTime)
        assertEquals(1800L, parsed.durationSeconds)
        assertEquals(5200.0, parsed.distanceGps!!, 0.01)
        assertEquals(65.5, parsed.totalAscent!!, 0.01)
        assertTrue(parsed.isSynced)
        assertTrue(parsed.isFinished)
        assertEquals(0L, parsed.id)

        // Minimal JSON missing baseType & durationFormatted -> safe non-null fallbacks
        val minimalJson = """{"activityName":"Spacer","startTime":1704500001000,"durationSeconds":600}"""
        val minimal = WearSyncService.parseMobileWorkoutSummary(minimalJson)
        assertNotNull(minimal)
        assertEquals("Other", minimal!!.baseType)
        assertEquals("00:00:00", minimal.durationFormatted)

        // Invalid / malformed payloads
        assertNull(WearSyncService.parseMobileWorkoutSummary("{not valid json"))
        assertNull(WearSyncService.parseMobileWorkoutSummary("""{"activityName":"","startTime":1704500000000}"""))
        assertNull(WearSyncService.parseMobileWorkoutSummary("""{"activityName":"Running","startTime":0}"""))
    }

    @Test
    fun `upsertMobileSummaryWorkout enforces anti-loop isSynced=true, deduplicates, and feeds watch stats`() = runBlocking {
        val now = System.currentTimeMillis()
        // Even if incoming entity carries isSynced=false / isFinished=false, DAO must force both true!
        val incomingPhoneSummary = WorkoutEntity(
            id = 999L,
            activityName = "Running",
            baseType = "Running",
            startTime = now - 60_000L,
            durationFormatted = "00:25:00",
            durationSeconds = 1500L,
            steps = 3200,
            distanceGps = 4100.0,
            totalAscent = 42.0,
            totalDescent = 40.0,
            totalCalories = 295.0,
            isSynced = false,
            isFinished = false
        )

        val firstId = watchDb.workoutDao().upsertMobileSummaryWorkout(incomingPhoneSummary)
        val stored = watchDb.workoutDao().getWorkoutById(firstId)
        assertNotNull(stored)
        assertTrue("Anti-loop invariant: synced summary must have isSynced=true", stored!!.isSynced)
        assertTrue("Anti-loop invariant: synced summary must have isFinished=true", stored.isFinished)

        // CRITICAL ANTI-LOOP PROOF: DataLayerManager.syncActivities() reads getUnsyncedWorkouts() -> MUST be empty!
        assertTrue(
            "Phone summary must NEVER appear in Wear getUnsyncedWorkouts() queue",
            watchDb.workoutDao().getUnsyncedWorkouts().isEmpty()
        )

        // Duplicate delivery of same (startTime, activityName) updates in place without duplicating rows
        // and preserves existing local metadata (hcSessionId, destination coords)
        watchDb.workoutDao().updateWorkout(
            stored.copy(
                hcSessionId = "hc-existing-1",
                destinationLatitude = 52.23,
                destinationLongitude = 21.01
            )
        )
        val updatedSummary = incomingPhoneSummary.copy(
            totalCalories = 310.0,
            distanceGps = 4200.0
        )
        val secondId = watchDb.workoutDao().upsertMobileSummaryWorkout(updatedSummary)
        assertEquals(firstId, secondId)
        val allFinished = watchDb.workoutDao().getAllFinishedWorkoutsOnce()
        assertEquals(1, allFinished.size)
        val refreshed = allFinished.first()
        assertEquals(310.0, refreshed.totalCalories!!, 0.01)
        assertEquals(4200.0, refreshed.distanceGps!!, 0.01)
        assertEquals("hc-existing-1", refreshed.hcSessionId)
        assertEquals(52.23, refreshed.destinationLatitude!!, 0.001)
        assertEquals(21.01, refreshed.destinationLongitude!!, 0.001)
        assertTrue(watchDb.workoutDao().getUnsyncedWorkouts().isEmpty())

        // Watch statistics immediately reflect the phone-recorded summary
        val watchStats = SummaryManager.getStatsForPeriod(
            workoutDao = watchDb.workoutDao(),
            period = ReportingPeriod.WEEK,
            customDays = 7
        )
        assertEquals(1, watchStats.count)
        assertEquals(310, watchStats.calories)
        assertEquals(4200, watchStats.distanceGpsM)
        assertEquals(42, watchStats.ascent)
        assertEquals(40, watchStats.descent)
        assertEquals(3200, watchStats.steps)
    }

    @Test
    fun `isIndoor round-trip and legacy rolling-upgrade preservation work in WearSyncService and WorkoutDao`() = runBlocking {
        // 1. Mobile summary with isIndoor=true persists and is never overwritten back to false by legacy re-sync
        val indoorJson = """{"activityName":"Wspinaczka","baseType":"Bouldering","startTime":1704600000000,"durationFormatted":"00:40:00","durationSeconds":2400,"isIndoor":true}"""
        val parsedIndoor = WearSyncService.parseMobileWorkoutSummary(indoorJson)!!
        assertTrue(parsedIndoor.isIndoor)
        val savedId = watchDb.workoutDao().upsertMobileSummaryWorkout(parsedIndoor)
        assertTrue(watchDb.workoutDao().getWorkoutById(savedId)!!.isIndoor)

        val legacySummaryJson = """{"activityName":"Wspinaczka","baseType":"Bouldering","startTime":1704600000000,"durationFormatted":"00:40:00","durationSeconds":2400}"""
        val parsedLegacy = WearSyncService.parseMobileWorkoutSummary(legacySummaryJson)!!
        assertEquals(false, parsedLegacy.isIndoor)
        watchDb.workoutDao().upsertMobileSummaryWorkout(parsedLegacy)
        assertTrue("Re-sync from legacy payload without isIndoor must preserve existing isIndoor=true", watchDb.workoutDao().getWorkoutById(savedId)!!.isIndoor)

        // 2. Legacy /workout_definitions JSON without "isIndoor" preserves local Watch isIndoor=true
        val existingDefs = mapOf(
            6L to com.example.sportapp.data.model.WorkoutDefinition(
                id = 6L,
                name = "Wspinaczka",
                iconName = "Terrain",
                sensors = emptyList(),
                baseType = "Bouldering",
                isIndoor = true
            )
        )
        val legacyDefsJson = """[{"id":6,"name":"Wspinaczka","iconName":"Terrain","sensors":[],"baseType":"Bouldering"}]"""
        val syncedLegacy = WearSyncService.parseSyncedDefinitionsPreservingLegacyIndoor(legacyDefsJson, existingDefs)
        assertEquals(1, syncedLegacy.size)
        assertTrue("Legacy /workout_definitions without isIndoor key must preserve Watch isIndoor=true", syncedLegacy.first().isIndoor)

        // Explicit isIndoor=false from updated 0.7.0 phone overrides local isIndoor=true
        val explicitFalseJson = """[{"id":6,"name":"Wspinaczka","iconName":"Terrain","sensors":[],"baseType":"Bouldering","isIndoor":false}]"""
        val syncedExplicitFalse = WearSyncService.parseSyncedDefinitionsPreservingLegacyIndoor(explicitFalseJson, existingDefs)
        assertEquals(false, syncedExplicitFalse.first().isIndoor)
    }
}
