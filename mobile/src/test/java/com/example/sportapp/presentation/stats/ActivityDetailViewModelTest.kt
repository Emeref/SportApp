package com.example.sportapp.presentation.stats

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.example.sportapp.data.ElevationSource
import com.example.sportapp.data.ExportImportManager
import com.example.sportapp.data.IWorkoutRepository
import com.example.sportapp.data.LapManager
import com.example.sportapp.data.RecalculatedElevationResult
import com.example.sportapp.data.SessionData
import com.example.sportapp.data.SessionRepository
import com.example.sportapp.data.db.WorkoutDao
import com.example.sportapp.data.model.WorkoutLap
import com.example.sportapp.healthconnect.ExerciseExportUseCase
import com.example.sportapp.healthconnect.HealthConnectManager
import com.example.sportapp.presentation.settings.MobileSettingsManager
import com.example.sportapp.presentation.settings.MobileSettingsState
import io.mockk.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ActivityDetailViewModelTest {

    private val context = mockk<Context>(relaxed = true)
    private val repository = mockk<IWorkoutRepository>()
    private val sessionRepository = mockk<SessionRepository>()
    private val workoutDao = mockk<WorkoutDao>(relaxed = true)
    private val lapManager = mockk<LapManager>()
    private val mobileSettingsManager = mockk<MobileSettingsManager>()
    private val exerciseExportUseCase = mockk<ExerciseExportUseCase>()
    private val exportImportManager = mockk<ExportImportManager>()
    private val healthConnectManager = mockk<HealthConnectManager>()
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        
        // Mocking flows to prevent NoSuchElementException and provide initial state
        every { repository.getAllDefinitions() } returns flowOf(emptyList())
        every { repository.getAllWorkouts() } returns flowOf(emptyList())
        every { mobileSettingsManager.settingsFlow } returns MutableStateFlow(MobileSettingsState())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `selectLap updates selectedLap state`() = runTest {
        val activityId = 1L
        val sessionData = SessionData(activityName = "Running", charts = emptyMap())
        coEvery { sessionRepository.getSessionData(activityId) } returns sessionData
        coEvery { workoutDao.getLapsForWorkout(activityId) } returns emptyList()

        val savedStateHandle = SavedStateHandle(mapOf("activityId" to activityId.toString()))
        val viewModel = ActivityDetailViewModel(
            context, 
            repository, 
            sessionRepository, 
            workoutDao, 
            lapManager, 
            mobileSettingsManager, 
            exerciseExportUseCase,
            exportImportManager,
            healthConnectManager,
            savedStateHandle
        )
        
        advanceUntilIdle()
        
        val mockLap = mockk<WorkoutLap>(relaxed = true)
        viewModel.selectLap(mockLap)
        
        viewModel.selectedLap.test {
            assertEquals(mockLap, awaitItem())
        }
    }

    private fun createViewModel(activityId: Long = 1L): ActivityDetailViewModel {
        val savedStateHandle = SavedStateHandle(mapOf("activityId" to activityId.toString()))
        return ActivityDetailViewModel(
            context,
            repository,
            sessionRepository,
            workoutDao,
            lapManager,
            mobileSettingsManager,
            exerciseExportUseCase,
            exportImportManager,
            healthConnectManager,
            savedStateHandle
        )
    }

    @Test
    fun `recalculateElevation emits success message and clears selectedLap`() = runTest {
        val viewModel = createViewModel(1L)
        advanceUntilIdle()
        val mockLap = mockk<WorkoutLap>(relaxed = true)
        viewModel.selectLap(mockLap)

        coEvery { repository.recalculateWorkoutElevation(1L) } returns RecalculatedElevationResult(
            previousAscent = 120.0,
            previousDescent = 115.0,
            newAscent = 18.4,
            newDescent = 14.6,
            source = ElevationSource.BAROMETER
        )

        viewModel.recalculateElevation()
        advanceUntilIdle()

        val expectedTexts = MobileSettingsState().language.texts
        assertEquals(expectedTexts.detailRecalcElevationSuccess(18, 15), viewModel.recalculationMessage.value)
        assertNull(viewModel.selectedLap.value)
        assertNull(viewModel.error.value)
        assertFalse(viewModel.isRecalculatingElevation.value)
    }

    @Test
    fun `recalculateElevation emits no-data message when repository returns null`() = runTest {
        val viewModel = createViewModel(1L)
        advanceUntilIdle()
        coEvery { repository.recalculateWorkoutElevation(1L) } returns null

        viewModel.recalculateElevation()
        advanceUntilIdle()

        val expectedTexts = MobileSettingsState().language.texts
        assertEquals(expectedTexts.DETAIL_RECALC_ELEVATION_NO_DATA, viewModel.recalculationMessage.value)
        assertNull(viewModel.error.value)
        assertFalse(viewModel.isRecalculatingElevation.value)
    }

    @Test
    fun `recalculateElevation routes exception to recalculationMessage without setting fatal error`() = runTest {
        val viewModel = createViewModel(1L)
        advanceUntilIdle()
        coEvery { repository.recalculateWorkoutElevation(1L) } throws IllegalStateException("DB busy")

        viewModel.recalculateElevation()
        advanceUntilIdle()

        val expectedTexts = MobileSettingsState().language.texts
        assertEquals(expectedTexts.DETAIL_RECALC_ELEVATION_ERROR, viewModel.recalculationMessage.value)
        assertNull("Fatal error dialog must NOT be triggered by elevation recalculation failure", viewModel.error.value)
        assertFalse(viewModel.isRecalculatingElevation.value)
    }

    @Test
    fun `recalculateElevation ignores concurrent double tap while already running`() = runTest {
        val viewModel = createViewModel(1L)
        advanceUntilIdle()

        val deferred = CompletableDeferred<RecalculatedElevationResult?>()
        coEvery { repository.recalculateWorkoutElevation(1L) } coAnswers { deferred.await() }

        viewModel.recalculateElevation()
        viewModel.recalculateElevation()
        runCurrent()

        deferred.complete(
            RecalculatedElevationResult(
                previousAscent = 50.0,
                previousDescent = 50.0,
                newAscent = 5.0,
                newDescent = 5.0,
                source = ElevationSource.GPS
            )
        )
        advanceUntilIdle()

        coVerify(exactly = 1) { repository.recalculateWorkoutElevation(1L) }
        assertFalse(viewModel.isRecalculatingElevation.value)
    }
}
