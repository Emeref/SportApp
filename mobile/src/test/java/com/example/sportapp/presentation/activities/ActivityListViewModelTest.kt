package com.example.sportapp.presentation.activities

import android.content.Context
import com.example.sportapp.data.ExportImportManager
import com.example.sportapp.data.FakeWorkoutRepository
import com.example.sportapp.data.GpxImporter
import com.example.sportapp.data.db.WorkoutEntity
import com.example.sportapp.presentation.settings.MobileSettingsManager
import com.example.sportapp.presentation.settings.MobileSettingsState
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Date

@OptIn(ExperimentalCoroutinesApi::class)
class ActivityListViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var fakeRepository: FakeWorkoutRepository
    private lateinit var viewModel: ActivityListViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        fakeRepository = FakeWorkoutRepository()
        val settingsManager = mockk<MobileSettingsManager>(relaxed = true) {
            every { settingsFlow } returns flowOf(MobileSettingsState())
        }
        viewModel = ActivityListViewModel(
            repository = fakeRepository,
            gpxImporter = mockk<GpxImporter>(relaxed = true),
            settingsManager = settingsManager,
            exportImportManager = mockk<ExportImportManager>(relaxed = true),
            context = mockk<Context>(relaxed = true)
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun workout(
        id: Long,
        type: String = "Running",
        startTime: Long = 1_700_000_000_000L + id,
        durationSeconds: Long = 1800L,
        distanceGps: Double? = 5000.0,
        distanceSteps: Double? = 4800.0,
        avgSpeedGps: Double? = 10.0,
        avgSpeedSteps: Double? = 9.6,
        calories: Double? = 300.0
    ) = WorkoutEntity(
        id = id,
        activityName = type,
        startTime = startTime,
        durationFormatted = "00:30:00",
        durationSeconds = durationSeconds,
        distanceGps = distanceGps,
        distanceSteps = distanceSteps,
        avgSpeedGps = avgSpeedGps,
        avgSpeedSteps = avgSpeedSteps,
        totalCalories = calories
    )

    @Test
    fun `3-value BVA on GPS distance filter converts km to meters accurately`() = runTest {
        fakeRepository.workouts.value = listOf(
            workout(id = 1, distanceGps = 4990.0),  // min - 0.01 km (OUT)
            workout(id = 2, distanceGps = 5000.0),  // min (IN)
            workout(id = 3, distanceGps = 5010.0),  // min + 0.01 km (IN)
            workout(id = 4, distanceGps = 9990.0),  // max - 0.01 km (IN)
            workout(id = 5, distanceGps = 10000.0), // max (IN)
            workout(id = 6, distanceGps = 10010.0)  // max + 0.01 km (OUT)
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.activities.collect() }

        viewModel.updateFilters(ActivityFilters(minDistanceGpsKm = 5.0, maxDistanceGpsKm = 10.0))
        advanceUntilIdle()

        assertEquals(listOf("5", "4", "3", "2"), viewModel.activities.value.map { it.id })
    }

    @Test
    fun `3-value BVA on steps distance, duration, speeds, calories and timestamp boundaries`() = runTest {
        val baseItem = ActivityItem(
            id = "1",
            type = "Running",
            date = "2026-05-01 12:00",
            duration = "00:30:00",
            calories = "200 kcal",
            distanceGps = "5.00 km",
            distanceSteps = "2.00 km",
            rawTimestamp = 1_000_000L,
            rawDurationSeconds = 1800L, // 30.0 min
            rawCalories = 200.0,
            rawDistanceGps = 5000.0,
            rawDistanceSteps = 2000.0,
            rawAvgSpeedGps = 10.0,
            rawAvgSpeedSteps = 6.0
        )

        // Steps distance BVA (2.0..4.0 km)
        val stepsFilter = ActivityFilters(minDistanceStepsKm = 2.0, maxDistanceStepsKm = 4.0)
        assertFalse(stepsFilter.matches(baseItem.copy(rawDistanceSteps = 1999.9)))
        assertTrue(stepsFilter.matches(baseItem.copy(rawDistanceSteps = 2000.0)))
        assertTrue(stepsFilter.matches(baseItem.copy(rawDistanceSteps = 2000.1)))
        assertTrue(stepsFilter.matches(baseItem.copy(rawDistanceSteps = 3999.9)))
        assertTrue(stepsFilter.matches(baseItem.copy(rawDistanceSteps = 4000.0)))
        assertFalse(stepsFilter.matches(baseItem.copy(rawDistanceSteps = 4000.1)))

        // Duration BVA (30.0..60.0 min -> 1800..3600 s)
        val durationFilter = ActivityFilters(minDurationMinutes = 30.0, maxDurationMinutes = 60.0)
        assertFalse(durationFilter.matches(baseItem.copy(rawDurationSeconds = 1799L)))
        assertTrue(durationFilter.matches(baseItem.copy(rawDurationSeconds = 1800L)))
        assertTrue(durationFilter.matches(baseItem.copy(rawDurationSeconds = 1801L)))
        assertTrue(durationFilter.matches(baseItem.copy(rawDurationSeconds = 3599L)))
        assertTrue(durationFilter.matches(baseItem.copy(rawDurationSeconds = 3600L)))
        assertFalse(durationFilter.matches(baseItem.copy(rawDurationSeconds = 3601L)))

        // Avg Speed GPS & Steps BVA
        val speedGpsFilter = ActivityFilters(minAvgSpeedGpsKmh = 10.0, maxAvgSpeedGpsKmh = 15.0)
        assertFalse(speedGpsFilter.matches(baseItem.copy(rawAvgSpeedGps = 9.99)))
        assertTrue(speedGpsFilter.matches(baseItem.copy(rawAvgSpeedGps = 10.0)))
        assertTrue(speedGpsFilter.matches(baseItem.copy(rawAvgSpeedGps = 10.01)))
        assertTrue(speedGpsFilter.matches(baseItem.copy(rawAvgSpeedGps = 14.99)))
        assertTrue(speedGpsFilter.matches(baseItem.copy(rawAvgSpeedGps = 15.0)))
        assertFalse(speedGpsFilter.matches(baseItem.copy(rawAvgSpeedGps = 15.01)))

        val speedStepsFilter = ActivityFilters(minAvgSpeedStepsKmh = 4.5, maxAvgSpeedStepsKmh = 6.5)
        assertFalse(speedStepsFilter.matches(baseItem.copy(rawAvgSpeedSteps = 4.49)))
        assertTrue(speedStepsFilter.matches(baseItem.copy(rawAvgSpeedSteps = 4.5)))
        assertTrue(speedStepsFilter.matches(baseItem.copy(rawAvgSpeedSteps = 6.5)))
        assertFalse(speedStepsFilter.matches(baseItem.copy(rawAvgSpeedSteps = 6.51)))

        // Calories BVA
        val calFilter = ActivityFilters(minCalories = 200.0, maxCalories = 500.0)
        assertFalse(calFilter.matches(baseItem.copy(rawCalories = 199.9)))
        assertTrue(calFilter.matches(baseItem.copy(rawCalories = 200.0)))
        assertTrue(calFilter.matches(baseItem.copy(rawCalories = 500.0)))
        assertFalse(calFilter.matches(baseItem.copy(rawCalories = 500.1)))

        // Date boundaries BVA (start 00:00:00.000, end 23:59:59.999)
        val dateFilter = ActivityFilters(startDate = Date(1_000_000L), endDate = Date(2_000_000L))
        assertFalse(dateFilter.matches(baseItem.copy(rawTimestamp = 999_999L)))
        assertTrue(dateFilter.matches(baseItem.copy(rawTimestamp = 1_000_000L)))
        assertTrue(dateFilter.matches(baseItem.copy(rawTimestamp = 1_000_001L)))
        assertTrue(dateFilter.matches(baseItem.copy(rawTimestamp = 1_999_999L)))
        assertTrue(dateFilter.matches(baseItem.copy(rawTimestamp = 2_000_000L)))
        assertFalse(dateFilter.matches(baseItem.copy(rawTimestamp = 2_000_001L)))
    }

    @Test
    fun `indoor workouts with null GPS are kept when unfiltered but excluded when GPS filter is set`() = runTest {
        fakeRepository.workouts.value = listOf(
            workout(id = 1, type = "Strength", distanceGps = null, avgSpeedGps = null, distanceSteps = null, avgSpeedSteps = null),
            workout(id = 2, type = "Running", distanceGps = 3000.0, avgSpeedGps = 9.0),
            workout(id = 3, type = "ImportedGpx", distanceGps = 10000.0, durationSeconds = 3600L, avgSpeedGps = null) // fallback = 10.0 km/h
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.activities.collect() }
        advanceUntilIdle()

        // Unfiltered: all 3 visible
        assertEquals(3, viewModel.activities.value.size)

        // Filter maxDistanceGpsKm = 5.0: indoor (null) must NOT match as 0.0 km! Only id=2 (3 km) matches.
        viewModel.updateFilters(ActivityFilters(maxDistanceGpsKm = 5.0))
        advanceUntilIdle()
        assertEquals(listOf("2"), viewModel.activities.value.map { it.id })

        // Filter avgSpeedGps 9.5..10.5 km/h: id=3 matches via distance/duration fallback!
        viewModel.updateFilters(ActivityFilters(minAvgSpeedGpsKmh = 9.5, maxAvgSpeedGpsKmh = 10.5))
        advanceUntilIdle()
        assertEquals(listOf("3"), viewModel.activities.value.map { it.id })
    }

    @Test
    fun `decision table combines sport type filter, date range, metrics and bidirectional reset`() = runTest {
        fakeRepository.workouts.value = listOf(
            workout(id = 1, type = "Running", startTime = 1_000L, calories = 400.0),
            workout(id = 2, type = "Running", startTime = 5_000L, calories = 400.0),
            workout(id = 3, type = "Running", startTime = 5_000L, calories = 150.0),
            workout(id = 4, type = "Cycling", startTime = 5_000L, calories = 400.0)
        )
        viewModel.refreshActivityTypes()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.activities.collect() }
        advanceUntilIdle()

        // Deselect Cycling -> only Running selected
        viewModel.toggleTypeSelection("Cycling")
        viewModel.updateFilters(
            ActivityFilters(
                startDate = Date(3_000L),
                endDate = Date(6_000L),
                minCalories = 300.0
            )
        )
        advanceUntilIdle()

        assertTrue(viewModel.filters.value.isActive)
        assertEquals(2, viewModel.filters.value.activeCount)
        assertEquals(listOf("2"), viewModel.activities.value.map { it.id })

        // Bidirectional transition: resetFilters restores full list & clears active status
        viewModel.resetFilters()
        advanceUntilIdle()
        assertFalse(viewModel.filters.value.isActive)
        assertEquals(0, viewModel.filters.value.activeCount)
        assertNull(viewModel.selectedTypes.value)
        assertEquals(4, viewModel.activities.value.size)

        // Apply another filter after reset
        viewModel.toggleAllTypes() // None selected
        advanceUntilIdle()
        assertTrue(viewModel.activities.value.isEmpty())
    }

    @Test
    fun `filtering prunes hidden selectedIds so deleteSelectedActivities never deletes hidden workouts`() = runTest {
        fakeRepository.workouts.value = listOf(
            workout(id = 1, type = "Running", distanceGps = 10000.0),
            workout(id = 2, type = "Running", distanceGps = 3000.0),
            workout(id = 3, type = "Cycling", distanceGps = 25000.0)
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.activities.collect() }
        advanceUntilIdle()

        // User selects all 3 workouts
        viewModel.toggleSelection("1")
        viewModel.toggleSelection("2")
        viewModel.toggleSelection("3")
        assertEquals(setOf("1", "2", "3"), viewModel.selectedIds.value)

        // User applies filter minDistanceGpsKm = 20.0 -> only workout 3 remains visible
        viewModel.updateFilters(ActivityFilters(minDistanceGpsKm = 20.0))
        advanceUntilIdle()

        // Hidden IDs 1 and 2 must be automatically pruned from selectedIds
        assertEquals(setOf("3"), viewModel.selectedIds.value)

        // Deleting selected activities deletes ONLY visible workout 3
        viewModel.deleteSelectedActivities()
        advanceUntilIdle()

        viewModel.resetFilters()
        advanceUntilIdle()
        assertEquals(setOf("1", "2"), viewModel.activities.value.map { it.id }.toSet())
    }

    @Test
    fun `sorting supports ASC and DESC across all columns including nullable distances`() = runTest {
        fakeRepository.workouts.value = listOf(
            workout(id = 1, type = "Yoga", startTime = 3000L, durationSeconds = 1000L, calories = 100.0, distanceGps = null, distanceSteps = null),
            workout(id = 2, type = "Running", startTime = 1000L, durationSeconds = 3000L, calories = 500.0, distanceGps = 8000.0, distanceSteps = 7900.0),
            workout(id = 3, type = "Cycling", startTime = 2000L, durationSeconds = 2000L, calories = 300.0, distanceGps = 15000.0, distanceSteps = 200.0)
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.activities.collect() }
        advanceUntilIdle()

        // Default: DATE DESC -> 1 (3000), 3 (2000), 2 (1000)
        assertEquals(listOf("1", "3", "2"), viewModel.activities.value.map { it.id })

        // Toggle DATE -> ASC
        viewModel.onSortChanged(SortColumn.DATE)
        advanceUntilIdle()
        assertEquals(listOf("2", "3", "1"), viewModel.activities.value.map { it.id })

        // DISTANCE_GPS DESC -> 3 (15km), 2 (8km), 1 (null -> 0)
        viewModel.onSortChanged(SortColumn.DISTANCE_GPS)
        advanceUntilIdle()
        assertEquals(listOf("3", "2", "1"), viewModel.activities.value.map { it.id })

        // DISTANCE_GPS ASC -> 1 (null -> 0), 2 (8km), 3 (15km)
        viewModel.onSortChanged(SortColumn.DISTANCE_GPS)
        advanceUntilIdle()
        assertEquals(listOf("1", "2", "3"), viewModel.activities.value.map { it.id })

        // TYPE DESC -> Yoga, Running, Cycling
        viewModel.onSortChanged(SortColumn.TYPE)
        advanceUntilIdle()
        assertEquals(listOf("1", "2", "3"), viewModel.activities.value.map { it.id })
    }

    @Test
    fun `filter dialog input validation rejects malformed numbers, negatives and inverted ranges`() {
        assertEquals(5.25, parseFilterNumber(" 5,25 ")!!, 0.0001)
        assertEquals(0.0, parseFilterNumber("0")!!, 0.0001)
        assertNull(parseFilterNumber(""))
        assertNull(parseFilterNumber("   "))
        assertNull(parseFilterNumber("5..2"))
        assertNull(parseFilterNumber("12abc"))
        assertNull(parseFilterNumber("-1.5"))

        val valid = validateFilterRange("5", "10,5")
        assertFalse(valid.hasError)

        val inverted = validateFilterRange("10", "5")
        assertTrue(inverted.isMinError)
        assertTrue(inverted.isMaxError)

        val malformedMin = validateFilterRange("5..2", "10")
        assertTrue(malformedMin.isMinError)
        assertFalse(malformedMin.isMaxError)

        val negativeMax = validateFilterRange("", "-3")
        assertFalse(negativeMax.isMinError)
        assertTrue(negativeMax.isMaxError)

        assertFalse(isFilterDateRangeInvalid(Date(1000L), Date(1000L)))
        assertFalse(isFilterDateRangeInvalid(Date(1000L), Date(2000L)))
        assertTrue(isFilterDateRangeInvalid(Date(2000L), Date(1000L)))
    }
}
